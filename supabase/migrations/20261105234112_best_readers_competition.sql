-- Best Readers competition. Additive tables preserve existing user data and ledgers.
-- UTC is the fixed server clock. Chapter completion is accepted only through the
-- existing server-timed reading session RPC; the client never submits point totals.

create table if not exists public.reader_competition_events (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references auth.users(id) on delete cascade,
    chapter_key text not null check (
        length(chapter_key) between 9 and 100
        and (chapter_key ~ '^manga:[0-9]+:[0-9]+$' or chapter_key ~ '^manga:[0-9a-f]{64}$')
    ),
    score_day date not null,
    points integer not null default 10 check (points = 10),
    completed_at timestamptz not null default now(),
    unique (user_id, chapter_key)
);
create index if not exists reader_competition_events_day_user_idx
    on public.reader_competition_events(score_day, user_id);

create table if not exists public.reader_competition_periods (
    period_type text not null check (period_type in ('daily', 'monthly')),
    period_key date not null,
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    closed_at timestamptz not null default now(),
    participant_count integer not null default 0 check (participant_count >= 0),
    primary key (period_type, period_key),
    check (ends_at > starts_at)
);

create table if not exists public.reader_competition_period_results (
    period_type text not null,
    period_key date not null,
    user_id uuid not null references auth.users(id) on delete cascade,
    position integer not null check (position > 0),
    points integer not null check (points >= 0),
    chapter_count integer not null check (chapter_count >= 0),
    level_snapshot integer,
    display_name_snapshot text,
    avatar_snapshot text,
    primary key (period_type, period_key, user_id),
    unique (period_type, period_key, position),
    foreign key (period_type, period_key)
        references public.reader_competition_periods(period_type, period_key) on delete restrict
);
create index if not exists reader_competition_results_user_idx
    on public.reader_competition_period_results(user_id, period_key desc);

create table if not exists public.reader_competition_prize_rules (
    period_type text not null check (period_type in ('daily', 'monthly')),
    rank_from integer not null check (rank_from between 1 and 50),
    rank_to integer not null check (rank_to between rank_from and 50),
    coin_reward integer not null default 0 check (coin_reward between 0 and 1000000),
    vip_days integer not null default 0 check (vip_days between 0 and 365),
    label text not null check (length(trim(label)) between 1 and 160),
    updated_at timestamptz not null default now(),
    updated_by uuid references auth.users(id) on delete set null,
    primary key (period_type, rank_from)
);

create table if not exists public.reader_competition_awards (
    id uuid primary key default gen_random_uuid(),
    period_type text not null,
    period_key date not null,
    user_id uuid not null references auth.users(id) on delete cascade,
    position integer not null check (position > 0),
    points integer not null check (points >= 0),
    chapter_count integer not null check (chapter_count >= 0),
    coins_awarded integer not null default 0 check (coins_awarded >= 0),
    vip_days_awarded integer not null default 0 check (vip_days_awarded >= 0),
    reward_label text not null,
    awarded_at timestamptz not null default now(),
    unique (period_type, period_key, user_id),
    foreign key (period_type, period_key)
        references public.reader_competition_periods(period_type, period_key) on delete restrict
);
create index if not exists reader_competition_awards_user_date_idx
    on public.reader_competition_awards(user_id, awarded_at desc);

alter table public.reader_competition_events enable row level security;
alter table public.reader_competition_periods enable row level security;
alter table public.reader_competition_period_results enable row level security;
alter table public.reader_competition_prize_rules enable row level security;
alter table public.reader_competition_awards enable row level security;
revoke all on public.reader_competition_events, public.reader_competition_periods,
    public.reader_competition_period_results, public.reader_competition_prize_rules,
    public.reader_competition_awards from anon, authenticated;

insert into public.reader_competition_prize_rules
    (period_type, rank_from, rank_to, coin_reward, vip_days, label)
values
    ('daily', 1, 1, 50, 0, 'المركز الأول · 50 عملة ذهبية'),
    ('daily', 2, 2, 35, 0, 'المركز الثاني · 35 عملة ذهبية'),
    ('daily', 3, 3, 25, 0, 'المركز الثالث · 25 عملة ذهبية'),
    ('daily', 4, 10, 10, 0, 'المراكز 4–10 · 10 عملات ذهبية'),
    ('daily', 11, 25, 5, 0, 'المراكز 11–25 · 5 عملات ذهبية'),
    ('daily', 26, 50, 5, 0, 'المراكز 26–50 · 5 عملات ذهبية'),
    ('monthly', 1, 1, 0, 60, 'المركز الأول · VIP لمدة شهرين'),
    ('monthly', 2, 2, 0, 30, 'المركز الثاني · VIP لمدة شهر'),
    ('monthly', 3, 3, 1000, 0, 'المركز الثالث · 1000 عملة ذهبية'),
    ('monthly', 4, 10, 500, 0, 'المراكز 4–10 · 500 عملة ذهبية'),
    ('monthly', 11, 25, 300, 0, 'المراكز 11–25 · 300 عملة ذهبية'),
    ('monthly', 26, 50, 150, 0, 'المراكز 26–50 · 150 عملة ذهبية')
on conflict (period_type, rank_from) do nothing;

insert into public.admin_permissions(role, permission)
values ('owner', 'manage_reader_prizes'), ('admin', 'manage_reader_prizes')
on conflict (role, permission) do nothing;

-- Add a new ledger kind while preserving every kind currently present in production.
alter table public.coin_transactions
    drop constraint if exists coin_transactions_kind_check;
alter table public.coin_transactions
    add constraint coin_transactions_kind_check check (kind in (
        'ad_reward', 'play_purchase', 'download', 'download_refund', 'vip_purchase',
        'daily_login_reward', 'welcome_bonus', 'shop_purchase', 'admin_grant',
        'reading_task_reward', 'chapter_unlock', 'competition_reward'
    ));

-- Extend the existing secure reading completion endpoint. The activity is scored only
-- when this session is server-timed, accepted, and the account has not scored this
-- chapter before. The contest has its own 50-chapter UTC daily cap.
create or replace function public.complete_reading_task_session(p_session_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_user uuid := auth.uid();
    v_session public.reading_task_sessions%rowtype;
    v_elapsed integer;
    v_cap integer;
    v_day date := (now() at time zone 'UTC')::date;
    v_inserted uuid;
    v_competition_event_id uuid;
    v_competition_count integer;
begin
    if v_user is null then raise exception 'authentication required' using errcode = '42501'; end if;
    select * into v_session
      from public.reading_task_sessions
     where id = p_session_id and user_id = v_user
     for update;
    if not found then raise exception 'reading session not found'; end if;
    if v_session.status = 'completed' then
        return jsonb_build_object('accepted', true, 'duplicate', true,
            'chapter_key', v_session.chapter_key, 'competition_points_added', 0);
    end if;
    if v_session.status in ('rejected', 'capped') then
        return jsonb_build_object('accepted', false, 'status', v_session.status,
            'competition_points_added', 0);
    end if;

    v_elapsed := greatest(0, floor(extract(epoch from (now() - v_session.started_at)))::integer);
    if now() > v_session.expires_at or v_elapsed < v_session.required_elapsed_seconds then
        update public.reading_task_sessions
           set status = 'rejected', elapsed_seconds = v_elapsed, completed_at = now()
         where id = v_session.id;
        return jsonb_build_object('accepted', false, 'status', 'min_elapsed',
            'elapsed_seconds', v_elapsed, 'competition_points_added', 0);
    end if;

    perform pg_advisory_xact_lock(hashtext(v_user::text), 982701);
    select max_daily_completions into v_cap
      from public.reading_task_settings where id = true;
    v_cap := coalesce(v_cap, 50);
    if (select count(*) from public.reading_task_completions
         where user_id = v_user and completion_date = v_day) >= v_cap then
        update public.reading_task_sessions
           set status = 'capped', elapsed_seconds = v_elapsed, completed_at = now()
         where id = v_session.id;
        return jsonb_build_object('accepted', false, 'status', 'daily_cap',
            'competition_points_added', 0);
    end if;

    insert into public.reading_task_completions(user_id, chapter_key, session_id, completion_date)
    values (v_user, v_session.chapter_key, v_session.id, v_day)
    on conflict (user_id, chapter_key, completion_date) do nothing
    returning id into v_inserted;

    if v_inserted is not null then
        select count(*)::integer into v_competition_count
          from public.reader_competition_events
         where user_id = v_user and score_day = v_day;
        if v_competition_count < 50 then
            insert into public.reader_competition_events(user_id, chapter_key, score_day, points, completed_at)
            values (v_user, v_session.chapter_key, v_day, 10, now())
            on conflict (user_id, chapter_key) do nothing
            returning id into v_competition_event_id;
        end if;
    end if;

    update public.reading_task_sessions
       set status = 'completed', elapsed_seconds = v_elapsed, completed_at = now()
     where id = v_session.id;
    return jsonb_build_object(
        'accepted', true,
        'duplicate', v_inserted is null or v_competition_event_id is null,
        'chapter_key', v_session.chapter_key,
        'competition_points_added', case when v_competition_event_id is null then 0 else 10 end
    );
end;
$$;
revoke all on function public.complete_reading_task_session(uuid) from public, anon;
grant execute on function public.complete_reading_task_session(uuid) to authenticated;

create or replace function public.close_reader_competition_period(p_period_type text, p_period_key date)
returns void
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_start_at timestamptz;
    v_end_at timestamptz;
    v_inserted integer;
    v_participants integer;
    v_award record;
    v_membership public.vip_memberships%rowtype;
    v_expiry timestamptz;
    v_tx_id uuid;
begin
    if p_period_type not in ('daily', 'monthly') or p_period_key is null then
        raise exception 'invalid competition period';
    end if;
    if p_period_type = 'daily' then
        v_start_at := p_period_key::timestamp at time zone 'UTC';
        v_end_at := (p_period_key + 1)::timestamp at time zone 'UTC';
    else
        if date_trunc('month', p_period_key::timestamp)::date <> p_period_key then
            raise exception 'monthly period key must be the first day of a month';
        end if;
        v_start_at := p_period_key::timestamp at time zone 'UTC';
        v_end_at := (p_period_key + interval '1 month')::timestamp at time zone 'UTC';
    end if;
    if v_end_at > now() then return; end if;

    perform pg_advisory_xact_lock(hashtext('reader_competition'), hashtext(p_period_type || ':' || p_period_key::text));
    if exists (
        select 1 from public.reader_competition_periods
         where period_type = p_period_type and period_key = p_period_key
    ) then return; end if;

    insert into public.reader_competition_periods(period_type, period_key, starts_at, ends_at)
    values (p_period_type, p_period_key, v_start_at, v_end_at)
    on conflict do nothing;
    get diagnostics v_inserted = row_count;
    if v_inserted = 0 then return; end if;

    if p_period_type = 'daily' then
        with counts as (
            select e.user_id, count(*)::integer as chapter_count,
                   min(e.completed_at) as first_completed_at
              from public.reader_competition_events e
             where e.score_day = p_period_key
             group by e.user_id
        ), ranked as (
            select c.user_id,
                   row_number() over (
                       order by (least(c.chapter_count, 50) * 10 + case when c.chapter_count >= 5 then 20 else 0 end) desc,
                                c.chapter_count desc, c.first_completed_at asc, c.user_id asc
                   )::integer as position,
                   (least(c.chapter_count, 50) * 10 + case when c.chapter_count >= 5 then 20 else 0 end)::integer as points,
                   c.chapter_count
              from counts c
        )
        insert into public.reader_competition_period_results
            (period_type, period_key, user_id, position, points, chapter_count,
             level_snapshot, display_name_snapshot, avatar_snapshot)
        select p_period_type, p_period_key, r.user_id, r.position, r.points, r.chapter_count,
               case when coalesce(p.profile_visibility, 'public') = 'public' then p.level else null end,
               case when coalesce(p.profile_visibility, 'public') = 'public'
                    then nullif(nullif(trim(p.display_name), ''), 'قارئ السلايم') else null end,
               case when coalesce(p.profile_visibility, 'public') = 'public'
                         and length(coalesce(p.avatar_data, '')) <= 65536
                    then nullif(p.avatar_data, '') else null end
          from ranked r
          left join public.user_profiles p on p.user_id = r.user_id;
    else
        with per_day as (
            select e.user_id, e.score_day, count(*)::integer as chapter_count,
                   min(e.completed_at) as first_completed_at
              from public.reader_competition_events e
             where e.score_day >= p_period_key
               and e.score_day < (p_period_key + interval '1 month')::date
             group by e.user_id, e.score_day
        ), counts as (
            select d.user_id, sum(d.chapter_count)::integer as chapter_count,
                   min(d.first_completed_at) as first_completed_at,
                   sum(d.chapter_count * 10 + case when d.chapter_count >= 3 then 10 else 0 end)::integer as points
              from per_day d
             group by d.user_id
        ), ranked as (
            select c.user_id,
                   row_number() over (order by c.points desc, c.chapter_count desc,
                                               c.first_completed_at asc, c.user_id asc)::integer as position,
                   c.points, c.chapter_count
              from counts c
        )
        insert into public.reader_competition_period_results
            (period_type, period_key, user_id, position, points, chapter_count,
             level_snapshot, display_name_snapshot, avatar_snapshot)
        select p_period_type, p_period_key, r.user_id, r.position, r.points, r.chapter_count,
               case when coalesce(p.profile_visibility, 'public') = 'public' then p.level else null end,
               case when coalesce(p.profile_visibility, 'public') = 'public'
                    then nullif(nullif(trim(p.display_name), ''), 'قارئ السلايم') else null end,
               case when coalesce(p.profile_visibility, 'public') = 'public'
                         and length(coalesce(p.avatar_data, '')) <= 65536
                    then nullif(p.avatar_data, '') else null end
          from ranked r
          left join public.user_profiles p on p.user_id = r.user_id;
    end if;

    select count(*)::integer into v_participants
      from public.reader_competition_period_results
     where period_type = p_period_type and period_key = p_period_key;
    update public.reader_competition_periods
       set participant_count = coalesce(v_participants, 0), closed_at = now()
     where period_type = p_period_type and period_key = p_period_key;

    insert into public.reader_competition_awards
        (period_type, period_key, user_id, position, points, chapter_count,
         coins_awarded, vip_days_awarded, reward_label)
    select r.period_type, r.period_key, r.user_id, r.position, r.points, r.chapter_count,
           coalesce(pr.coin_reward, 0), coalesce(pr.vip_days, 0),
           coalesce(pr.label, case when r.period_type = 'monthly'
               then 'لم تصل إلى أفضل 50 هذا الموسم؛ واصل القراءة للموسم القادم.'
               else 'لم تصل إلى أفضل 50 اليوم؛ حاول مجددًا غدًا.' end)
      from public.reader_competition_period_results r
      left join public.reader_competition_prize_rules pr
        on pr.period_type = r.period_type and r.position between pr.rank_from and pr.rank_to
     where r.period_type = p_period_type and r.period_key = p_period_key
    on conflict (period_type, period_key, user_id) do nothing;

    for v_award in
        select a.id, a.user_id, a.period_type, a.period_key, a.coins_awarded, a.vip_days_awarded
          from public.reader_competition_awards a
         where a.period_type = p_period_type and a.period_key = p_period_key
           and (a.coins_awarded > 0 or a.vip_days_awarded > 0)
         order by a.position
         for update
    loop
        if v_award.coins_awarded > 0 then
            insert into public.coin_transactions(user_id, delta, kind, idempotency_key, reference_id)
            values (
                v_award.user_id,
                v_award.coins_awarded,
                'competition_reward',
                'reader_competition:' || v_award.period_type || ':' || v_award.period_key::text || ':' || v_award.user_id::text,
                v_award.period_type || ':' || v_award.period_key::text
            )
            on conflict (user_id, idempotency_key) do nothing
            returning id into v_tx_id;
            if v_tx_id is not null then
                insert into public.coin_wallets(user_id) values (v_award.user_id)
                on conflict (user_id) do nothing;
                update public.coin_wallets
                   set balance = balance + v_award.coins_awarded, updated_at = now()
                 where user_id = v_award.user_id;
            end if;
        end if;

        if v_award.vip_days_awarded > 0 then
            select * into v_membership
              from public.vip_memberships where user_id = v_award.user_id for update;
            if found and v_membership.plan = 'lifetime' and v_membership.expires_at is null then
                update public.reader_competition_awards
                   set vip_days_awarded = 0,
                       reward_label = reward_label || ' (عضوية دائمة مفعلة)'
                 where id = v_award.id;
            elsif found then
                v_expiry := greatest(coalesce(v_membership.expires_at, now()), now())
                            + make_interval(days => v_award.vip_days_awarded);
                update public.vip_memberships
                   set expires_at = v_expiry, updated_at = now()
                 where user_id = v_award.user_id;
            else
                v_expiry := now() + make_interval(days => v_award.vip_days_awarded);
                insert into public.vip_memberships(user_id, plan, started_at, expires_at, updated_at)
                values (v_award.user_id, 'month', now(), v_expiry, now())
                on conflict (user_id) do nothing;
            end if;
        end if;
        v_tx_id := null;
    end loop;
end;
$$;
revoke all on function public.close_reader_competition_period(text, date) from public, anon, authenticated;

create or replace function public.close_reader_competition_periods()
returns integer
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_day date;
    v_month date;
    v_today date := (now() at time zone 'UTC')::date;
    v_current_month date := date_trunc('month', now() at time zone 'UTC')::date;
    v_processed integer := 0;
begin
    for v_day in
        select distinct e.score_day
          from public.reader_competition_events e
         where e.score_day < v_today
           and not exists (
               select 1 from public.reader_competition_periods p
                where p.period_type = 'daily' and p.period_key = e.score_day
           )
         order by e.score_day
         limit 370
    loop
        perform public.close_reader_competition_period('daily', v_day);
        v_processed := v_processed + 1;
    end loop;

    for v_month in
        select distinct date_trunc('month', e.score_day::timestamp)::date
          from public.reader_competition_events e
         where date_trunc('month', e.score_day::timestamp)::date < v_current_month
           and not exists (
               select 1 from public.reader_competition_periods p
                where p.period_type = 'monthly'
                  and p.period_key = date_trunc('month', e.score_day::timestamp)::date
           )
         order by date_trunc('month', e.score_day::timestamp)::date
         limit 120
    loop
        perform public.close_reader_competition_period('monthly', v_month);
        v_processed := v_processed + 1;
    end loop;
    return v_processed;
end;
$$;
revoke all on function public.close_reader_competition_periods() from public, anon, authenticated;

create or replace function public.get_reader_competition(p_period_type text)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_user uuid := auth.uid();
    v_now_utc timestamp without time zone := now() at time zone 'UTC';
    v_period_key date;
    v_period_end timestamptz;
    v_top jsonb := '[]'::jsonb;
    v_me jsonb;
    v_prizes jsonb := '[]'::jsonb;
    v_awards jsonb := '[]'::jsonb;
begin
    if v_user is null then raise exception 'authentication required' using errcode = '42501'; end if;
    if p_period_type not in ('daily', 'monthly') then raise exception 'invalid competition period'; end if;

    perform public.close_reader_competition_periods();
    if p_period_type = 'daily' then
        v_period_key := v_now_utc::date;
        v_period_end := (v_period_key + 1)::timestamp at time zone 'UTC';
    else
        v_period_key := date_trunc('month', v_now_utc)::date;
        v_period_end := (v_period_key + interval '1 month')::timestamp at time zone 'UTC';
    end if;

    if p_period_type = 'daily' then
        with counts as (
            select e.user_id, count(*)::integer as chapter_count, min(e.completed_at) as first_completed_at
              from public.reader_competition_events e
             where e.score_day = v_period_key
             group by e.user_id
        ), ranked as (
            select c.user_id,
                   row_number() over (
                       order by (least(c.chapter_count, 50) * 10 + case when c.chapter_count >= 5 then 20 else 0 end) desc,
                                c.chapter_count desc, c.first_completed_at asc, c.user_id asc
                   )::integer as position,
                   (least(c.chapter_count, 50) * 10 + case when c.chapter_count >= 5 then 20 else 0 end)::integer as points,
                   c.chapter_count
              from counts c
        ), public_rows as (
            select r.*, p.display_name, p.avatar_data, p.level, p.profile_visibility, p.reading_stats_visibility
              from ranked r left join public.user_profiles p on p.user_id = r.user_id
        )
        select coalesce((
                   select jsonb_agg(jsonb_build_object(
                       'position', q.position,
                       'display_name', case when coalesce(q.profile_visibility, 'public') = 'public'
                           then nullif(nullif(trim(q.display_name), ''), 'قارئ السلايم') else null end,
                       'avatar_data', case when coalesce(q.profile_visibility, 'public') = 'public'
                                                  and length(coalesce(q.avatar_data, '')) <= 65536
                           then nullif(q.avatar_data, '') else null end,
                       'level', case when coalesce(q.profile_visibility, 'public') = 'public' then q.level else null end,
                       'chapter_count', case when coalesce(q.reading_stats_visibility, 'public') = 'public'
                           then q.chapter_count else null end,
                       'points', q.points
                   ) order by q.position)
                   from public_rows q where q.position <= 50
               ), '[]'::jsonb),
               coalesce((
                   select jsonb_build_object(
                       'position', me.position,
                       'points', me.points,
                       'chapter_count', me.chapter_count,
                       'points_to_next', case when me.position > 1 then above.points - me.points else null end,
                       'next_position', case when me.position > 1 then me.position - 1 else null end
                   )
                   from public_rows me
                   left join public_rows above on above.position = me.position - 1
                   where me.user_id = v_user
               ), jsonb_build_object('position', null, 'points', 0, 'chapter_count', 0,
                                     'points_to_next', null, 'next_position', null))
          into v_top, v_me;
    else
        with per_day as (
            select e.user_id, e.score_day, count(*)::integer as chapter_count,
                   min(e.completed_at) as first_completed_at
              from public.reader_competition_events e
             where e.score_day >= v_period_key
               and e.score_day < (v_period_key + interval '1 month')::date
             group by e.user_id, e.score_day
        ), counts as (
            select d.user_id, sum(d.chapter_count)::integer as chapter_count,
                   min(d.first_completed_at) as first_completed_at,
                   sum(d.chapter_count * 10 + case when d.chapter_count >= 3 then 10 else 0 end)::integer as points
              from per_day d group by d.user_id
        ), ranked as (
            select c.user_id, row_number() over (order by c.points desc, c.chapter_count desc,
                c.first_completed_at asc, c.user_id asc)::integer as position, c.points, c.chapter_count
              from counts c
        ), public_rows as (
            select r.*, p.display_name, p.avatar_data, p.level, p.profile_visibility, p.reading_stats_visibility
              from ranked r left join public.user_profiles p on p.user_id = r.user_id
        )
        select coalesce((
                   select jsonb_agg(jsonb_build_object(
                       'position', q.position,
                       'display_name', case when coalesce(q.profile_visibility, 'public') = 'public'
                           then nullif(nullif(trim(q.display_name), ''), 'قارئ السلايم') else null end,
                       'avatar_data', case when coalesce(q.profile_visibility, 'public') = 'public'
                                                  and length(coalesce(q.avatar_data, '')) <= 65536
                           then nullif(q.avatar_data, '') else null end,
                       'level', case when coalesce(q.profile_visibility, 'public') = 'public' then q.level else null end,
                       'chapter_count', case when coalesce(q.reading_stats_visibility, 'public') = 'public'
                           then q.chapter_count else null end,
                       'points', q.points
                   ) order by q.position)
                   from public_rows q where q.position <= 50
               ), '[]'::jsonb),
               coalesce((
                   select jsonb_build_object(
                       'position', me.position,
                       'points', me.points,
                       'chapter_count', me.chapter_count,
                       'points_to_next', case when me.position > 1 then above.points - me.points else null end,
                       'next_position', case when me.position > 1 then me.position - 1 else null end
                   )
                   from public_rows me
                   left join public_rows above on above.position = me.position - 1
                   where me.user_id = v_user
               ), jsonb_build_object('position', null, 'points', 0, 'chapter_count', 0,
                                     'points_to_next', null, 'next_position', null))
          into v_top, v_me;
    end if;

    select coalesce(jsonb_agg(jsonb_build_object(
        'rank_from', r.rank_from, 'rank_to', r.rank_to,
        'coin_reward', r.coin_reward, 'vip_days', r.vip_days, 'label', r.label
    ) order by r.rank_from), '[]'::jsonb)
      into v_prizes
      from public.reader_competition_prize_rules r
     where r.period_type = p_period_type;

    select coalesce(jsonb_agg(jsonb_build_object(
        'period_type', a.period_type, 'period_key', a.period_key,
        'position', a.position, 'points', a.points, 'chapter_count', a.chapter_count,
        'coins_awarded', a.coins_awarded, 'vip_days_awarded', a.vip_days_awarded,
        'reward_label', a.reward_label, 'awarded_at', a.awarded_at
    ) order by a.awarded_at desc), '[]'::jsonb)
      into v_awards
      from (
          select * from public.reader_competition_awards
           where user_id = v_user
           order by awarded_at desc
           limit 12
      ) a;

    return jsonb_build_object(
        'period_type', p_period_type,
        'period_key', v_period_key,
        'server_now', now(),
        'period_ends_at', v_period_end,
        'seconds_left', greatest(0, floor(extract(epoch from (v_period_end - now())))::integer),
        'leaderboard', v_top,
        'me', v_me,
        'prizes', v_prizes,
        'my_awards', v_awards
    );
end;
$$;
revoke all on function public.get_reader_competition(text) from public, anon;
grant execute on function public.get_reader_competition(text) to authenticated;

create or replace function public.update_reader_competition_prize(
    p_period_type text,
    p_rank_from integer,
    p_rank_to integer,
    p_coin_reward integer,
    p_vip_days integer,
    p_reason text
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_actor uuid := auth.uid();
    v_before public.reader_competition_prize_rules%rowtype;
begin
    if v_actor is null or not public.has_admin_permission('manage_reader_prizes') then
        raise exception 'not authorized' using errcode = '42501';
    end if;
    if p_period_type not in ('daily', 'monthly')
       or p_rank_from not between 1 and 50
       or p_rank_to not between p_rank_from and 50
       or p_coin_reward not between 0 and 1000000
       or p_vip_days not between 0 and 365
       or length(trim(coalesce(p_reason, ''))) not between 4 and 500 then
        raise exception 'invalid prize settings';
    end if;
    if exists (
        select 1 from public.reader_competition_prize_rules r
         where r.period_type = p_period_type and r.rank_from <> p_rank_from
           and not (p_rank_to < r.rank_from or p_rank_from > r.rank_to)
    ) then raise exception 'prize rank ranges overlap'; end if;

    select * into v_before
      from public.reader_competition_prize_rules
     where period_type = p_period_type and rank_from = p_rank_from
     for update;
    if not found then raise exception 'prize range not found'; end if;

    update public.reader_competition_prize_rules
       set rank_to = p_rank_to, coin_reward = p_coin_reward, vip_days = p_vip_days,
           updated_at = now(), updated_by = v_actor
     where period_type = p_period_type and rank_from = p_rank_from;

    insert into public.admin_audit_logs(actor_id, action, target_type, target_id, reason, metadata)
    values (
        v_actor, 'update_reader_prize', 'reader_competition_prize',
        p_period_type || ':' || p_rank_from::text, trim(p_reason),
        jsonb_build_object(
            'before', jsonb_build_object('rank_to', v_before.rank_to,
                'coin_reward', v_before.coin_reward, 'vip_days', v_before.vip_days, 'label', v_before.label),
            'after', jsonb_build_object('rank_to', p_rank_to,
                'coin_reward', p_coin_reward, 'vip_days', p_vip_days)
        )
    );
    return jsonb_build_object('updated', true);
end;
$$;
revoke all on function public.update_reader_competition_prize(text, integer, integer, integer, integer, text)
    from public, anon;
grant execute on function public.update_reader_competition_prize(text, integer, integer, integer, integer, text)
    to authenticated;

-- pg_cron is available in the project. The job closes all ended periods once a day;
-- get_reader_competition also performs catch-up so a delayed job never hides rewards.
create extension if not exists pg_cron with schema pg_catalog;
do $$
begin
    if not exists (select 1 from cron.job where jobname = 'msl_reader_competition_close') then
        perform cron.schedule(
            'msl_reader_competition_close',
            '5 0 * * *',
            'select public.close_reader_competition_periods();'
        );
    end if;
end;
$$;

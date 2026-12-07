-- Rank XP potion uses also add the same number of points to Best Readers.
-- The ledger is server-owned and idempotent through the existing request_id.
alter table public.reader_competition_events
    drop constraint if exists reader_competition_events_chapter_key_check;
alter table public.reader_competition_events
    add constraint reader_competition_events_chapter_key_check check (
        length(chapter_key) between 9 and 100
        and (chapter_key ~ '^manga:[0-9]+:[0-9]+$'
             or chapter_key ~ '^manga:[0-9a-f]{64}$'
             or chapter_key ~ '^potion:[0-9a-f-]{36}$')
    );
alter table public.reader_competition_events
    drop constraint if exists reader_competition_events_points_check;
alter table public.reader_competition_events
    add constraint reader_competition_events_points_check check (points > 0);
alter table public.reader_competition_events
    add column if not exists event_type text not null default 'chapter';
alter table public.reader_competition_events
    drop constraint if exists reader_competition_events_event_type_check;
alter table public.reader_competition_events
    add constraint reader_competition_events_event_type_check check (event_type in ('chapter', 'potion'));

create or replace function public.use_inventory_item(p_inventory_id uuid, p_request_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions, pg_temp
as $$
declare
    v_user uuid := auth.uid();
    v_inventory public.user_inventory%rowtype;
    v_item public.shop_items%rowtype;
    v_existing public.rank_xp_uses%rowtype;
    v_profile public.user_profiles%rowtype;
    v_points integer;
    v_before integer;
    v_after integer;
    v_old_rank text;
    v_new_rank text;
begin
    if v_user is null then raise exception 'authentication required'; end if;
    if p_inventory_id is null or p_request_id is null then raise exception 'invalid request'; end if;

    select * into v_existing from public.rank_xp_uses
      where user_id = v_user and request_id = p_request_id;
    if found then
        return jsonb_build_object('ok', true, 'already_processed', true,
            'rank_xp', v_existing.rank_xp_after, 'rank', v_existing.rank_after,
            'points_added', v_existing.points_added);
    end if;

    select * into v_inventory from public.user_inventory
      where id = p_inventory_id and user_id = v_user for update;
    if not found or v_inventory.quantity < 1 then
        return jsonb_build_object('ok', false, 'reason', 'not_owned');
    end if;

    select * into v_item from public.shop_items
      where id = v_inventory.item_id and item_type = 'potion' and active
        and (start_at is null or start_at <= now()) and (end_at is null or end_at > now())
      for share;
    if not found then return jsonb_build_object('ok', false, 'reason', 'unavailable'); end if;
    if coalesce(v_item.payload->>'effect_type', '') <> 'rank_xp' then
        return jsonb_build_object('ok', false, 'reason', 'unsupported_effect');
    end if;

    v_points := (v_item.payload->>'effect_value')::integer;
    if v_points < 1 or v_points > 40 then
        raise exception 'invalid rank XP potion configuration';
    end if;

    insert into public.user_profiles(user_id, display_name)
    values (v_user, 'قارئ السلايم') on conflict (user_id) do nothing;
    select * into v_profile from public.user_profiles where user_id = v_user for update;
    v_before := v_profile.rank_xp;
    v_old_rank := coalesce(v_profile.rank, 'F');
    v_after := v_before + v_points;
    v_new_rank := case
        when v_old_rank = 'SSS+' then 'SSS+'
        when v_after >= 5500 then 'SS+'
        when v_after >= 3500 then 'SS'
        when v_after >= 2000 then 'S'
        when v_after >= 1200 then 'A'
        when v_after >= 700 then 'B'
        when v_after >= 350 then 'C'
        when v_after >= 150 then 'D'
        when v_after >= 50 then 'E'
        else 'F'
    end;

    update public.user_inventory
      set quantity = quantity - 1, updated_at = now()
      where id = v_inventory.id and user_id = v_user and quantity > 0;
    if not found then return jsonb_build_object('ok', false, 'reason', 'not_owned'); end if;

    update public.user_profiles
      set rank_xp = v_after, rank = v_new_rank, updated_at = now()
      where user_id = v_user;

    insert into public.rank_xp_uses
      (user_id, inventory_id, item_id, request_id, points_added,
       rank_xp_before, rank_xp_after, rank_before, rank_after)
    values
      (v_user, v_inventory.id, v_item.id, p_request_id, v_points,
       v_before, v_after, v_old_rank, v_new_rank);

    insert into public.reader_competition_events
      (user_id, chapter_key, score_day, points, completed_at, event_type)
    values
      (v_user, 'potion:' || p_request_id::text, (now() at time zone 'UTC')::date,
       v_points, now(), 'potion');

    return jsonb_build_object('ok', true, 'already_processed', false,
        'rank_xp', v_after, 'rank', v_new_rank, 'points_added', v_points,
        'rank_changed', v_old_rank <> v_new_rank, 'quantity', v_inventory.quantity - 1);
end;
$$;


revoke all on function public.use_inventory_item(uuid, uuid) from public, anon;
grant execute on function public.use_inventory_item(uuid, uuid) to authenticated;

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
    v_my_avatar text;
    v_prizes jsonb := '[]'::jsonb;
    v_awards jsonb := '[]'::jsonb;
begin
    if v_user is null then
        raise exception 'authentication required' using errcode = '42501';
    end if;
    if p_period_type is null or p_period_type not in ('daily', 'weekly', 'monthly', 'all_time') then
        raise exception 'invalid competition period';
    end if;

    -- Closing old reward periods is needed only for the existing daily/monthly contests.
    if p_period_type in ('daily', 'monthly') then
        perform public.close_reader_competition_periods();
    end if;

    if p_period_type = 'daily' then
        v_period_key := v_now_utc::date;
        v_period_end := (v_period_key + 1)::timestamp at time zone 'UTC';
    elsif p_period_type = 'weekly' then
        v_period_key := date_trunc('week', v_now_utc)::date;
        v_period_end := (v_period_key + 7)::timestamp at time zone 'UTC';
    elsif p_period_type = 'monthly' then
        v_period_key := date_trunc('month', v_now_utc)::date;
        v_period_end := (v_period_key + interval '1 month')::timestamp at time zone 'UTC';
    else
        -- Lifetime ranking has no bounded period or countdown.
        v_period_key := null;
        v_period_end := null;
    end if;

    if p_period_type = 'daily' then
        with counts as (
            select e.user_id,
                   count(*) filter (where e.event_type = 'chapter')::integer as chapter_count,
                   coalesce(sum(e.points) filter (where e.event_type = 'potion'), 0)::integer as potion_points,
                   min(e.completed_at) as first_completed_at
              from public.reader_competition_events e
             where e.score_day = v_period_key
             group by e.user_id
        ), ranked as (
            select c.user_id,
                   row_number() over (
                       order by (least(c.chapter_count, 50) * 10 + case when c.chapter_count >= 5 then 20 else 0 end + c.potion_points) desc,
                                c.chapter_count desc, c.first_completed_at asc, c.user_id asc
                   )::integer as position,
                   (least(c.chapter_count, 50) * 10 + case when c.chapter_count >= 5 then 20 else 0 end + c.potion_points)::integer as points,
                   c.chapter_count
              from counts c
        ), public_rows as (
            select r.*, p.display_name, p.avatar_data, p.level, p.profile_visibility, p.reading_stats_visibility
              from ranked r left join public.user_profiles p on p.user_id = r.user_id
        )
        select coalesce((
                   select jsonb_agg(jsonb_build_object(
                       'position', q.position,
                       'user_id', q.user_id,
                       'display_name', case when coalesce(q.profile_visibility, 'public') <> 'private'
                           then nullif(nullif(trim(q.display_name), ''), 'قارئ السلايم') else null end,
                       'avatar_data', case when coalesce(q.profile_visibility, 'public') <> 'private'
                                                  and length(coalesce(q.avatar_data, '')) <= 65536
                           then nullif(q.avatar_data, '') else null end,
                       'level', case when coalesce(q.profile_visibility, 'public') <> 'private' then q.level else null end,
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
    elsif p_period_type = 'monthly' then
        with per_day as (
            select e.user_id, e.score_day,
                   count(*) filter (where e.event_type = 'chapter')::integer as chapter_count,
                   coalesce(sum(e.points) filter (where e.event_type = 'potion'), 0)::integer as potion_points,
                   min(e.completed_at) as first_completed_at
              from public.reader_competition_events e
             where e.score_day >= v_period_key
               and e.score_day < (v_period_key + interval '1 month')::date
             group by e.user_id, e.score_day
        ), counts as (
            select d.user_id, sum(d.chapter_count)::integer as chapter_count,
                   min(d.first_completed_at) as first_completed_at,
                   sum(d.chapter_count * 10 + case when d.chapter_count >= 3 then 10 else 0 end + d.potion_points)::integer as points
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
                       'user_id', q.user_id,
                       'display_name', case when coalesce(q.profile_visibility, 'public') <> 'private'
                           then nullif(nullif(trim(q.display_name), ''), 'قارئ السلايم') else null end,
                       'avatar_data', case when coalesce(q.profile_visibility, 'public') <> 'private'
                                                  and length(coalesce(q.avatar_data, '')) <= 65536
                           then nullif(q.avatar_data, '') else null end,
                       'level', case when coalesce(q.profile_visibility, 'public') <> 'private' then q.level else null end,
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
        -- Weekly uses the same per-day bonus as monthly; lifetime sums this rule
        -- across all score days, without creating periods or awarding prizes.
        with per_day as (
            select e.user_id, e.score_day,
                   count(*) filter (where e.event_type = 'chapter')::integer as chapter_count,
                   coalesce(sum(e.points) filter (where e.event_type = 'potion'), 0)::integer as potion_points,
                   min(e.completed_at) as first_completed_at
              from public.reader_competition_events e
             where p_period_type = 'all_time'
                or (e.score_day >= v_period_key and e.score_day < (v_period_key + 7))
             group by e.user_id, e.score_day
        ), counts as (
            select d.user_id, sum(d.chapter_count)::integer as chapter_count,
                   min(d.first_completed_at) as first_completed_at,
                   sum(d.chapter_count * 10 + case when d.chapter_count >= 3 then 10 else 0 end + d.potion_points)::integer as points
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
                       'user_id', q.user_id,
                       'display_name', case when coalesce(q.profile_visibility, 'public') <> 'private'
                           then nullif(nullif(trim(q.display_name), ''), 'قارئ السلايم') else null end,
                       'avatar_data', case when coalesce(q.profile_visibility, 'public') <> 'private'
                                                  and length(coalesce(q.avatar_data, '')) <= 65536
                           then nullif(q.avatar_data, '') else null end,
                       'level', case when coalesce(q.profile_visibility, 'public') <> 'private' then q.level else null end,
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

    -- The authenticated caller may always see their own avatar, independent of
    -- public-profile visibility settings; other readers retain the existing rules.
    select case when length(coalesce(p.avatar_data, '')) <= 65536
                then nullif(p.avatar_data, '') else null end
      into v_my_avatar
      from public.user_profiles p
     where p.user_id = v_user;
    v_me := coalesce(v_me, '{}'::jsonb) || jsonb_build_object('avatar_data', v_my_avatar);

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
        'seconds_left', case when v_period_end is null then 0
            else greatest(0, floor(extract(epoch from (v_period_end - now())))::integer) end,
        'leaderboard', v_top,
        'me', v_me,
        'prizes', v_prizes,
        'my_awards', v_awards
    );
end;
$$;

revoke all on function public.get_reader_competition(text) from public, anon;
grant execute on function public.get_reader_competition(text) to authenticated;

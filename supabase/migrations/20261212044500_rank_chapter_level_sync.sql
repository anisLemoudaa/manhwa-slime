create or replace function public.award_rank_xp_for_chapter(p_chapter_key text)
returns jsonb
language plpgsql
security definer
set search_path = public, extensions, pg_temp
as $$
declare
    v_user uuid := auth.uid();
    v_profile public.user_profiles%rowtype;
    v_inserted integer;
    v_after integer;
    v_old_rank text;
    v_new_rank text;
    v_old_level integer;
    v_new_level integer;
    v_level_xp integer;
    v_next_level_cost integer;
begin
    if v_user is null then raise exception 'authentication required'; end if;
    if p_chapter_key is null or length(trim(p_chapter_key)) not between 1 and 240 then
        raise exception 'invalid chapter key';
    end if;

    insert into public.user_profiles(user_id, display_name)
    values (v_user, 'قارئ السلايم') on conflict (user_id) do nothing;
    select * into v_profile from public.user_profiles where user_id = v_user for update;

    if exists (
        select 1 from public.rank_xp_chapter_rewards
        where user_id = v_user and created_at > now() - interval '15 seconds'
    ) then
        return jsonb_build_object(
            'ok', false,
            'reason', 'rate_limited',
            'rank_xp', v_profile.rank_xp,
            'rank', v_profile.rank,
            'level', v_profile.level
        );
    end if;

    insert into public.rank_xp_chapter_rewards(user_id, chapter_key)
    values (v_user, trim(p_chapter_key)) on conflict (user_id, chapter_key) do nothing;
    get diagnostics v_inserted = row_count;
    if v_inserted = 0 then
        return jsonb_build_object(
            'ok', true,
            'already_rewarded', true,
            'rank_xp', v_profile.rank_xp,
            'rank', v_profile.rank,
            'level', v_profile.level
        );
    end if;

    v_after := v_profile.rank_xp + 1;
    v_old_rank := coalesce(v_profile.rank, 'F');
    v_old_level := greatest(coalesce(v_profile.level, 1), 1);
    v_new_rank := case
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

    -- Match the progressive level thresholds used by use_inventory_item:
    -- costs start at 25 XP, then increase by 5/10/15... up to 40 XP per level.
    v_new_level := 1;
    v_level_xp := 0;
    v_next_level_cost := 25;
    while v_after >= v_level_xp + v_next_level_cost loop
        v_level_xp := v_level_xp + v_next_level_cost;
        v_new_level := v_new_level + 1;
        v_next_level_cost := v_next_level_cost + least(40, 5 * floor((v_new_level + 2) / 2)::integer);
    end loop;
    v_new_level := greatest(v_old_level, v_new_level);

    update public.user_profiles
       set rank_xp = v_after,
           rank = v_new_rank,
           level = v_new_level,
           updated_at = now()
     where user_id = v_user;

    return jsonb_build_object(
        'ok', true,
        'already_rewarded', false,
        'rank_xp', v_after,
        'rank', v_new_rank,
        'level', v_new_level,
        'points_added', 1,
        'rank_changed', v_old_rank <> v_new_rank,
        'level_changed', v_old_level <> v_new_level
    );
end;
$$;

revoke all on function public.award_rank_xp_for_chapter(text) from public, anon;
grant execute on function public.award_rank_xp_for_chapter(text) to authenticated;

-- Backfill profiles whose rank XP already crosses one or more level thresholds.
do $$
declare
    v_profile record;
    v_level integer;
    v_level_xp integer;
    v_next_level_cost integer;
begin
    for v_profile in
        select user_id, rank_xp, level
          from public.user_profiles
    loop
        v_level := 1;
        v_level_xp := 0;
        v_next_level_cost := 25;
        while v_profile.rank_xp >= v_level_xp + v_next_level_cost loop
            v_level_xp := v_level_xp + v_next_level_cost;
            v_level := v_level + 1;
            v_next_level_cost := v_next_level_cost + least(40, 5 * floor((v_level + 2) / 2)::integer);
        end loop;

        if coalesce(v_profile.level, 1) < v_level then
            update public.user_profiles
               set level = v_level,
                   updated_at = now()
             where user_id = v_profile.user_id;
        end if;
    end loop;
end;
$$;

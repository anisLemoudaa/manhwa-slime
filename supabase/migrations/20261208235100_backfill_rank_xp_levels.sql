-- Backfill levels for profiles that already accumulated rank XP before the fix.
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
        while coalesce(v_profile.rank_xp, 0) >= v_level_xp + v_next_level_cost loop
            v_level_xp := v_level_xp + v_next_level_cost;
            v_level := v_level + 1;
            v_next_level_cost := v_next_level_cost + least(40, 5 * floor((v_level + 2) / 2)::integer);
        end loop;

        update public.user_profiles
           set level = greatest(coalesce(level, 1), v_level), updated_at = now()
         where user_id = v_profile.user_id;
    end loop;
end;
$$;

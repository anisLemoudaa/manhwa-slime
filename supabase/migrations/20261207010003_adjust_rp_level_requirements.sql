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
    v_new_level integer;
    v_level_xp integer;
    v_next_level_cost integer;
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
    -- Progressive RP levels: per-level costs start at 25, then 35, 45, 60,
    -- with increases growing gradually from 10 up to a maximum of 40.
    v_new_level := 1;
    v_level_xp := 0;
    v_next_level_cost := 25;
    while v_after >= v_level_xp + v_next_level_cost loop
        v_level_xp := v_level_xp + v_next_level_cost;
        v_new_level := v_new_level + 1;
        v_next_level_cost := v_next_level_cost + least(40, 5 * floor((v_new_level + 2) / 2)::integer);
    end loop;

    update public.user_inventory
      set quantity = quantity - 1, updated_at = now()
      where id = v_inventory.id and user_id = v_user and quantity > 0;
    if not found then return jsonb_build_object('ok', false, 'reason', 'not_owned'); end if;

    update public.user_profiles
      set rank_xp = v_after,
          rank = v_new_rank,
          level = greatest(coalesce(level, 1), v_new_level),
          updated_at = now()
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
        'rank_xp', v_after, 'rank', v_new_rank, 'level', greatest(v_profile.level, v_new_level),
        'points_added', v_points, 'rank_changed', v_old_rank <> v_new_rank,
        'level_changed', greatest(v_profile.level, v_new_level) <> v_profile.level,
        'quantity', v_inventory.quantity - 1);
end;
$$;




revoke all on function public.use_inventory_item(uuid, uuid) from public, anon;
grant execute on function public.use_inventory_item(uuid, uuid) to authenticated;

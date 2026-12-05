-- Keep the visible prize description in sync with values changed through the
-- restricted prize-settings RPC. Existing closed-period awards remain immutable.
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
    v_rank_label text;
    v_label text;
begin
    if v_actor is null or not public.has_admin_permission('manage_reader_prizes') then
        raise exception 'not authorized' using errcode = '42501';
    end if;
    if p_period_type is null or p_period_type not in ('daily', 'monthly')
       or p_rank_from is null or p_rank_from not between 1 and 50
       or p_rank_to is null or p_rank_to not between p_rank_from and 50
       or p_coin_reward is null or p_coin_reward not between 0 and 1000000
       or p_vip_days is null or p_vip_days not between 0 and 365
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

    v_rank_label := case when p_rank_from = p_rank_to
        then 'المركز ' || p_rank_from::text
        else 'المراكز ' || p_rank_from::text || '–' || p_rank_to::text end;
    v_label := case
        when p_vip_days > 0 and p_coin_reward > 0 then
            v_rank_label || ' · VIP لمدة ' || p_vip_days::text || ' يومًا و' || p_coin_reward::text || ' عملة ذهبية'
        when p_vip_days > 0 then
            v_rank_label || ' · VIP لمدة ' || p_vip_days::text || ' يومًا'
        when p_coin_reward > 0 then
            v_rank_label || ' · ' || p_coin_reward::text || ' عملة ذهبية'
        else v_rank_label || ' · دون جائزة ترتيب'
    end;

    update public.reader_competition_prize_rules
       set rank_to = p_rank_to, coin_reward = p_coin_reward, vip_days = p_vip_days,
           label = v_label, updated_at = now(), updated_by = v_actor
     where period_type = p_period_type and rank_from = p_rank_from;

    insert into public.admin_audit_logs(actor_id, action, target_type, target_id, reason, metadata)
    values (
        v_actor, 'update_reader_prize', 'reader_competition_prize',
        p_period_type || ':' || p_rank_from::text, trim(p_reason),
        jsonb_build_object(
            'before', jsonb_build_object('rank_to', v_before.rank_to,
                'coin_reward', v_before.coin_reward, 'vip_days', v_before.vip_days, 'label', v_before.label),
            'after', jsonb_build_object('rank_to', p_rank_to,
                'coin_reward', p_coin_reward, 'vip_days', p_vip_days, 'label', v_label)
        )
    );
    return jsonb_build_object('updated', true);
end;
$$;
revoke all on function public.update_reader_competition_prize(text, integer, integer, integer, integer, text)
    from public, anon;
grant execute on function public.update_reader_competition_prize(text, integer, integer, integer, integer, text)
    to authenticated;

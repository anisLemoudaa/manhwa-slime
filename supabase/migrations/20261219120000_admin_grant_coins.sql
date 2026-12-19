-- مُطبَّق بالفعل على مشروع Supabase (migration: admin_grant_coins)
insert into public.admin_permissions(role, permission) values ('owner', 'grant_coins')
on conflict (role, permission) do nothing;

create or replace function public.admin_grant_coins(p_user_id uuid, p_amount bigint, p_reason text)
returns boolean
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_actor uuid := auth.uid();
    v_balance integer;
begin
    if v_actor is null or not public.has_admin_permission('grant_coins') then
        raise exception 'not authorized';
    end if;
    if p_amount is null or p_amount < 1 then raise exception 'amount must be positive'; end if;
    if length(trim(coalesce(p_reason, ''))) < 3 then raise exception 'reason required'; end if;
    if not exists (select 1 from auth.users where id = p_user_id) then raise exception 'user not found'; end if;

    insert into public.coin_wallets(user_id) values (p_user_id) on conflict (user_id) do nothing;
    select balance into v_balance from public.coin_wallets where user_id = p_user_id for update;
    if v_balance::bigint + p_amount > 2147483647 then
        raise exception 'amount exceeds balance limit';
    end if;

    update public.coin_wallets
       set balance = balance + p_amount::integer, updated_at = now()
     where user_id = p_user_id;
    insert into public.coin_transactions(user_id, delta, kind, idempotency_key, reference_id)
    values (p_user_id, p_amount::integer, 'admin_grant', 'admin_grant:' || gen_random_uuid()::text, v_actor::text);

    insert into public.admin_audit_logs(actor_id, action, target_type, target_id, reason, metadata)
    values (v_actor, 'grant_coins', 'user', p_user_id::text, p_reason,
            jsonb_build_object('amount', p_amount, 'new_balance', v_balance + p_amount));
    return true;
end;
$$;

revoke all on function public.admin_grant_coins(uuid, bigint, text) from public, anon;
grant execute on function public.admin_grant_coins(uuid, bigint, text) to authenticated;

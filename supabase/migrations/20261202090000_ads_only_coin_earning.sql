-- Ads-only coin earning policy for Manhwa Slime.
-- This migration disables every alternative coin-grant route while preserving
-- existing wallets, balances, and already-posted transaction history.
-- Unity's signed rewarded-ad S2S flow (grant_ad_reward) remains enabled.

begin;

-- 1) Disable the temporary new-account welcome promotion and its trigger.
update public.coin_welcome_bonus_promotions
   set is_active = false,
       updated_at = now()
 where promo_key = 'new_users_while_ads_pending';

drop trigger if exists trg_coin_welcome_bonus_after_auth_user_insert on auth.users;
revoke all on function public.grant_new_user_welcome_bonus()
    from public, anon, authenticated, service_role;

-- 2) Retire Play coin purchases, including the service-role-only grant RPC.
create or replace function public.grant_play_coin_purchase(
    p_user_id uuid,
    p_product_id text,
    p_purchase_token text,
    p_coin_amount integer
)
returns integer
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
    raise exception 'coin purchases are disabled; earn coins through rewarded ads';
end;
$$;
revoke all on function public.grant_play_coin_purchase(uuid, text, text, integer)
    from public, anon, authenticated, service_role;

-- 3) Disable daily login coin claims. Keep daily_login_state and its records intact.
create or replace function public.claim_daily_login_reward()
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
    raise exception 'daily coin rewards are disabled; earn coins through rewarded ads';
end;
$$;
revoke all on function public.claim_daily_login_reward()
    from public, anon, authenticated, service_role;

-- 4) Disable reading-task coin claims and the task listing endpoint.
-- Do NOT disable begin_reading_task_session / complete_reading_task_session:
-- those server-timed sessions feed Best Readers ranking and award no coins.
update public.reading_task_definitions
   set active = false,
       updated_at = now()
 where active;

create or replace function public.reading_tasks_for_today()
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
    raise exception 'reading coin tasks are disabled; earn coins through rewarded ads';
end;
$$;

create or replace function public.claim_reading_task(p_task_id text)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
    raise exception 'reading coin tasks are disabled; earn coins through rewarded ads';
end;
$$;
revoke all on function public.reading_tasks_for_today()
    from public, anon, authenticated, service_role;
revoke all on function public.claim_reading_task(text)
    from public, anon, authenticated, service_role;

-- 5) Make future competition coin awards structurally impossible.
-- VIP-day awards and the competition scoring/ranking system remain enabled.
update public.reader_competition_prize_rules
   set coin_reward = 0,
       label = case
           when vip_days > 0 then
               (case when rank_from = rank_to
                   then 'المركز ' || rank_from::text
                   else 'المراكز ' || rank_from::text || '–' || rank_to::text end)
               || ' · VIP لمدة ' || vip_days::text || ' يومًا'
           else
               (case when rank_from = rank_to
                   then 'المركز ' || rank_from::text
                   else 'المراكز ' || rank_from::text || '–' || rank_to::text end)
               || ' · لا توجد مكافأة عملات؛ العملات متاحة عبر الإعلانات فقط'
       end,
       updated_at = now();

do $$
begin
    if not exists (
        select 1
          from pg_constraint
         where conname = 'reader_competition_prize_rules_ads_only_coin_check'
           and conrelid = 'public.reader_competition_prize_rules'::regclass
    ) then
        alter table public.reader_competition_prize_rules
            add constraint reader_competition_prize_rules_ads_only_coin_check
            check (coin_reward = 0);
    end if;
end;
$$;

-- Preserve awards that already have a matching ledger credit. Only clear
-- uncredited/pending coin amounts so they cannot be paid later by a retry.
update public.reader_competition_awards a
   set coins_awarded = 0,
       reward_label = case
           when a.vip_days_awarded > 0 then
               'المركز ' || a.position::text || ' · VIP لمدة ' || a.vip_days_awarded::text || ' يومًا'
           else
               'المركز ' || a.position::text || ' · لا توجد مكافأة عملات من المسابقة'
       end
 where a.coins_awarded > 0
   and not exists (
       select 1
         from public.coin_transactions t
        where t.user_id = a.user_id
          and t.kind = 'competition_reward'
          and t.idempotency_key = 'reader_competition:' || a.period_type || ':'
              || a.period_key::text || ':' || a.user_id::text
   );

commit;

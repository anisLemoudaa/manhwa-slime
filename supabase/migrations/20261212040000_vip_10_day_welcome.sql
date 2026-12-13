-- Grant a 10-day VIP welcome entitlement to existing accounts and every newly created account.
-- Temporary memberships are extended without shortening an existing expiry; lifetime memberships remain untouched.

create or replace function public.grant_new_user_vip_trial()
returns trigger
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
    if new.id is null then
        return new;
    end if;

    insert into public.vip_memberships(user_id, plan, started_at, expires_at, created_at, updated_at)
    values (new.id, 'month', now(), now() + interval '10 days', now(), now())
    on conflict (user_id) do update
       set started_at = case
               when public.vip_memberships.plan = 'lifetime' then public.vip_memberships.started_at
               when public.vip_memberships.expires_at > now() then public.vip_memberships.started_at
               else now()
           end,
           expires_at = case
               when public.vip_memberships.plan = 'lifetime' then null
               else greatest(coalesce(public.vip_memberships.expires_at, now()), now()) + interval '10 days'
           end,
           updated_at = now();

    insert into public.notifications(recipient_id, title, body, notification_type)
    values (
        new.id,
        'تم تفعيل هدية VIP لمدة 10 أيام',
        'استمتع بمزايا VIP لمدة 10 أيام. يمكنك أيضًا مشاهدة إعلانات المكافآت الاختيارية للحصول على العملات. أي اشتراك VIP قائم سيبقى محفوظًا.',
        'system'
    );

    return new;
end;
$$;

revoke all on function public.grant_new_user_vip_trial() from public, anon, authenticated;

drop trigger if exists trg_grant_new_user_vip_trial on auth.users;
create trigger trg_grant_new_user_vip_trial
after insert on auth.users
for each row execute function public.grant_new_user_vip_trial();

-- Grant the current accounts ten days, appending to active temporary memberships.
-- Lifetime memberships are intentionally unchanged.
insert into public.vip_memberships(user_id, plan, started_at, expires_at, created_at, updated_at)
select id, 'month', now(), now() + interval '10 days', now(), now()
  from auth.users
on conflict (user_id) do update
   set started_at = case
           when public.vip_memberships.plan = 'lifetime' then public.vip_memberships.started_at
           when public.vip_memberships.expires_at > now() then public.vip_memberships.started_at
           else now()
       end,
       expires_at = case
           when public.vip_memberships.plan = 'lifetime' then null
           else greatest(coalesce(public.vip_memberships.expires_at, now()), now()) + interval '10 days'
       end,
       updated_at = now();

-- Send each current account a personal in-app notice; future signups receive one from the trigger above.
insert into public.notifications(recipient_id, title, body, notification_type)
select id,
       'تم تفعيل هدية VIP لمدة 10 أيام',
       'استمتع بمزايا VIP لمدة 10 أيام. يمكنك أيضًا مشاهدة إعلانات المكافآت الاختيارية للحصول على العملات. أي اشتراك VIP قائم سيبقى محفوظًا.',
       'system'
  from auth.users;

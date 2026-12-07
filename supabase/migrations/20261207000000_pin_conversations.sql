-- Pin up to 5 conversations (people or communities) to the top of the inbox, per user.
alter table public.conversation_members add column if not exists pinned_at timestamptz;

-- list_my_conversations now also returns pinned_at and sorts pinned conversations first
-- (full definition applied to the live project as migration "messaging_10_pin_conversations").

create or replace function public.set_conversation_pinned(p_conversation_id uuid, p_pinned boolean)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_count integer;
begin
    if not exists (select 1 from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active') then
        raise exception 'not a member';
    end if;
    if coalesce(p_pinned, false) then
        select count(*) into v_count from public.conversation_members
        where user_id = v_uid and status = 'active' and hidden_at is null and pinned_at is not null and conversation_id <> p_conversation_id;
        if v_count >= 5 then raise exception 'pin limit reached'; end if;
        update public.conversation_members set pinned_at = now() where conversation_id = p_conversation_id and user_id = v_uid;
    else
        update public.conversation_members set pinned_at = null where conversation_id = p_conversation_id and user_id = v_uid;
    end if;
end $$;

revoke all on function public.set_conversation_pinned(uuid, boolean) from public, anon, authenticated;
grant execute on function public.set_conversation_pinned(uuid, boolean) to authenticated;

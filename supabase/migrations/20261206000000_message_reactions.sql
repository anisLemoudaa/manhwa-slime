-- Emoji reactions on chat messages (one reaction per user per message; tapping the same emoji removes it).
create table if not exists public.message_reactions (
    message_id uuid not null references public.messages(id) on delete cascade,
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    user_id uuid not null references auth.users(id) on delete cascade,
    emoji text not null check (emoji in ('😂', '❤️', '😎', '😭', '🔥', '😒', '😡')),
    created_at timestamptz not null default now(),
    primary key (message_id, user_id)
);
create index if not exists message_reactions_message_idx on public.message_reactions (message_id);
alter table public.message_reactions enable row level security;
revoke all on public.message_reactions from public, anon, authenticated;

create or replace function public.msg_reactions_json(p_id uuid)
returns jsonb language sql stable security definer set search_path = public, pg_temp as $$
    select coalesce((
        select jsonb_object_agg(x.emoji, x.uids)
        from (
            select r.emoji, jsonb_agg(r.user_id order by r.created_at) as uids
            from public.message_reactions r where r.message_id = p_id group by r.emoji
        ) x
    ), '{}'::jsonb);
$$;

-- msg_message_json now also returns 'reactions' (see 20261205120000 for the base definition); the full
-- replacement was applied to the live project as migration "messaging_09_reactions".
create or replace function public.react_message(p_message_id uuid, p_emoji text)
returns jsonb language plpgsql security definer set search_path = public, pg_temp as $$
declare
    v_uid uuid := public.msg_uid();
    m public.messages%rowtype;
    v_conv public.conversations%rowtype;
    v_other uuid;
    v_current text;
    v_reactions jsonb;
begin
    if p_emoji is not null and p_emoji not in ('😂', '❤️', '😎', '😭', '🔥', '😒', '😡') then
        raise exception 'invalid reaction';
    end if;
    select * into m from public.messages where id = p_message_id;
    if not found or m.deleted_at is not null or m.kind <> 'user' then raise exception 'message not found'; end if;
    if not exists (select 1 from public.conversation_members where conversation_id = m.conversation_id and user_id = v_uid and status = 'active') then
        raise exception 'not a member';
    end if;
    select * into v_conv from public.conversations where id = m.conversation_id;
    if v_conv.kind = 'direct' then
        select user_id into v_other from public.conversation_members where conversation_id = m.conversation_id and user_id <> v_uid limit 1;
        if v_other is not null and public.msg_is_blocked(v_uid, v_other) then raise exception 'cannot message this user'; end if;
    end if;
    select emoji into v_current from public.message_reactions where message_id = p_message_id and user_id = v_uid;
    if p_emoji is null or v_current = p_emoji then
        delete from public.message_reactions where message_id = p_message_id and user_id = v_uid;
    else
        insert into public.message_reactions (message_id, conversation_id, user_id, emoji)
        values (p_message_id, m.conversation_id, v_uid, p_emoji)
        on conflict (message_id, user_id) do update set emoji = excluded.emoji, created_at = now();
    end if;
    v_reactions := public.msg_reactions_json(p_message_id);
    perform public.msg_broadcast(public.msg_active_ids(m.conversation_id), 'reaction_updated',
        jsonb_build_object('conversation_id', m.conversation_id, 'message_id', p_message_id, 'reactions', v_reactions));
    return v_reactions;
end $$;

revoke all on function public.msg_reactions_json(uuid) from public, anon, authenticated;
revoke all on function public.react_message(uuid, text) from public, anon, authenticated;
grant execute on function public.react_message(uuid, text) to authenticated;

-- Messaging system: friends (mutual follows), private chats with message requests, groups/communities.
-- Additive only. Clients never touch the tables directly: every read/write goes through
-- SECURITY DEFINER RPCs and live updates are pushed by private Realtime Broadcast channels.

-- ───────────────────────── tables ─────────────────────────
create table if not exists public.messaging_settings (
    user_id uuid primary key references auth.users(id) on delete cascade,
    who_can_message text not null default 'everyone' check (who_can_message in ('everyone', 'friends')),
    show_online boolean not null default true,
    updated_at timestamptz not null default now()
);

create table if not exists public.user_presence (
    user_id uuid primary key references auth.users(id) on delete cascade,
    last_seen_at timestamptz not null default now()
);

create table if not exists public.conversations (
    id uuid primary key default gen_random_uuid(),
    kind text not null check (kind in ('direct', 'group')),
    title text check (title is null or char_length(title) between 1 and 60),
    description text check (description is null or char_length(description) <= 500),
    avatar_data text check (avatar_data is null or char_length(avatar_data) <= 150000),
    category text check (category is null or char_length(category) <= 30),
    visibility text not null default 'private' check (visibility in ('private', 'public')),
    owner_id uuid references auth.users(id) on delete set null,
    direct_key text unique,
    only_admins_send boolean not null default false,
    members_can_invite boolean not null default true,
    members_can_send_images boolean not null default true,
    member_limit integer not null default 200 check (member_limit between 2 and 500),
    pinned_message_id uuid,
    last_message_id uuid,
    last_message_at timestamptz not null default now(),
    last_message_preview text,
    last_sender_id uuid,
    created_by uuid references auth.users(id) on delete set null,
    created_at timestamptz not null default now(),
    constraint conversations_shape check (
        (kind = 'direct' and direct_key is not null and title is null)
        or (kind = 'group' and direct_key is null and title is not null)
    )
);

create table if not exists public.conversation_members (
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    user_id uuid not null references auth.users(id) on delete cascade,
    role text not null default 'member' check (role in ('owner', 'admin', 'moderator', 'member')),
    status text not null default 'active' check (status in ('active', 'left', 'removed', 'banned')),
    can_send boolean not null default true,
    muted boolean not null default false,
    hidden_at timestamptz,
    unread_count integer not null default 0 check (unread_count >= 0),
    last_delivered_at timestamptz not null default now(),
    last_read_at timestamptz not null default now(),
    joined_at timestamptz not null default now(),
    primary key (conversation_id, user_id)
);
create index if not exists conversation_members_user_idx on public.conversation_members (user_id, status);

create table if not exists public.messages (
    id uuid primary key default gen_random_uuid(),
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    sender_id uuid references auth.users(id) on delete set null,
    kind text not null default 'user' check (kind in ('user', 'system')),
    body text check (body is null or char_length(body) <= 4000),
    reply_to_id uuid references public.messages(id) on delete set null,
    client_id text check (client_id is null or char_length(client_id) <= 64),
    created_at timestamptz not null default now(),
    edited_at timestamptz,
    deleted_at timestamptz,
    deleted_by uuid
);
create index if not exists messages_conversation_created_idx on public.messages (conversation_id, created_at desc, id desc);
create unique index if not exists messages_sender_client_idx on public.messages (sender_id, client_id) where client_id is not null;

alter table public.conversations
    add constraint conversations_pinned_fk foreign key (pinned_message_id) references public.messages(id) on delete set null;

create table if not exists public.message_attachments (
    id uuid primary key default gen_random_uuid(),
    message_id uuid not null references public.messages(id) on delete cascade,
    conversation_id uuid not null references public.conversations(id) on delete cascade,
    storage_path text not null unique,
    width integer,
    height integer,
    size_bytes integer,
    mime text,
    created_at timestamptz not null default now()
);
create index if not exists message_attachments_message_idx on public.message_attachments (message_id);

create table if not exists public.message_requests (
    conversation_id uuid primary key references public.conversations(id) on delete cascade,
    requester_id uuid not null references auth.users(id) on delete cascade,
    recipient_id uuid not null references auth.users(id) on delete cascade,
    status text not null default 'pending' check (status in ('pending', 'accepted', 'declined')),
    sent_count integer not null default 0,
    created_at timestamptz not null default now(),
    responded_at timestamptz
);
create index if not exists message_requests_recipient_idx on public.message_requests (recipient_id, status);

create table if not exists public.blocked_users (
    blocker_id uuid not null references auth.users(id) on delete cascade,
    blocked_id uuid not null references auth.users(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (blocker_id, blocked_id),
    constraint blocked_users_no_self check (blocker_id <> blocked_id)
);
create index if not exists blocked_users_blocked_idx on public.blocked_users (blocked_id);

create table if not exists public.message_reports (
    id uuid primary key default gen_random_uuid(),
    reporter_id uuid not null references auth.users(id) on delete cascade,
    conversation_id uuid references public.conversations(id) on delete set null,
    message_id uuid references public.messages(id) on delete set null,
    reported_user_id uuid references auth.users(id) on delete set null,
    reason text not null check (reason in ('spam', 'harassment', 'inappropriate', 'other')),
    details text check (details is null or char_length(details) <= 500),
    message_snapshot text,
    status text not null default 'open' check (status in ('open', 'reviewed', 'dismissed')),
    created_at timestamptz not null default now(),
    reviewed_by uuid,
    reviewed_at timestamptz
);
create unique index if not exists message_reports_unique_message_idx on public.message_reports (reporter_id, message_id) where message_id is not null;
create index if not exists message_reports_status_idx on public.message_reports (status, created_at desc);

create table if not exists public.push_tokens (
    user_id uuid not null references auth.users(id) on delete cascade,
    token text not null,
    platform text not null default 'android',
    updated_at timestamptz not null default now(),
    primary key (user_id, token)
);

-- Tables are private: no direct client access, RPCs only.
do $$
declare t text;
begin
    foreach t in array array[
        'messaging_settings', 'user_presence', 'conversations', 'conversation_members', 'messages',
        'message_attachments', 'message_requests', 'blocked_users', 'message_reports', 'push_tokens'
    ] loop
        execute format('alter table public.%I enable row level security', t);
        execute format('revoke all on public.%I from public, anon, authenticated', t);
    end loop;
end $$;

-- ───────────────────────── internal helpers ─────────────────────────
create or replace function public.msg_uid()
returns uuid language plpgsql stable security definer set search_path = public, pg_temp as $$
declare v uuid := auth.uid();
begin
    if v is null then raise exception 'authentication required'; end if;
    if coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false) then raise exception 'Google sign-in required'; end if;
    return v;
end $$;

create or replace function public.msg_name(p_user uuid)
returns text language sql stable security definer set search_path = public, pg_temp as $$
    select coalesce(
        nullif((select p.display_name from public.user_profiles p where p.user_id = p_user), ''),
        (select c.author_name from public.comments c where c.user_id = p_user and c.hidden = false order by c.created_at desc limit 1),
        'قارئ السلايم'
    );
$$;

create or replace function public.msg_are_friends(p_a uuid, p_b uuid)
returns boolean language sql stable security definer set search_path = public, pg_temp as $$
    select exists (select 1 from public.user_follows where follower_id = p_a and followed_id = p_b)
       and exists (select 1 from public.user_follows where follower_id = p_b and followed_id = p_a);
$$;

create or replace function public.msg_is_blocked(p_a uuid, p_b uuid)
returns boolean language sql stable security definer set search_path = public, pg_temp as $$
    select exists (
        select 1 from public.blocked_users
        where (blocker_id = p_a and blocked_id = p_b) or (blocker_id = p_b and blocked_id = p_a)
    );
$$;

create or replace function public.msg_rank(p_role text)
returns integer language sql immutable as $$
    select case p_role when 'owner' then 4 when 'admin' then 3 when 'moderator' then 2 else 1 end;
$$;

create or replace function public.msg_active_ids(p_conversation uuid)
returns uuid[] language sql stable security definer set search_path = public, pg_temp as $$
    select coalesce(array_agg(user_id), '{}'::uuid[])
    from public.conversation_members where conversation_id = p_conversation and status = 'active';
$$;

create or replace function public.msg_broadcast(p_users uuid[], p_event text, p_payload jsonb)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare u uuid;
begin
    foreach u in array coalesce(p_users, '{}'::uuid[]) loop
        perform realtime.send(p_payload, p_event, 'inbox:' || u::text, true);
    end loop;
end $$;

create or replace function public.msg_message_json(p_id uuid)
returns jsonb language sql stable security definer set search_path = public, pg_temp as $$
    select jsonb_build_object(
        'id', m.id,
        'conversation_id', m.conversation_id,
        'sender_id', m.sender_id,
        'kind', m.kind,
        'body', case when m.deleted_at is null then m.body else null end,
        'created_at', m.created_at,
        'edited_at', m.edited_at,
        'deleted', m.deleted_at is not null,
        'client_id', m.client_id,
        'reply_to', case when r.id is null then null else jsonb_build_object(
            'id', r.id,
            'sender_id', r.sender_id,
            'body', case when r.deleted_at is null then left(r.body, 120) else null end,
            'deleted', r.deleted_at is not null,
            'has_image', exists (select 1 from public.message_attachments a where a.message_id = r.id)
        ) end,
        'attachments', coalesce((
            select jsonb_agg(jsonb_build_object('path', a.storage_path, 'width', a.width, 'height', a.height) order by a.created_at)
            from public.message_attachments a where a.message_id = m.id
        ), '[]'::jsonb)
    )
    from public.messages m
    left join public.messages r on r.id = m.reply_to_id
    where m.id = p_id;
$$;

create or replace function public.msg_refresh_last(p_conversation uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare m public.messages%rowtype;
begin
    select * into m from public.messages where conversation_id = p_conversation order by created_at desc, id desc limit 1;
    if not found then
        update public.conversations set last_message_id = null, last_message_preview = null, last_sender_id = null where id = p_conversation;
    else
        update public.conversations set
            last_message_id = m.id,
            last_message_at = m.created_at,
            last_sender_id = m.sender_id,
            last_message_preview = case
                when m.deleted_at is not null then 'تم حذف هذه الرسالة'
                when m.body is not null then left(m.body, 80)
                else '📷 صورة' end
        where id = p_conversation;
    end if;
end $$;

create or replace function public.msg_system(p_conversation uuid, p_actor uuid, p_text text)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_id uuid;
begin
    insert into public.messages (conversation_id, sender_id, kind, body)
    values (p_conversation, p_actor, 'system', left(p_text, 300)) returning id into v_id;
    perform public.msg_refresh_last(p_conversation);
    perform public.msg_broadcast(
        public.msg_active_ids(p_conversation), 'message_new',
        jsonb_build_object('conversation_id', p_conversation, 'kind', 'group', 'message', public.msg_message_json(v_id))
    );
end $$;

-- Realtime Authorization: each user may listen only to their own inbox and to chats they belong to.
create or replace function public.msg_topic_allowed(p_topic text, p_write boolean)
returns boolean language plpgsql stable security definer set search_path = public, pg_temp as $$
declare v_uid uuid := auth.uid(); v_id uuid;
begin
    if v_uid is null then return false; end if;
    if p_topic = 'inbox:' || v_uid::text then return not p_write; end if;
    if p_topic like 'chat:%' then
        begin
            v_id := substring(p_topic from 6)::uuid;
        exception when others then
            return false;
        end;
        return exists (
            select 1 from public.conversation_members
            where conversation_id = v_id and user_id = v_uid and status = 'active'
        );
    end if;
    return false;
end $$;

drop policy if exists msg_realtime_read on realtime.messages;
create policy msg_realtime_read on realtime.messages for select to authenticated
    using (realtime.messages.extension in ('broadcast', 'presence') and public.msg_topic_allowed(realtime.topic(), false));
drop policy if exists msg_realtime_write on realtime.messages;
create policy msg_realtime_write on realtime.messages for insert to authenticated
    with check (realtime.messages.extension in ('broadcast', 'presence') and public.msg_topic_allowed(realtime.topic(), true));

-- Private image bucket: readable only by active members of the owning conversation.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('chat-images', 'chat-images', false, 5242880, array['image/jpeg', 'image/png', 'image/webp'])
on conflict (id) do nothing;

create or replace function public.msg_can_upload_image(p_name text)
returns boolean language plpgsql stable security definer set search_path = public, pg_temp as $$
declare v_conv uuid; v_uid uuid := auth.uid();
begin
    if v_uid is null or p_name !~ '^[0-9a-f-]{36}/[0-9a-f-]{36}\.(jpg|png|webp)$' then return false; end if;
    v_conv := split_part(p_name, '/', 1)::uuid;
    return exists (
        select 1 from public.conversation_members m
        where m.conversation_id = v_conv and m.user_id = v_uid and m.status = 'active' and m.can_send
    );
exception when others then
    return false;
end $$;

create or replace function public.msg_can_read_image(p_name text)
returns boolean language sql stable security definer set search_path = public, pg_temp as $$
    select exists (
        select 1 from public.message_attachments a
        join public.conversation_members m on m.conversation_id = a.conversation_id
        where a.storage_path = p_name and m.user_id = auth.uid() and m.status = 'active'
    );
$$;

drop policy if exists chat_images_select on storage.objects;
create policy chat_images_select on storage.objects for select to authenticated
    using (bucket_id = 'chat-images' and public.msg_can_read_image(name));
drop policy if exists chat_images_insert on storage.objects;
create policy chat_images_insert on storage.objects for insert to authenticated
    with check (bucket_id = 'chat-images' and public.msg_can_upload_image(name));

-- ───────────────────────── follow → friends ─────────────────────────
create or replace function public.follow_user(p_followed_id uuid)
returns boolean language plpgsql security definer set search_path = public, pg_temp as $$
declare
    v_user uuid := auth.uid();
    v_rows integer;
    v_name text;
    v_mutual boolean;
begin
    if v_user is null then raise exception 'authentication required'; end if;
    if coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false) then
        raise exception 'Google sign-in required';
    end if;
    if p_followed_id is null or p_followed_id = v_user then
        raise exception 'cannot follow this user';
    end if;
    if not exists (select 1 from auth.users where id = p_followed_id) then
        raise exception 'user not found';
    end if;
    if public.msg_is_blocked(v_user, p_followed_id) then
        raise exception 'cannot follow this user';
    end if;
    insert into public.user_follows (follower_id, followed_id)
    values (v_user, p_followed_id)
    on conflict (follower_id, followed_id) do nothing;
    get diagnostics v_rows = row_count;
    if v_rows > 0 and not exists (
        select 1 from public.community_notifications n
        where n.recipient_id = p_followed_id and n.actor_id = v_user
          and n.notification_type = 'follow' and n.created_at > now() - interval '24 hours'
    ) then
        v_name := public.msg_name(v_user);
        v_mutual := exists (select 1 from public.user_follows where follower_id = p_followed_id and followed_id = v_user);
        insert into public.community_notifications (recipient_id, actor_id, notification_type, payload)
        values (
            p_followed_id, v_user, 'follow',
            jsonb_build_object(
                'title', case when v_mutual then 'أصبحتما صديقين' else 'متابعة جديدة' end,
                'body', case when v_mutual then v_name || ' ردّ متابعتك، أنتما الآن أصدقاء' else v_name || ' بدأ بمتابعتك' end
            )
        );
        perform public.msg_broadcast(array[p_followed_id], 'notification', jsonb_build_object('type', 'follow', 'actor_id', v_user, 'friends', v_mutual));
    end if;
    return true;
end $$;

create or replace function public.get_friendship(p_user_id uuid)
returns jsonb language plpgsql stable security definer set search_path = public, pg_temp as $$
declare
    v_uid uuid := auth.uid();
    v_i_follow boolean; v_follows_me boolean; v_blocked_me boolean; v_blocked_by_me boolean;
    v_who text;
begin
    if v_uid is null or p_user_id is null or p_user_id = v_uid then
        return jsonb_build_object('i_follow', false, 'follows_me', false, 'is_friend', false, 'blocked_by_me', false, 'can_message', false, 'who_can_message', 'everyone');
    end if;
    v_i_follow := exists (select 1 from public.user_follows where follower_id = v_uid and followed_id = p_user_id);
    v_follows_me := exists (select 1 from public.user_follows where follower_id = p_user_id and followed_id = v_uid);
    v_blocked_by_me := exists (select 1 from public.blocked_users where blocker_id = v_uid and blocked_id = p_user_id);
    v_blocked_me := exists (select 1 from public.blocked_users where blocker_id = p_user_id and blocked_id = v_uid);
    select coalesce((select s.who_can_message from public.messaging_settings s where s.user_id = p_user_id), 'everyone') into v_who;
    return jsonb_build_object(
        'i_follow', v_i_follow,
        'follows_me', v_follows_me,
        'is_friend', v_i_follow and v_follows_me,
        'blocked_by_me', v_blocked_by_me,
        'who_can_message', v_who,
        'can_message', (not v_blocked_by_me) and (not v_blocked_me) and ((v_i_follow and v_follows_me) or v_who = 'everyone')
    );
end $$;

create or replace function public.list_friends(p_search text default null, p_limit integer default 100, p_offset integer default 0)
returns table (user_id uuid, display_name text, level integer, rank text, last_seen_at timestamptz)
language plpgsql stable security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare v_uid uuid := public.msg_uid();
begin
    return query
    select f.followed_id, public.msg_name(f.followed_id), coalesce(p.level, 1), coalesce(p.rank, 'F'),
           case when coalesce(s.show_online, true) then up.last_seen_at else null end
    from public.user_follows f
    join public.user_follows b on b.follower_id = f.followed_id and b.followed_id = f.follower_id
    left join public.user_profiles p on p.user_id = f.followed_id
    left join public.messaging_settings s on s.user_id = f.followed_id
    left join public.user_presence up on up.user_id = f.followed_id
    where f.follower_id = v_uid
      and not exists (select 1 from public.blocked_users bl where (bl.blocker_id = v_uid and bl.blocked_id = f.followed_id) or (bl.blocker_id = f.followed_id and bl.blocked_id = v_uid))
      and (p_search is null or p_search = '' or public.msg_name(f.followed_id) ilike '%' || p_search || '%')
    order by f.created_at desc
    limit least(greatest(coalesce(p_limit, 100), 1), 200) offset greatest(coalesce(p_offset, 0), 0);
end $$;

create or replace function public.get_user_briefs(p_ids uuid[])
returns table (user_id uuid, display_name text, avatar_data text, level integer, rank text, equipped_frame_id text, last_seen_at timestamptz)
language plpgsql stable security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
begin
    perform public.msg_uid();
    return query
    select u.id, public.msg_name(u.id), p.avatar_data, coalesce(p.level, 1), coalesce(p.rank, 'F'), p.equipped_frame_id,
           case when coalesce(s.show_online, true) then up.last_seen_at else null end
    from unnest(p_ids[1:60]) as x(id)
    join auth.users u on u.id = x.id
    left join public.user_profiles p on p.user_id = u.id
    left join public.messaging_settings s on s.user_id = u.id
    left join public.user_presence up on up.user_id = u.id;
end $$;

-- ───────────────────────── settings & presence ─────────────────────────
create or replace function public.get_messaging_settings()
returns jsonb language plpgsql stable security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    return coalesce(
        (select jsonb_build_object('who_can_message', who_can_message, 'show_online', show_online) from public.messaging_settings where user_id = v_uid),
        jsonb_build_object('who_can_message', 'everyone', 'show_online', true)
    );
end $$;

create or replace function public.update_messaging_settings(p_who_can_message text default null, p_show_online boolean default null)
returns jsonb language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    if p_who_can_message is not null and p_who_can_message not in ('everyone', 'friends') then raise exception 'invalid value'; end if;
    insert into public.messaging_settings (user_id, who_can_message, show_online)
    values (v_uid, coalesce(p_who_can_message, 'everyone'), coalesce(p_show_online, true))
    on conflict (user_id) do update set
        who_can_message = coalesce(p_who_can_message, public.messaging_settings.who_can_message),
        show_online = coalesce(p_show_online, public.messaging_settings.show_online),
        updated_at = now();
    return public.get_messaging_settings();
end $$;

create or replace function public.touch_presence()
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    insert into public.user_presence (user_id, last_seen_at) values (v_uid, now())
    on conflict (user_id) do update set last_seen_at = now();
end $$;

create or replace function public.register_push_token(p_token text, p_platform text default 'android')
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    if p_token is null or char_length(p_token) not between 20 and 400 then raise exception 'invalid token'; end if;
    insert into public.push_tokens (user_id, token, platform) values (v_uid, p_token, coalesce(p_platform, 'android'))
    on conflict (user_id, token) do update set updated_at = now();
end $$;

-- ───────────────────────── conversations: list / open ─────────────────────────
create or replace function public.list_my_conversations(
    p_box text default 'chats', p_search text default null, p_limit integer default 60, p_offset integer default 0
)
returns table (
    conversation_id uuid, kind text, title text, other_user_id uuid, last_message_id uuid,
    last_message_preview text, last_message_at timestamptz, last_sender_id uuid, unread_count integer,
    muted boolean, my_role text, member_count integer, visibility text, request_status text,
    requester_id uuid, other_last_seen timestamptz
)
language plpgsql stable security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare v_uid uuid := public.msg_uid();
begin
    return query
    select c.id, c.kind,
        case when c.kind = 'group' then c.title else public.msg_name(o.user_id) end,
        o.user_id, c.last_message_id,
        case when lm.deleted_at is not null then 'تم حذف هذه الرسالة' else c.last_message_preview end,
        c.last_message_at, c.last_sender_id, m.unread_count, m.muted, m.role,
        (select count(*)::integer from public.conversation_members x where x.conversation_id = c.id and x.status = 'active'),
        c.visibility, r.status, r.requester_id,
        case when c.kind = 'direct' and coalesce(s.show_online, true) then up.last_seen_at else null end
    from public.conversation_members m
    join public.conversations c on c.id = m.conversation_id
    left join public.messages lm on lm.id = c.last_message_id
    left join lateral (
        select x.user_id from public.conversation_members x where x.conversation_id = c.id and x.user_id <> v_uid limit 1
    ) o on c.kind = 'direct'
    left join public.message_requests r on r.conversation_id = c.id
    left join public.messaging_settings s on s.user_id = o.user_id
    left join public.user_presence up on up.user_id = o.user_id
    where m.user_id = v_uid and m.status = 'active' and m.hidden_at is null and c.last_message_id is not null
      and (
          case when p_box = 'requests'
              then (r.status is not distinct from 'pending' and r.recipient_id is not distinct from v_uid)
              else not (r.status is not distinct from 'pending' and r.recipient_id is not distinct from v_uid)
                   and not (r.status is not distinct from 'declined' and r.recipient_id is not distinct from v_uid)
          end
      )
      and (
          p_search is null or p_search = ''
          or (case when c.kind = 'group' then c.title else public.msg_name(o.user_id) end) ilike '%' || p_search || '%'
          or coalesce(c.last_message_preview, '') ilike '%' || p_search || '%'
      )
    order by c.last_message_at desc
    limit least(greatest(coalesce(p_limit, 60), 1), 100) offset greatest(coalesce(p_offset, 0), 0);
end $$;

create or replace function public.get_unread_summary()
returns jsonb language plpgsql stable security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_unread bigint; v_requests bigint;
begin
    select coalesce(sum(m.unread_count) filter (
               where not m.muted and not (r.status is not distinct from 'declined' and r.recipient_id is not distinct from v_uid)
                 and not (r.status is not distinct from 'pending' and r.recipient_id is not distinct from v_uid)
           ), 0),
           count(*) filter (where r.status is not distinct from 'pending' and r.recipient_id is not distinct from v_uid)
    into v_unread, v_requests
    from public.conversation_members m
    join public.conversations c on c.id = m.conversation_id and c.last_message_id is not null
    left join public.message_requests r on r.conversation_id = c.id
    where m.user_id = v_uid and m.status = 'active' and m.hidden_at is null;
    return jsonb_build_object('unread', v_unread, 'requests', v_requests);
end $$;

create or replace function public.get_group_avatars(p_ids uuid[])
returns table (conversation_id uuid, avatar_data text)
language plpgsql stable security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare v_uid uuid := public.msg_uid();
begin
    return query
    select c.id, c.avatar_data from public.conversations c
    where c.id = any (p_ids[1:40]) and c.kind = 'group' and c.avatar_data is not null
      and (c.visibility = 'public' or exists (
          select 1 from public.conversation_members m where m.conversation_id = c.id and m.user_id = v_uid and m.status = 'active'
      ));
end $$;

create or replace function public.get_conversation(p_conversation_id uuid)
returns jsonb language plpgsql stable security definer set search_path = public, pg_temp as $$
declare
    v_uid uuid := public.msg_uid();
    c public.conversations%rowtype;
    m public.conversation_members%rowtype;
    r public.message_requests%rowtype;
    v_other uuid;
begin
    select * into m from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found then raise exception 'not a member'; end if;
    select * into c from public.conversations where id = p_conversation_id;
    select * into r from public.message_requests where conversation_id = p_conversation_id;
    if c.kind = 'direct' then
        select user_id into v_other from public.conversation_members where conversation_id = p_conversation_id and user_id <> v_uid limit 1;
    end if;
    return jsonb_build_object(
        'id', c.id, 'kind', c.kind, 'title', c.title, 'description', c.description, 'category', c.category,
        'visibility', c.visibility, 'owner_id', c.owner_id,
        'only_admins_send', c.only_admins_send, 'members_can_invite', c.members_can_invite,
        'members_can_send_images', c.members_can_send_images, 'member_limit', c.member_limit,
        'my_role', m.role, 'can_send', m.can_send, 'muted', m.muted,
        'member_count', (select count(*) from public.conversation_members x where x.conversation_id = c.id and x.status = 'active'),
        'other_user_id', v_other,
        'request_status', r.status, 'requester_id', r.requester_id, 'request_sent_count', r.sent_count,
        'pinned_message', case when c.pinned_message_id is null then null else public.msg_message_json(c.pinned_message_id) end
    );
end $$;

create or replace function public.get_conversation_members(p_conversation_id uuid)
returns table (user_id uuid, role text, can_send boolean, last_delivered_at timestamptz, last_read_at timestamptz, joined_at timestamptz)
language plpgsql stable security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare v_uid uuid := public.msg_uid();
begin
    if not exists (select 1 from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active') then
        raise exception 'not a member';
    end if;
    return query
    select m.user_id, m.role, m.can_send, m.last_delivered_at, m.last_read_at, m.joined_at
    from public.conversation_members m
    where m.conversation_id = p_conversation_id and m.status = 'active'
    order by public.msg_rank(m.role) desc, m.joined_at limit 500;
end $$;

create or replace function public.list_messages(p_conversation_id uuid, p_before timestamptz default null, p_limit integer default 40)
returns jsonb language plpgsql stable security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    if not exists (select 1 from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active') then
        raise exception 'not a member';
    end if;
    return coalesce((
        select jsonb_agg(public.msg_message_json(x.id) order by x.created_at desc, x.id desc)
        from (
            select id, created_at from public.messages
            where conversation_id = p_conversation_id and (p_before is null or created_at < p_before)
            order by created_at desc, id desc
            limit least(greatest(coalesce(p_limit, 40), 1), 100)
        ) x
    ), '[]'::jsonb);
end $$;

-- ───────────────────────── direct chats & requests ─────────────────────────
create or replace function public.start_direct_conversation(p_user_id uuid)
returns jsonb language plpgsql security definer set search_path = public, pg_temp as $$
declare
    v_uid uuid := public.msg_uid();
    v_key text; v_conv uuid; v_friends boolean; v_who text; v_req public.message_requests%rowtype;
begin
    if p_user_id is null or p_user_id = v_uid then raise exception 'invalid user'; end if;
    if not exists (select 1 from auth.users where id = p_user_id) then raise exception 'user not found'; end if;
    if public.msg_is_blocked(v_uid, p_user_id) then raise exception 'cannot message this user'; end if;
    v_friends := public.msg_are_friends(v_uid, p_user_id);
    v_key := least(v_uid::text, p_user_id::text) || ':' || greatest(v_uid::text, p_user_id::text);
    select id into v_conv from public.conversations where direct_key = v_key;
    if v_conv is null then
        select coalesce((select who_can_message from public.messaging_settings where user_id = p_user_id), 'everyone') into v_who;
        if not v_friends and v_who = 'friends' then raise exception 'this user only accepts messages from friends'; end if;
        insert into public.conversations (kind, direct_key, created_by) values ('direct', v_key, v_uid) returning id into v_conv;
        insert into public.conversation_members (conversation_id, user_id) values (v_conv, v_uid), (v_conv, p_user_id);
        insert into public.message_requests (conversation_id, requester_id, recipient_id, status, responded_at)
        values (v_conv, v_uid, p_user_id, case when v_friends then 'accepted' else 'pending' end, case when v_friends then now() else null end);
    else
        update public.conversation_members set hidden_at = null, status = 'active' where conversation_id = v_conv and user_id = v_uid;
        select * into v_req from public.message_requests where conversation_id = v_conv;
        if found and v_req.status = 'declined' and v_req.requester_id = v_uid then
            if v_req.responded_at > now() - interval '7 days' then raise exception 'your previous request was declined'; end if;
            update public.message_requests set status = 'pending', sent_count = 0, responded_at = null where conversation_id = v_conv;
        elsif found and v_req.status <> 'accepted' and v_friends then
            update public.message_requests set status = 'accepted', responded_at = now() where conversation_id = v_conv;
        end if;
    end if;
    return jsonb_build_object('conversation_id', v_conv, 'is_friend', v_friends);
end $$;

create or replace function public.respond_message_request(p_conversation_id uuid, p_accept boolean)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); r public.message_requests%rowtype;
begin
    select * into r from public.message_requests where conversation_id = p_conversation_id and recipient_id = v_uid for update;
    if not found or r.status <> 'pending' then raise exception 'request not found'; end if;
    update public.message_requests set status = case when p_accept then 'accepted' else 'declined' end, responded_at = now()
    where conversation_id = p_conversation_id;
    if not p_accept then
        update public.conversation_members set hidden_at = now(), unread_count = 0 where conversation_id = p_conversation_id and user_id = v_uid;
    end if;
    perform public.msg_broadcast(array[r.requester_id], 'request_updated',
        jsonb_build_object('conversation_id', p_conversation_id, 'status', case when p_accept then 'accepted' else 'declined' end));
end $$;

-- ───────────────────────── sending, editing, deleting ─────────────────────────
create or replace function public.send_message(
    p_conversation_id uuid, p_body text default null, p_reply_to uuid default null,
    p_client_id text default null, p_attachments jsonb default '[]'::jsonb
)
returns jsonb language plpgsql security definer set search_path = public, pg_temp as $$
declare
    v_uid uuid := public.msg_uid();
    v_conv public.conversations%rowtype;
    v_mem public.conversation_members%rowtype;
    v_req public.message_requests%rowtype;
    v_body text := nullif(btrim(coalesce(p_body, '')), '');
    v_att_count integer := coalesce(jsonb_array_length(p_attachments), 0);
    v_existing uuid; v_other uuid; v_friends boolean; v_id uuid; v_att jsonb; v_recent integer; v_json jsonb;
begin
    select * into v_conv from public.conversations where id = p_conversation_id;
    if not found then raise exception 'conversation not found'; end if;
    select * into v_mem from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found then raise exception 'not a member'; end if;
    if p_client_id is not null then
        select id into v_existing from public.messages where sender_id = v_uid and client_id = p_client_id;
        if found then return public.msg_message_json(v_existing); end if;
    end if;
    if v_body is null and v_att_count = 0 then raise exception 'empty message'; end if;
    if v_att_count > 4 then raise exception 'too many attachments'; end if;
    if p_reply_to is not null and not exists (select 1 from public.messages where id = p_reply_to and conversation_id = p_conversation_id) then
        raise exception 'reply target not found';
    end if;
    select count(*) into v_recent from public.messages where sender_id = v_uid and created_at > now() - interval '10 seconds';
    if v_recent >= 20 then raise exception 'rate limited'; end if;
    if not v_mem.can_send then raise exception 'you are muted in this conversation'; end if;

    if v_conv.kind = 'group' then
        if v_conv.only_admins_send and v_mem.role not in ('owner', 'admin', 'moderator') then raise exception 'only admins can send here'; end if;
        if v_att_count > 0 and not v_conv.members_can_send_images and v_mem.role not in ('owner', 'admin', 'moderator') then
            raise exception 'images are disabled in this group';
        end if;
    else
        select user_id into v_other from public.conversation_members where conversation_id = p_conversation_id and user_id <> v_uid limit 1;
        if v_other is null then raise exception 'conversation unavailable'; end if;
        if public.msg_is_blocked(v_uid, v_other) then raise exception 'cannot message this user'; end if;
        v_friends := public.msg_are_friends(v_uid, v_other);
        select * into v_req from public.message_requests where conversation_id = p_conversation_id for update;
        if found and v_req.status <> 'accepted' then
            if v_friends then
                update public.message_requests set status = 'accepted', responded_at = now() where conversation_id = p_conversation_id;
            elsif v_req.status = 'declined' and v_req.recipient_id = v_uid then
                update public.message_requests set status = 'accepted', responded_at = now() where conversation_id = p_conversation_id;
            elsif v_req.status = 'declined' then
                raise exception 'request declined';
            elsif v_req.requester_id = v_uid then
                if v_att_count > 0 then raise exception 'images are not allowed until the request is accepted'; end if;
                if v_req.sent_count >= 3 then raise exception 'wait for the request to be accepted'; end if;
                update public.message_requests set sent_count = sent_count + 1 where conversation_id = p_conversation_id;
            else
                update public.message_requests set status = 'accepted', responded_at = now() where conversation_id = p_conversation_id;
            end if;
        end if;
    end if;

    insert into public.messages (conversation_id, sender_id, body, reply_to_id, client_id)
    values (p_conversation_id, v_uid, v_body, p_reply_to, p_client_id) returning id into v_id;

    for v_att in select * from jsonb_array_elements(coalesce(p_attachments, '[]'::jsonb)) loop
        if coalesce(v_att ->> 'path', '') not like p_conversation_id::text || '/%' or char_length(v_att ->> 'path') > 200 then
            raise exception 'invalid attachment';
        end if;
        insert into public.message_attachments (message_id, conversation_id, storage_path, width, height, size_bytes, mime)
        values (
            v_id, p_conversation_id, v_att ->> 'path',
            nullif(v_att ->> 'width', '')::integer, nullif(v_att ->> 'height', '')::integer,
            nullif(v_att ->> 'size', '')::integer, coalesce(v_att ->> 'mime', 'image/jpeg')
        );
    end loop;

    update public.conversations set
        last_message_id = v_id, last_message_at = now(), last_sender_id = v_uid,
        last_message_preview = case when v_body is not null then left(v_body, 80) else '📷 صورة' end
    where id = p_conversation_id;
    update public.conversation_members set unread_count = unread_count + 1, hidden_at = null
    where conversation_id = p_conversation_id and status = 'active' and user_id <> v_uid;
    update public.conversation_members set unread_count = 0, last_read_at = now(), last_delivered_at = now(), hidden_at = null
    where conversation_id = p_conversation_id and user_id = v_uid;

    v_json := public.msg_message_json(v_id);
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'message_new',
        jsonb_build_object('conversation_id', p_conversation_id, 'kind', v_conv.kind, 'message', v_json));
    return v_json;
end $$;

create or replace function public.edit_message(p_message_id uuid, p_body text)
returns jsonb language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); m public.messages%rowtype; v_body text := nullif(btrim(coalesce(p_body, '')), ''); v_json jsonb;
begin
    select * into m from public.messages where id = p_message_id for update;
    if not found or m.sender_id is distinct from v_uid or m.kind <> 'user' or m.deleted_at is not null then raise exception 'cannot edit this message'; end if;
    if m.created_at < now() - interval '24 hours' then raise exception 'edit window has passed'; end if;
    if v_body is null and not exists (select 1 from public.message_attachments where message_id = m.id) then raise exception 'empty message'; end if;
    if not exists (select 1 from public.conversation_members where conversation_id = m.conversation_id and user_id = v_uid and status = 'active') then
        raise exception 'not a member';
    end if;
    update public.messages set body = v_body, edited_at = now() where id = m.id;
    perform public.msg_refresh_last(m.conversation_id);
    v_json := public.msg_message_json(m.id);
    perform public.msg_broadcast(public.msg_active_ids(m.conversation_id), 'message_updated',
        jsonb_build_object('conversation_id', m.conversation_id, 'message', v_json));
    return v_json;
end $$;

create or replace function public.delete_message(p_message_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare
    v_uid uuid := public.msg_uid(); m public.messages%rowtype; v_me public.conversation_members%rowtype;
    v_target public.conversation_members%rowtype; v_conv public.conversations%rowtype; v_allowed boolean := false;
begin
    select * into m from public.messages where id = p_message_id for update;
    if not found or m.deleted_at is not null or m.kind <> 'user' then raise exception 'message not found'; end if;
    select * into v_me from public.conversation_members where conversation_id = m.conversation_id and user_id = v_uid and status = 'active';
    if not found then raise exception 'not a member'; end if;
    select * into v_conv from public.conversations where id = m.conversation_id;
    if m.sender_id = v_uid then
        v_allowed := true;
    elsif v_conv.kind = 'group' and v_me.role in ('owner', 'admin', 'moderator') then
        select * into v_target from public.conversation_members where conversation_id = m.conversation_id and user_id = m.sender_id;
        v_allowed := not found or public.msg_rank(v_me.role) > public.msg_rank(v_target.role);
    end if;
    if not v_allowed then raise exception 'not allowed'; end if;
    update public.messages set body = null, deleted_at = now(), deleted_by = v_uid where id = m.id;
    delete from public.message_attachments where message_id = m.id;
    if v_conv.pinned_message_id = m.id then update public.conversations set pinned_message_id = null where id = m.conversation_id; end if;
    perform public.msg_refresh_last(m.conversation_id);
    perform public.msg_broadcast(public.msg_active_ids(m.conversation_id), 'message_updated',
        jsonb_build_object('conversation_id', m.conversation_id, 'message', public.msg_message_json(m.id)));
end $$;

create or replace function public.mark_read(p_conversation_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_rows integer;
begin
    update public.conversation_members set unread_count = 0, last_read_at = now(), last_delivered_at = now()
    where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    get diagnostics v_rows = row_count;
    if v_rows > 0 then
        perform public.msg_broadcast(array_remove(public.msg_active_ids(p_conversation_id), v_uid), 'receipt',
            jsonb_build_object('conversation_id', p_conversation_id, 'user_id', v_uid, 'read_at', now(), 'delivered_at', now()));
    end if;
end $$;

create or replace function public.mark_delivered(p_conversation_ids uuid[] default null)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); r record;
begin
    for r in
        update public.conversation_members m set last_delivered_at = now()
        from public.conversations c
        where c.id = m.conversation_id and m.user_id = v_uid and m.status = 'active'
          and m.last_delivered_at < c.last_message_at
          and (p_conversation_ids is null or m.conversation_id = any (p_conversation_ids))
        returning m.conversation_id
    loop
        perform public.msg_broadcast(array_remove(public.msg_active_ids(r.conversation_id), v_uid), 'receipt',
            jsonb_build_object('conversation_id', r.conversation_id, 'user_id', v_uid, 'delivered_at', now()));
    end loop;
end $$;

create or replace function public.set_conversation_muted(p_conversation_id uuid, p_muted boolean)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    update public.conversation_members set muted = coalesce(p_muted, false)
    where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
end $$;

create or replace function public.hide_conversation(p_conversation_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    update public.conversation_members set hidden_at = now(), unread_count = 0
    where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
end $$;

create or replace function public.pin_message(p_conversation_id uuid, p_message_id uuid default null)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_mem public.conversation_members%rowtype; v_kind text;
begin
    select * into v_mem from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found then raise exception 'not a member'; end if;
    select kind into v_kind from public.conversations where id = p_conversation_id;
    if v_kind = 'group' and v_mem.role not in ('owner', 'admin', 'moderator') then raise exception 'not allowed'; end if;
    if p_message_id is not null and not exists (
        select 1 from public.messages where id = p_message_id and conversation_id = p_conversation_id and deleted_at is null and kind = 'user'
    ) then raise exception 'message not found'; end if;
    update public.conversations set pinned_message_id = p_message_id where id = p_conversation_id;
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'conversation_updated', jsonb_build_object('conversation_id', p_conversation_id));
end $$;

-- ───────────────────────── blocking & reports ─────────────────────────
create or replace function public.block_user(p_user_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    if p_user_id is null or p_user_id = v_uid then raise exception 'invalid user'; end if;
    insert into public.blocked_users (blocker_id, blocked_id) values (v_uid, p_user_id) on conflict do nothing;
    delete from public.user_follows
    where (follower_id = v_uid and followed_id = p_user_id) or (follower_id = p_user_id and followed_id = v_uid);
    update public.message_requests set status = 'declined', responded_at = now()
    where status = 'pending' and ((requester_id = p_user_id and recipient_id = v_uid) or (requester_id = v_uid and recipient_id = p_user_id));
end $$;

create or replace function public.unblock_user(p_user_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    delete from public.blocked_users where blocker_id = v_uid and blocked_id = p_user_id;
end $$;

create or replace function public.list_blocked_users()
returns table (user_id uuid, display_name text, blocked_at timestamptz)
language plpgsql stable security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare v_uid uuid := public.msg_uid();
begin
    return query select b.blocked_id, public.msg_name(b.blocked_id), b.created_at
    from public.blocked_users b where b.blocker_id = v_uid order by b.created_at desc limit 200;
end $$;

create or replace function public.report_message(p_message_id uuid, p_reason text, p_details text default null)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); m public.messages%rowtype;
begin
    select * into m from public.messages where id = p_message_id;
    if not found then raise exception 'message not found'; end if;
    if not exists (select 1 from public.conversation_members where conversation_id = m.conversation_id and user_id = v_uid and status = 'active') then
        raise exception 'not a member';
    end if;
    if (select count(*) from public.message_reports where reporter_id = v_uid and created_at > now() - interval '1 day') >= 20 then
        raise exception 'too many reports today';
    end if;
    insert into public.message_reports (reporter_id, conversation_id, message_id, reported_user_id, reason, details, message_snapshot)
    values (v_uid, m.conversation_id, m.id, m.sender_id, p_reason, left(p_details, 500), left(m.body, 1000))
    on conflict (reporter_id, message_id) where message_id is not null do nothing;
end $$;

create or replace function public.report_member(p_conversation_id uuid, p_user_id uuid, p_reason text, p_details text default null)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    if p_user_id is null or p_user_id = v_uid then raise exception 'invalid user'; end if;
    if not exists (select 1 from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active') then
        raise exception 'not a member';
    end if;
    if (select count(*) from public.message_reports where reporter_id = v_uid and created_at > now() - interval '1 day') >= 20 then
        raise exception 'too many reports today';
    end if;
    insert into public.message_reports (reporter_id, conversation_id, reported_user_id, reason, details)
    values (v_uid, p_conversation_id, p_user_id, p_reason, left(p_details, 500));
end $$;

-- ───────────────────────── groups & communities ─────────────────────────
create or replace function public.create_group(
    p_title text, p_description text default null, p_avatar_data text default null,
    p_visibility text default 'private', p_category text default null, p_member_ids uuid[] default '{}'
)
returns uuid language plpgsql security definer set search_path = public, pg_temp as $$
declare
    v_uid uuid := public.msg_uid(); v_title text := btrim(coalesce(p_title, '')); v_conv uuid; u uuid; v_ids uuid[] := '{}';
begin
    if char_length(v_title) not between 2 and 60 then raise exception 'invalid title'; end if;
    if p_visibility not in ('private', 'public') then raise exception 'invalid visibility'; end if;
    if (select count(*) from public.conversations where owner_id = v_uid and kind = 'group') >= 10 then raise exception 'group limit reached'; end if;
    insert into public.conversations (kind, title, description, avatar_data, visibility, category, owner_id, created_by)
    values ('group', v_title, nullif(btrim(coalesce(p_description, '')), ''), nullif(p_avatar_data, ''), p_visibility, nullif(btrim(coalesce(p_category, '')), ''), v_uid, v_uid)
    returning id into v_conv;
    insert into public.conversation_members (conversation_id, user_id, role) values (v_conv, v_uid, 'owner');
    foreach u in array coalesce(p_member_ids, '{}'::uuid[]) loop
        if u <> v_uid and public.msg_are_friends(v_uid, u) and not public.msg_is_blocked(v_uid, u) and array_length(v_ids, 1) is distinct from 199 then
            insert into public.conversation_members (conversation_id, user_id) values (v_conv, u) on conflict do nothing;
            v_ids := v_ids || u;
        end if;
    end loop;
    perform public.msg_system(v_conv, v_uid, public.msg_name(v_uid) || ' أنشأ المجتمع');
    perform public.msg_broadcast(v_ids, 'conversation_added', jsonb_build_object('conversation_id', v_conv));
    return v_conv;
end $$;

create or replace function public.add_group_members(p_conversation_id uuid, p_user_ids uuid[])
returns integer language plpgsql security definer set search_path = public, pg_temp as $$
declare
    v_uid uuid := public.msg_uid(); v_mem public.conversation_members%rowtype; c public.conversations%rowtype;
    u uuid; v_added uuid[] := '{}'; v_count integer; v_existing public.conversation_members%rowtype;
begin
    select * into c from public.conversations where id = p_conversation_id and kind = 'group';
    if not found then raise exception 'group not found'; end if;
    select * into v_mem from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found then raise exception 'not a member'; end if;
    if v_mem.role not in ('owner', 'admin') and not c.members_can_invite then raise exception 'not allowed'; end if;
    select count(*) into v_count from public.conversation_members where conversation_id = p_conversation_id and status = 'active';
    foreach u in array coalesce(p_user_ids, '{}'::uuid[]) loop
        continue when u = v_uid or v_count + coalesce(array_length(v_added, 1), 0) >= c.member_limit;
        continue when not public.msg_are_friends(v_uid, u) or public.msg_is_blocked(v_uid, u);
        select * into v_existing from public.conversation_members where conversation_id = p_conversation_id and user_id = u;
        if found and (v_existing.status = 'active' or v_existing.status = 'banned') then continue; end if;
        insert into public.conversation_members (conversation_id, user_id, status, role, can_send, hidden_at, unread_count)
        values (p_conversation_id, u, 'active', 'member', true, null, 0)
        on conflict (conversation_id, user_id) do update set status = 'active', role = 'member', can_send = true, hidden_at = null, unread_count = 0, joined_at = now();
        v_added := v_added || u;
    end loop;
    if coalesce(array_length(v_added, 1), 0) > 0 then
        perform public.msg_system(p_conversation_id, v_uid, public.msg_name(v_uid) ||
            case when array_length(v_added, 1) = 1 then ' أضاف ' || public.msg_name(v_added[1]) else ' أضاف ' || array_length(v_added, 1) || ' أعضاء' end);
        perform public.msg_broadcast(v_added, 'conversation_added', jsonb_build_object('conversation_id', p_conversation_id));
    end if;
    return coalesce(array_length(v_added, 1), 0);
end $$;

create or replace function public.remove_group_member(p_conversation_id uuid, p_user_id uuid, p_ban boolean default false)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_me public.conversation_members%rowtype; v_t public.conversation_members%rowtype;
begin
    select * into v_me from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found or v_me.role not in ('owner', 'admin', 'moderator') then raise exception 'not allowed'; end if;
    select * into v_t from public.conversation_members where conversation_id = p_conversation_id and user_id = p_user_id and status = 'active';
    if not found or p_user_id = v_uid then raise exception 'member not found'; end if;
    if public.msg_rank(v_me.role) <= public.msg_rank(v_t.role) then raise exception 'not allowed'; end if;
    update public.conversation_members set status = case when coalesce(p_ban, false) then 'banned' else 'removed' end
    where conversation_id = p_conversation_id and user_id = p_user_id;
    perform public.msg_system(p_conversation_id, v_uid, public.msg_name(v_uid) || ' أزال ' || public.msg_name(p_user_id));
    perform public.msg_broadcast(array[p_user_id], 'conversation_removed', jsonb_build_object('conversation_id', p_conversation_id));
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'conversation_updated', jsonb_build_object('conversation_id', p_conversation_id));
end $$;

create or replace function public.set_member_role(p_conversation_id uuid, p_user_id uuid, p_role text)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_me public.conversation_members%rowtype; v_t public.conversation_members%rowtype;
begin
    if p_role not in ('admin', 'moderator', 'member') then raise exception 'invalid role'; end if;
    select * into v_me from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found or v_me.role not in ('owner', 'admin') then raise exception 'not allowed'; end if;
    select * into v_t from public.conversation_members where conversation_id = p_conversation_id and user_id = p_user_id and status = 'active';
    if not found or p_user_id = v_uid or v_t.role = 'owner' then raise exception 'member not found'; end if;
    if v_me.role = 'admin' and (p_role = 'admin' or v_t.role = 'admin') then raise exception 'not allowed'; end if;
    update public.conversation_members set role = p_role where conversation_id = p_conversation_id and user_id = p_user_id;
    perform public.msg_system(p_conversation_id, v_uid, public.msg_name(p_user_id) ||
        case p_role when 'admin' then ' أصبح مسؤولاً' when 'moderator' then ' أصبح مشرفاً' else ' أصبح عضواً عادياً' end);
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'conversation_updated', jsonb_build_object('conversation_id', p_conversation_id));
end $$;

create or replace function public.set_member_can_send(p_conversation_id uuid, p_user_id uuid, p_can_send boolean)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_me public.conversation_members%rowtype; v_t public.conversation_members%rowtype;
begin
    select * into v_me from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found or v_me.role not in ('owner', 'admin', 'moderator') then raise exception 'not allowed'; end if;
    select * into v_t from public.conversation_members where conversation_id = p_conversation_id and user_id = p_user_id and status = 'active';
    if not found or p_user_id = v_uid or public.msg_rank(v_me.role) <= public.msg_rank(v_t.role) then raise exception 'not allowed'; end if;
    update public.conversation_members set can_send = coalesce(p_can_send, true) where conversation_id = p_conversation_id and user_id = p_user_id;
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'conversation_updated', jsonb_build_object('conversation_id', p_conversation_id));
end $$;

create or replace function public.update_group(
    p_conversation_id uuid, p_title text default null, p_description text default null, p_avatar_data text default null,
    p_clear_avatar boolean default false, p_visibility text default null, p_category text default null,
    p_only_admins_send boolean default null, p_members_can_invite boolean default null, p_members_can_send_images boolean default null
)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_me public.conversation_members%rowtype;
begin
    select * into v_me from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found or v_me.role not in ('owner', 'admin') then raise exception 'not allowed'; end if;
    if p_title is not null and char_length(btrim(p_title)) not between 2 and 60 then raise exception 'invalid title'; end if;
    if p_visibility is not null and p_visibility not in ('private', 'public') then raise exception 'invalid visibility'; end if;
    update public.conversations set
        title = coalesce(nullif(btrim(coalesce(p_title, '')), ''), title),
        description = case when p_description is null then description else nullif(btrim(p_description), '') end,
        avatar_data = case when p_clear_avatar then null when p_avatar_data is not null then p_avatar_data else avatar_data end,
        visibility = coalesce(p_visibility, visibility),
        category = case when p_category is null then category else nullif(btrim(p_category), '') end,
        only_admins_send = coalesce(p_only_admins_send, only_admins_send),
        members_can_invite = coalesce(p_members_can_invite, members_can_invite),
        members_can_send_images = coalesce(p_members_can_send_images, members_can_send_images)
    where id = p_conversation_id and kind = 'group';
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'conversation_updated', jsonb_build_object('conversation_id', p_conversation_id));
end $$;

create or replace function public.leave_conversation(p_conversation_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_me public.conversation_members%rowtype; v_next uuid; c public.conversations%rowtype;
begin
    select * into c from public.conversations where id = p_conversation_id and kind = 'group';
    if not found then raise exception 'group not found'; end if;
    select * into v_me from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid and status = 'active';
    if not found then raise exception 'not a member'; end if;
    update public.conversation_members set status = 'left', unread_count = 0 where conversation_id = p_conversation_id and user_id = v_uid;
    if v_me.role = 'owner' then
        select user_id into v_next from public.conversation_members
        where conversation_id = p_conversation_id and status = 'active'
        order by public.msg_rank(role) desc, joined_at limit 1;
        if v_next is null then
            delete from public.conversations where id = p_conversation_id;
            return;
        end if;
        update public.conversation_members set role = 'owner' where conversation_id = p_conversation_id and user_id = v_next;
        update public.conversations set owner_id = v_next where id = p_conversation_id;
    end if;
    perform public.msg_system(p_conversation_id, v_uid, public.msg_name(v_uid) || ' غادر المجتمع');
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'conversation_updated', jsonb_build_object('conversation_id', p_conversation_id));
end $$;

create or replace function public.delete_group(p_conversation_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); v_members uuid[];
begin
    if not exists (select 1 from public.conversations where id = p_conversation_id and kind = 'group' and owner_id = v_uid) then
        raise exception 'only the owner can delete the group';
    end if;
    v_members := public.msg_active_ids(p_conversation_id);
    delete from public.conversations where id = p_conversation_id;
    perform public.msg_broadcast(v_members, 'conversation_removed', jsonb_build_object('conversation_id', p_conversation_id));
end $$;

create or replace function public.transfer_group_ownership(p_conversation_id uuid, p_user_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid();
begin
    if not exists (select 1 from public.conversations where id = p_conversation_id and kind = 'group' and owner_id = v_uid) then
        raise exception 'only the owner can transfer ownership';
    end if;
    if p_user_id = v_uid or not exists (select 1 from public.conversation_members where conversation_id = p_conversation_id and user_id = p_user_id and status = 'active') then
        raise exception 'member not found';
    end if;
    update public.conversation_members set role = 'admin' where conversation_id = p_conversation_id and user_id = v_uid;
    update public.conversation_members set role = 'owner' where conversation_id = p_conversation_id and user_id = p_user_id;
    update public.conversations set owner_id = p_user_id where id = p_conversation_id;
    perform public.msg_system(p_conversation_id, v_uid, public.msg_name(p_user_id) || ' أصبح مالك المجتمع');
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'conversation_updated', jsonb_build_object('conversation_id', p_conversation_id));
end $$;

create or replace function public.discover_groups(p_query text default null, p_category text default null, p_limit integer default 30, p_offset integer default 0)
returns table (conversation_id uuid, title text, description text, category text, member_count integer, is_member boolean)
language plpgsql stable security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare v_uid uuid := public.msg_uid();
begin
    return query
    select c.id, c.title, c.description, c.category,
        (select count(*)::integer from public.conversation_members x where x.conversation_id = c.id and x.status = 'active'),
        exists (select 1 from public.conversation_members x where x.conversation_id = c.id and x.user_id = v_uid and x.status = 'active')
    from public.conversations c
    where c.kind = 'group' and c.visibility = 'public'
      and (p_query is null or p_query = '' or c.title ilike '%' || p_query || '%' or coalesce(c.description, '') ilike '%' || p_query || '%')
      and (p_category is null or p_category = '' or c.category = p_category)
    order by (select count(*) from public.conversation_members x where x.conversation_id = c.id and x.status = 'active') desc, c.created_at desc
    limit least(greatest(coalesce(p_limit, 30), 1), 50) offset greatest(coalesce(p_offset, 0), 0);
end $$;

create or replace function public.join_public_group(p_conversation_id uuid)
returns void language plpgsql security definer set search_path = public, pg_temp as $$
declare v_uid uuid := public.msg_uid(); c public.conversations%rowtype; v_existing public.conversation_members%rowtype; v_count integer;
begin
    select * into c from public.conversations where id = p_conversation_id and kind = 'group' and visibility = 'public';
    if not found then raise exception 'group not found'; end if;
    select * into v_existing from public.conversation_members where conversation_id = p_conversation_id and user_id = v_uid;
    if found and v_existing.status = 'banned' then raise exception 'you are banned from this group'; end if;
    if found and v_existing.status = 'active' then return; end if;
    select count(*) into v_count from public.conversation_members where conversation_id = p_conversation_id and status = 'active';
    if v_count >= c.member_limit then raise exception 'group is full'; end if;
    insert into public.conversation_members (conversation_id, user_id, status, role, can_send, hidden_at, unread_count)
    values (p_conversation_id, v_uid, 'active', 'member', true, null, 0)
    on conflict (conversation_id, user_id) do update set status = 'active', role = 'member', can_send = true, hidden_at = null, unread_count = 0, joined_at = now();
    perform public.msg_system(p_conversation_id, v_uid, public.msg_name(v_uid) || ' انضم إلى المجتمع');
end $$;

-- ───────────────────────── grants ─────────────────────────
do $$
declare f record;
begin
    for f in
        select p.oid::regprocedure as sig, p.proname
        from pg_proc p where p.pronamespace = 'public'::regnamespace
          and (p.proname like 'msg\_%' escape '\' or p.proname in (
            'follow_user', 'get_friendship', 'list_friends', 'get_user_briefs', 'get_messaging_settings', 'update_messaging_settings',
            'touch_presence', 'register_push_token', 'list_my_conversations', 'get_unread_summary', 'get_group_avatars', 'get_conversation',
            'get_conversation_members', 'list_messages', 'start_direct_conversation', 'respond_message_request', 'send_message',
            'edit_message', 'delete_message', 'mark_read', 'mark_delivered', 'set_conversation_muted', 'hide_conversation', 'pin_message',
            'block_user', 'unblock_user', 'list_blocked_users', 'report_message', 'report_member', 'create_group', 'add_group_members',
            'remove_group_member', 'set_member_role', 'set_member_can_send', 'update_group', 'leave_conversation', 'delete_group',
            'transfer_group_ownership', 'discover_groups', 'join_public_group'))
    loop
        execute format('revoke all on function %s from public, anon, authenticated', f.sig);
        if f.proname not like 'msg\_%' escape '\' then
            execute format('grant execute on function %s to authenticated', f.sig);
        end if;
    end loop;
end $$;

grant execute on function public.msg_topic_allowed(text, boolean) to authenticated;
grant execute on function public.msg_can_upload_image(text) to authenticated;
grant execute on function public.msg_can_read_image(text) to authenticated;

-- hardening
alter function public.msg_rank(text) set search_path = public, pg_temp;

-- Additive profile media and community avatar frames.
-- Existing avatar_data and conversation avatar_data remain intact as legacy/static fallbacks.

alter table public.user_profiles
    add column if not exists profile_media_path text,
    add column if not exists profile_media_type text;

do $$
begin
    if not exists (select 1 from pg_constraint where conname = 'user_profiles_media_shape_check') then
        alter table public.user_profiles
            add constraint user_profiles_media_shape_check check (
                (profile_media_path is null and profile_media_type is null)
                or (
                    profile_media_path is not null
                    and profile_media_type in ('gif', 'video/mp4')
                    and split_part(profile_media_path, '/', 1) = user_id::text
                    and profile_media_path !~ '(^/|\.\.|//)'
                )
            );
    end if;
end $$;

grant update (profile_media_path, profile_media_type) on public.user_profiles to authenticated;
grant insert (profile_media_path, profile_media_type) on public.user_profiles to authenticated;

-- A private bucket keeps media behind profile visibility checks. Static avatars remain in avatar_data.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('profile-media', 'profile-media', false, 15728640, array['image/gif', 'video/mp4'])
on conflict (id) do nothing;

create or replace function public.can_view_profile_media(p_user_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public, pg_temp
as $$
    select exists (
        select 1
        from public.user_profiles p
        where p.user_id = p_user_id
          and (
              p.user_id = auth.uid()
              or coalesce(p.profile_visibility, 'public') = 'public'
              or (
                  coalesce(p.profile_visibility, 'public') = 'followers'
                  and exists (
                      select 1 from public.user_follows f
                      where f.follower_id = auth.uid() and f.followed_id = p.user_id
                  )
              )
          )
    );
$$;
revoke all on function public.can_view_profile_media(uuid) from public, anon;
grant execute on function public.can_view_profile_media(uuid) to authenticated;

create policy profile_media_read_visible_profiles
    on storage.objects for select to authenticated
    using (
        bucket_id = 'profile-media'
        and public.can_view_profile_media(nullif(split_part(name, '/', 1), '')::uuid)
    );

create policy profile_media_insert_own
    on storage.objects for insert to authenticated
    with check (
        bucket_id = 'profile-media'
        and split_part(name, '/', 1) = auth.uid()::text
        and name !~ '(^/|\.\.|//)'
    );

create or replace function public.get_public_profile_media(p_user_id uuid)
returns table (media_path text, media_type text)
language sql
stable
security definer
set search_path = public, pg_temp
as $$
    select p.profile_media_path, p.profile_media_type
    from public.user_profiles p
    where p.user_id = p_user_id
      and public.can_view_profile_media(p_user_id)
      and p.profile_media_path is not null;
$$;
revoke all on function public.get_public_profile_media(uuid) from public, anon;
grant execute on function public.get_public_profile_media(uuid) to authenticated;

alter table public.conversations
    add column if not exists avatar_frame_id text;

do $$
begin
    if not exists (select 1 from pg_constraint where conname = 'conversations_avatar_frame_id_check') then
        alter table public.conversations
            add constraint conversations_avatar_frame_id_check check (
                avatar_frame_id is null
                or avatar_frame_id in ('gold', 'flame', 'ice', 'violet', 'emerald')
            );
    end if;
end $$;

create or replace function public.get_group_avatar_details(p_ids uuid[])
returns table (conversation_id uuid, avatar_data text, avatar_frame_id text)
language plpgsql
stable
security definer
set search_path = public, pg_temp
as $$
#variable_conflict use_column
declare v_uid uuid := public.msg_uid();
begin
    return query
    select c.id, c.avatar_data, c.avatar_frame_id
    from public.conversations c
    where c.id = any (p_ids[1:40])
      and c.kind = 'group'
      and (c.avatar_data is not null or c.avatar_frame_id is not null)
      and (
          c.visibility = 'public'
          or exists (
              select 1 from public.conversation_members m
              where m.conversation_id = c.id and m.user_id = v_uid and m.status = 'active'
          )
      );
end $$;
revoke all on function public.get_group_avatar_details(uuid[]) from public, anon, authenticated;
grant execute on function public.get_group_avatar_details(uuid[]) to authenticated;

create or replace function public.set_group_avatar_frame(p_conversation_id uuid, p_frame_id text default null)
returns void
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare v_uid uuid := public.msg_uid();
begin
    if p_frame_id is not null and p_frame_id not in ('gold', 'flame', 'ice', 'violet', 'emerald') then
        raise exception 'invalid community avatar frame';
    end if;
    if not exists (
        select 1 from public.conversation_members m
        join public.conversations c on c.id = m.conversation_id
        where m.conversation_id = p_conversation_id
          and m.user_id = v_uid
          and m.status = 'active'
          and m.role in ('owner', 'admin')
          and c.kind = 'group'
    ) then
        raise exception 'not allowed';
    end if;
    update public.conversations set avatar_frame_id = p_frame_id
    where id = p_conversation_id and kind = 'group';
    perform public.msg_broadcast(public.msg_active_ids(p_conversation_id), 'conversation_updated', jsonb_build_object('conversation_id', p_conversation_id));
end $$;
revoke all on function public.set_group_avatar_frame(uuid, text) from public, anon, authenticated;
grant execute on function public.set_group_avatar_frame(uuid, text) to authenticated;

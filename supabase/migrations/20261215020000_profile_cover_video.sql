-- Add private animated cover media as a separate slot from avatar media.
-- Existing cover_data and profile_media_path/type remain unchanged.

alter table public.user_profiles
    add column if not exists cover_media_path text,
    add column if not exists cover_media_type text;

do $$
begin
    if not exists (select 1 from pg_constraint where conname = 'user_profiles_cover_media_shape_check') then
        alter table public.user_profiles
            add constraint user_profiles_cover_media_shape_check check (
                (cover_media_path is null and cover_media_type is null)
                or (
                    cover_media_path is not null
                    and cover_media_type in ('gif', 'video/mp4')
                    and split_part(cover_media_path, '/', 1) = user_id::text
                    and cover_media_path !~ '(^/|\.\.|//)'
                )
            );
    end if;
end $$;

grant update (cover_media_path, cover_media_type) on public.user_profiles to authenticated;
grant insert (cover_media_path, cover_media_type) on public.user_profiles to authenticated;

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('profile-cover-media', 'profile-cover-media', false, 15728640, array['image/gif', 'video/mp4'])
on conflict (id) do nothing;

create policy profile_cover_media_read_visible_profiles
    on storage.objects for select to authenticated
    using (
        bucket_id = 'profile-cover-media'
        and public.can_view_profile_media(nullif(split_part(name, '/', 1), '')::uuid)
        and exists (
            select 1 from public.user_profiles p
            where p.user_id = nullif(split_part(name, '/', 1), '')::uuid
              and (
                  p.user_id = auth.uid()
                  or coalesce(p.cover_visibility, 'public') = 'public'
                  or (
                      coalesce(p.cover_visibility, 'public') = 'followers'
                      and exists (
                          select 1 from public.user_follows f
                          where f.follower_id = auth.uid() and f.followed_id = p.user_id
                      )
                  )
              )
        )
    );

create policy profile_cover_media_insert_own
    on storage.objects for insert to authenticated
    with check (
        bucket_id = 'profile-cover-media'
        and split_part(name, '/', 1) = auth.uid()::text
        and name !~ '(^/|\.\.|//)'
    );

create or replace function public.get_public_profile_cover_media(p_user_id uuid)
returns table (media_path text, media_type text)
language sql
stable
security definer
set search_path = public, pg_temp
as $$
    select p.cover_media_path, p.cover_media_type
    from public.user_profiles p
    where p.user_id = p_user_id
      and public.can_view_profile_media(p_user_id)
      and (
          p.user_id = auth.uid()
          or coalesce(p.cover_visibility, 'public') = 'public'
          or (
              coalesce(p.cover_visibility, 'public') = 'followers'
              and exists (
                  select 1 from public.user_follows f
                  where f.follower_id = auth.uid() and f.followed_id = p.user_id
              )
          )
      )
      and p.cover_media_path is not null;
$$;
revoke all on function public.get_public_profile_cover_media(uuid) from public, anon;
grant execute on function public.get_public_profile_cover_media(uuid) to authenticated;

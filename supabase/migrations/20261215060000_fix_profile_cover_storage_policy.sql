-- Fixes: every download from a private bucket (manhwa-cbz, chat-images, profile-media...) failed with
-- HTTP 400 "permission denied for table user_follows".
-- Cause: the storage SELECT policy profile_cover_media_read_visible_profiles read public.user_follows directly,
-- `authenticated` has no privilege on that table, and Postgres evaluates every permissive SELECT policy.
-- Same visibility rules, now evaluated inside a SECURITY DEFINER helper. (Already applied to the live project.)
create or replace function public.can_view_profile_cover_object(p_name text)
returns boolean
language plpgsql
stable
security definer
set search_path = public, pg_temp
as $$
declare
    v_owner uuid;
begin
    begin
        v_owner := nullif(split_part(p_name, '/', 1), '')::uuid;
    exception when others then
        return false;
    end;
    if v_owner is null then
        return false;
    end if;
    return public.can_view_profile_media(v_owner)
       and exists (
            select 1
              from public.user_profiles p
             where p.user_id = v_owner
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
       );
end;
$$;
revoke all on function public.can_view_profile_cover_object(text) from public, anon;
grant execute on function public.can_view_profile_cover_object(text) to authenticated;

drop policy if exists profile_cover_media_read_visible_profiles on storage.objects;
create policy profile_cover_media_read_visible_profiles on storage.objects
    for select to authenticated
    using (
        bucket_id = 'profile-cover-media'
        and public.can_view_profile_cover_object(name)
    );

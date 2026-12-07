-- Community novel comments: list with author name/level, "author of the novel" flag and ownership flag.
create or replace function public.list_community_comments(p_novel_id uuid, p_chapter_id uuid default null, p_limit integer default 100)
returns table (id uuid, user_id uuid, content text, created_at timestamptz, author_name text, author_level integer, is_author boolean, is_mine boolean)
language plpgsql stable security definer set search_path = public, pg_temp as $$
#variable_conflict use_column
declare
    v_uid uuid := auth.uid();
    v_novel public.community_novels%rowtype;
begin
    if v_uid is null then
        raise exception 'authentication required' using errcode = '42501';
    end if;
    select * into v_novel from public.community_novels n where n.id = p_novel_id;
    if not found or not (v_novel.status = 'published' or v_novel.author_id = v_uid) then
        return;
    end if;
    if p_chapter_id is not null and not exists (
        select 1 from public.community_novel_chapters c
        where c.id = p_chapter_id and c.novel_id = p_novel_id
          and (v_novel.author_id = v_uid or public.current_user_has_active_vip() or exists (
              select 1 from public.chapter_unlocks u
              where u.user_id = v_uid and u.chapter_key = 'community:' || c.novel_id::text || ':' || c.id::text))
    ) then
        return;
    end if;
    return query
    select c.id, c.user_id, c.content, c.created_at,
           coalesce(nullif((select p.display_name from public.user_profiles p where p.user_id = c.user_id), ''), 'قارئ السلايم'),
           coalesce((select p.level from public.user_profiles p where p.user_id = c.user_id), 1),
           c.user_id = v_novel.author_id,
           c.user_id = v_uid
    from public.community_comments c
    where c.novel_id = p_novel_id and c.status = 'visible'
      and ((p_chapter_id is null and c.chapter_id is null) or c.chapter_id = p_chapter_id)
    order by c.created_at desc
    limit least(greatest(coalesce(p_limit, 100), 1), 200);
end $$;

revoke all on function public.list_community_comments(uuid, uuid, integer) from public, anon, authenticated;
grant execute on function public.list_community_comments(uuid, uuid, integer) to authenticated;

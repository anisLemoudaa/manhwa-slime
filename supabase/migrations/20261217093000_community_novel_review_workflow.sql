-- Staff review workflow for community novels and chapters.
-- Authors may submit content, but cannot publish it directly through PostgREST.

insert into public.admin_permissions(role, permission) values
    ('owner', 'manage_community_novels'),
    ('admin', 'manage_community_novels'),
    ('moderator', 'manage_community_novels')
on conflict (role, permission) do nothing;

-- Do not expose a chapter whose parent novel is not publicly approved.
drop policy if exists community_chapters_public_read on public.community_novel_chapters;
create policy community_chapters_public_read on public.community_novel_chapters
    for select using (
        (
            status = 'published'
            and exists (
                select 1 from public.community_novels n
                where n.id = community_novel_chapters.novel_id
                  and n.status = 'published'
            )
        )
        or exists (
            select 1 from public.community_novels n
            where n.id = community_novel_chapters.novel_id
              and n.author_id = auth.uid()
        )
    );

-- Backstop for old clients and direct REST writes: a non-moderator's publish
-- request becomes a review request. Edits to published material also re-enter review.
create or replace function public.guard_community_novel_publication()
returns trigger
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
    if auth.uid() is null or public.has_admin_permission('manage_community_novels') then
        return new;
    end if;

    if tg_op = 'INSERT' then
        if new.status = 'published' then
            new.status := 'under_review';
            new.published_at := null;
        end if;
        return new;
    end if;

    if tg_table_name = 'community_novels' then
        if new.status = 'published' and old.status is distinct from 'published' then
            new.status := 'under_review';
            new.published_at := null;
        elsif old.status = 'published' and (
            new.title is distinct from old.title
            or new.description is distinct from old.description
            or new.cover_path is distinct from old.cover_path
            or new.language is distinct from old.language
            or new.primary_category is distinct from old.primary_category
            or new.tags is distinct from old.tags
            or new.content_notice is distinct from old.content_notice
            or new.completion_status is distinct from old.completion_status
            or new.author_name is distinct from old.author_name
        ) then
            new.status := 'under_review';
            new.published_at := null;
        elsif new.status = 'under_review' then
            new.published_at := null;
        end if;
    else
        if new.status = 'published' and old.status is distinct from 'published' then
            new.status := 'under_review';
            new.published_at := null;
        elsif old.status = 'published' and (
            new.novel_id is distinct from old.novel_id
            or new.chapter_number is distinct from old.chapter_number
            or new.title is distinct from old.title
            or new.content is distinct from old.content
        ) then
            new.status := 'under_review';
            new.published_at := null;
        elsif new.status = 'under_review' then
            new.published_at := null;
        end if;
    end if;

    return new;
end;
$$;

revoke all on function public.guard_community_novel_publication() from public, anon;
grant execute on function public.guard_community_novel_publication() to authenticated;
drop trigger if exists community_novels_publication_guard on public.community_novels;
create trigger community_novels_publication_guard
    before insert or update on public.community_novels
    for each row execute function public.guard_community_novel_publication();
drop trigger if exists community_novel_chapters_publication_guard on public.community_novel_chapters;
create trigger community_novel_chapters_publication_guard
    before insert or update on public.community_novel_chapters
    for each row execute function public.guard_community_novel_publication();

-- Staff-only queue. The novel queue includes a short first-chapter excerpt;
-- the chapter queue includes a bounded excerpt, not an unbounded content payload.
create or replace function public.community_novel_admin_queue(p_kind text)
returns jsonb
language plpgsql
stable
security definer
set search_path = public, pg_temp
as $$
declare
    v_result jsonb;
begin
    if not public.has_admin_permission('manage_community_novels') then
        raise exception 'permission denied' using errcode = '42501';
    end if;

    if p_kind = 'novel' then
        select coalesce(jsonb_agg(to_jsonb(q) order by q.created_at), '[]'::jsonb)
          into v_result
          from (
              select n.id, n.author_id, coalesce(n.author_name, 'قارئ') as author_name,
                     n.title, n.description, n.primary_category, n.language,
                     n.content_notice, n.completion_status, n.created_at,
                     (select count(*)::integer from public.community_novel_chapters c where c.novel_id = n.id) as chapter_count,
                     (select c.title from public.community_novel_chapters c where c.novel_id = n.id order by c.chapter_number asc limit 1) as first_chapter_title,
                     (select left(c.content, 1200) from public.community_novel_chapters c where c.novel_id = n.id order by c.chapter_number asc limit 1) as first_chapter_preview
                from public.community_novels n
               where n.status = 'under_review'
               order by n.created_at asc
               limit 100
          ) q;
    elsif p_kind = 'chapter' then
        select coalesce(jsonb_agg(to_jsonb(q) order by q.created_at), '[]'::jsonb)
          into v_result
          from (
              select c.id, c.novel_id, c.chapter_number, c.title, c.created_at,
                     coalesce(n.author_name, 'قارئ') as author_name,
                     n.title as novel_title, n.status as novel_status,
                     left(c.content, 1200) as content_preview
                from public.community_novel_chapters c
                join public.community_novels n on n.id = c.novel_id
               where c.status = 'under_review'
               order by c.created_at asc
               limit 100
          ) q;
    else
        raise exception 'invalid queue kind' using errcode = '22023';
    end if;

    return coalesce(v_result, '[]'::jsonb);
end;
$$;
revoke all on function public.community_novel_admin_queue(text) from public, anon;
grant execute on function public.community_novel_admin_queue(text) to authenticated;

-- Approval publishes the item; rejection returns it to the author's draft and
-- sends a private in-app notification. Every decision is audited.
create or replace function public.review_community_novel_submission(
    p_kind text,
    p_id uuid,
    p_approve boolean,
    p_reason text default null
)
returns boolean
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
    v_author_id uuid;
    v_novel_id uuid;
    v_novel_status text;
    v_title text;
    v_target_type text;
    v_action text;
    v_reason text := nullif(trim(coalesce(p_reason, '')), '');
    v_notification_title text;
    v_notification_body text;
begin
    if not public.has_admin_permission('manage_community_novels') then
        raise exception 'permission denied' using errcode = '42501';
    end if;
    if p_kind is null or p_kind not in ('novel', 'chapter') then
        raise exception 'invalid submission kind' using errcode = '22023';
    end if;
    if p_approve is null then
        raise exception 'decision is required' using errcode = '22023';
    end if;
    if not p_approve and (v_reason is null or char_length(v_reason) < 3 or char_length(v_reason) > 500) then
        raise exception 'a rejection reason of 3 to 500 characters is required' using errcode = '22023';
    end if;

    if p_kind = 'novel' then
        update public.community_novels
           set status = case when p_approve then 'published' else 'draft' end,
               published_at = case when p_approve then now() else null end
         where id = p_id and status = 'under_review'
         returning author_id, title into v_author_id, v_title;
        if not found then return false; end if;
        v_novel_id := p_id;
        v_target_type := 'community_novel';
    else
        select n.author_id, n.status
          into v_author_id, v_novel_status
          from public.community_novels n
          join public.community_novel_chapters c on c.novel_id = n.id
         where c.id = p_id;
        if not found then return false; end if;
        if p_approve and v_novel_status <> 'published' then
            return false;
        end if;
        update public.community_novel_chapters c
           set status = case when p_approve then 'published' else 'draft' end,
               published_at = case when p_approve then now() else null end
         where c.id = p_id and c.status = 'under_review'
         returning c.novel_id, 'فصل ' || c.chapter_number::text || ' · ' || c.title
              into v_novel_id, v_title;
        if not found then return false; end if;
        v_target_type := 'community_novel_chapter';
    end if;

    v_action := case when p_approve then 'approve_' else 'reject_' end || p_kind;
    insert into public.admin_audit_logs(actor_id, action, target_type, target_id, reason, metadata)
    values (
        auth.uid(), v_action, v_target_type, p_id::text, v_reason,
        jsonb_build_object('novel_id', v_novel_id, 'author_id', v_author_id, 'decision', case when p_approve then 'approved' else 'rejected' end)
    );

    v_notification_title := case
        when p_approve then 'تم قبول العمل المجتمعي'
        else 'يحتاج العمل المجتمعي إلى تعديل'
    end;
    v_notification_body := case
        when p_approve then format('تمت الموافقة على «%s» ونشره.', v_title)
        else format('لم تتم الموافقة على «%s». سبب المراجعة: %s. يمكنك تعديل العمل وإرساله للمراجعة مجدداً.', v_title, v_reason)
    end;
    insert into public.notifications(recipient_id, title, body, notification_type, created_by)
    values (v_author_id, left(v_notification_title, 120), left(v_notification_body, 2000), 'system', auth.uid());

    return true;
end;
$$;
revoke all on function public.review_community_novel_submission(text, uuid, boolean, text) from public, anon;
grant execute on function public.review_community_novel_submission(text, uuid, boolean, text) to authenticated;

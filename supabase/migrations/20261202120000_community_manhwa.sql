-- Community Manhwa: additive schema for user-published CBZ manhwa/manga.
-- No existing table or data is removed or altered.

create table if not exists public.community_manhwa (
    id uuid primary key default gen_random_uuid(),
    publisher_id uuid not null references auth.users(id) on delete cascade,
    publisher_name text not null default '' check (char_length(publisher_name) <= 80),
    title_ar text not null check (char_length(trim(title_ar)) between 1 and 120),
    title_en text not null default '' check (char_length(title_en) <= 120),
    alt_titles text[] not null default '{}' check (cardinality(alt_titles) <= 10),
    description text not null default '' check (char_length(description) <= 5000),
    cover_path text,
    work_type text not null default 'manhwa' check (work_type in ('manhwa','manga','manhua','webtoon','other')),
    completion_status text not null default 'ongoing' check (completion_status in ('ongoing','completed','hiatus','cancelled')),
    author_name text not null default '' check (char_length(author_name) <= 120),
    artist_name text not null default '' check (char_length(artist_name) <= 120),
    release_year smallint check (release_year between 1900 and 2100),
    age_rating text not null default 'general' check (age_rating in ('general','teen','mature')),
    genres text[] not null default '{}' check (cardinality(genres) <= 6),
    language text not null default 'ar' check (language in ('ar','en','fr','other')),
    review_status text not null default 'draft' check (review_status in ('draft','pending','approved','rejected')),
    rejection_reason text check (char_length(rejection_reason) <= 500),
    reviewed_by uuid references auth.users(id) on delete set null,
    reviewed_at timestamptz,
    published_at timestamptz,
    view_count bigint not null default 0 check (view_count >= 0),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists public.community_manhwa_chapters (
    id uuid primary key default gen_random_uuid(),
    manhwa_id uuid not null references public.community_manhwa(id) on delete cascade,
    chapter_number numeric(8,2) not null check (chapter_number > 0),
    title text not null default '' check (char_length(title) <= 160),
    cbz_path text not null check (char_length(cbz_path) between 1 and 300),
    page_count integer not null check (page_count between 1 and 2000),
    size_bytes bigint not null check (size_bytes > 0),
    review_status text not null default 'draft' check (review_status in ('draft','pending','approved','rejected')),
    rejection_reason text check (char_length(rejection_reason) <= 500),
    reviewed_by uuid references auth.users(id) on delete set null,
    reviewed_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (manhwa_id, chapter_number)
);

create table if not exists public.community_manhwa_favorites (
    user_id uuid not null references auth.users(id) on delete cascade,
    manhwa_id uuid not null references public.community_manhwa(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (user_id, manhwa_id)
);

create table if not exists public.community_manhwa_progress (
    user_id uuid not null references auth.users(id) on delete cascade,
    manhwa_id uuid not null references public.community_manhwa(id) on delete cascade,
    chapter_id uuid references public.community_manhwa_chapters(id) on delete set null,
    page_index integer not null default 0 check (page_index >= 0),
    updated_at timestamptz not null default now(),
    primary key (user_id, manhwa_id)
);

create table if not exists public.community_manhwa_reports (
    id uuid primary key default gen_random_uuid(),
    reporter_id uuid not null references auth.users(id) on delete cascade,
    manhwa_id uuid not null references public.community_manhwa(id) on delete cascade,
    chapter_id uuid references public.community_manhwa_chapters(id) on delete cascade,
    reason text not null check (reason in ('copyright','abuse','spam','inappropriate','other')),
    description text not null default '' check (char_length(description) <= 1000),
    status text not null default 'open' check (status in ('open','reviewing','resolved','dismissed')),
    created_at timestamptz not null default now()
);

create index if not exists community_manhwa_public_idx on public.community_manhwa (review_status, published_at desc);
create index if not exists community_manhwa_publisher_idx on public.community_manhwa (publisher_id, updated_at desc);
create index if not exists community_manhwa_chapters_review_idx on public.community_manhwa_chapters (review_status, created_at);
create index if not exists community_manhwa_reports_open_idx on public.community_manhwa_reports (status, created_at desc);

alter table public.community_manhwa enable row level security;
alter table public.community_manhwa_chapters enable row level security;
alter table public.community_manhwa_favorites enable row level security;
alter table public.community_manhwa_progress enable row level security;
alter table public.community_manhwa_reports enable row level security;

-- Readers see approved work; publishers see their own; moderators see everything.
drop policy if exists community_manhwa_read on public.community_manhwa;
create policy community_manhwa_read on public.community_manhwa for select
    using (review_status = 'approved' or publisher_id = auth.uid() or public.has_admin_permission('resolve_reports'));
drop policy if exists community_manhwa_insert_own on public.community_manhwa;
create policy community_manhwa_insert_own on public.community_manhwa for insert to authenticated
    with check (publisher_id = auth.uid());
drop policy if exists community_manhwa_update_own on public.community_manhwa;
create policy community_manhwa_update_own on public.community_manhwa for update to authenticated
    using (publisher_id = auth.uid()) with check (publisher_id = auth.uid());
drop policy if exists community_manhwa_delete_own on public.community_manhwa;
create policy community_manhwa_delete_own on public.community_manhwa for delete to authenticated
    using (publisher_id = auth.uid());

drop policy if exists community_manhwa_chapters_read on public.community_manhwa_chapters;
create policy community_manhwa_chapters_read on public.community_manhwa_chapters for select using (
    exists (
        select 1 from public.community_manhwa m
        where m.id = manhwa_id
          and ((review_status = 'approved' and m.review_status = 'approved')
               or m.publisher_id = auth.uid()
               or public.has_admin_permission('resolve_reports'))
    )
);
drop policy if exists community_manhwa_chapters_insert_own on public.community_manhwa_chapters;
create policy community_manhwa_chapters_insert_own on public.community_manhwa_chapters for insert to authenticated
    with check (exists (select 1 from public.community_manhwa m where m.id = manhwa_id and m.publisher_id = auth.uid()));
drop policy if exists community_manhwa_chapters_update_own on public.community_manhwa_chapters;
create policy community_manhwa_chapters_update_own on public.community_manhwa_chapters for update to authenticated
    using (exists (select 1 from public.community_manhwa m where m.id = manhwa_id and m.publisher_id = auth.uid()))
    with check (exists (select 1 from public.community_manhwa m where m.id = manhwa_id and m.publisher_id = auth.uid()));
drop policy if exists community_manhwa_chapters_delete_own on public.community_manhwa_chapters;
create policy community_manhwa_chapters_delete_own on public.community_manhwa_chapters for delete to authenticated
    using (exists (select 1 from public.community_manhwa m where m.id = manhwa_id and m.publisher_id = auth.uid()));

drop policy if exists community_manhwa_favorites_own on public.community_manhwa_favorites;
create policy community_manhwa_favorites_own on public.community_manhwa_favorites for all to authenticated
    using (user_id = auth.uid()) with check (user_id = auth.uid());
drop policy if exists community_manhwa_progress_own on public.community_manhwa_progress;
create policy community_manhwa_progress_own on public.community_manhwa_progress for all to authenticated
    using (user_id = auth.uid()) with check (user_id = auth.uid());
drop policy if exists community_manhwa_reports_insert on public.community_manhwa_reports;
create policy community_manhwa_reports_insert on public.community_manhwa_reports for insert to authenticated
    with check (reporter_id = auth.uid());

-- Guards: publishers can never approve themselves, forge counters, or exceed sane limits.
create or replace function public.community_manhwa_guard() returns trigger
language plpgsql security invoker set search_path = public as $$
declare v_admin boolean;
begin
    if coalesce(current_setting('msl.manhwa_internal', true), '') = '1' then return new; end if;
    v_admin := public.has_admin_permission('resolve_reports');
    if v_admin then
        new.updated_at := now();
        return new;
    end if;
    if tg_op = 'INSERT' then
        if new.review_status not in ('draft','pending') then raise exception 'invalid_status'; end if;
        if (select count(*) from public.community_manhwa where publisher_id = new.publisher_id) >= 30 then
            raise exception 'work_limit';
        end if;
        new.view_count := 0; new.reviewed_by := null; new.reviewed_at := null;
        new.rejection_reason := null; new.published_at := null;
    else
        new.publisher_id := old.publisher_id; new.view_count := old.view_count;
        new.reviewed_by := old.reviewed_by; new.reviewed_at := old.reviewed_at;
        new.published_at := old.published_at;
        if new.review_status is distinct from old.review_status then
            if not (new.review_status in ('draft','pending') and old.review_status in ('draft','pending','rejected')) then
                raise exception 'status_change_not_allowed';
            end if;
            new.rejection_reason := null;
        else
            new.rejection_reason := old.rejection_reason;
        end if;
    end if;
    new.updated_at := now();
    return new;
end;
$$;
drop trigger if exists community_manhwa_guard_trg on public.community_manhwa;
create trigger community_manhwa_guard_trg before insert or update on public.community_manhwa
    for each row execute function public.community_manhwa_guard();

create or replace function public.community_manhwa_chapter_guard() returns trigger
language plpgsql security invoker set search_path = public as $$
declare v_admin boolean;
begin
    v_admin := public.has_admin_permission('resolve_reports');
    if v_admin then
        new.updated_at := now();
        return new;
    end if;
    if tg_op = 'INSERT' then
        if new.review_status not in ('draft','pending') then raise exception 'invalid_status'; end if;
        if (select count(*) from public.community_manhwa_chapters where manhwa_id = new.manhwa_id) >= 500 then
            raise exception 'chapter_limit';
        end if;
        new.reviewed_by := null; new.reviewed_at := null; new.rejection_reason := null;
    else
        new.manhwa_id := old.manhwa_id;
        new.reviewed_by := old.reviewed_by; new.reviewed_at := old.reviewed_at;
        if new.review_status is distinct from old.review_status then
            if not (new.review_status in ('draft','pending') and old.review_status in ('draft','pending','rejected')) then
                raise exception 'status_change_not_allowed';
            end if;
            new.rejection_reason := null;
        else
            new.rejection_reason := old.rejection_reason;
        end if;
        -- Replacing the file of an approved chapter sends it back to review.
        if old.review_status = 'approved' and new.cbz_path is distinct from old.cbz_path then
            new.review_status := 'pending';
        end if;
    end if;
    new.updated_at := now();
    return new;
end;
$$;
drop trigger if exists community_manhwa_chapter_guard_trg on public.community_manhwa_chapters;
create trigger community_manhwa_chapter_guard_trg before insert or update on public.community_manhwa_chapters
    for each row execute function public.community_manhwa_chapter_guard();

-- Listing: scope = public | mine | favorites | pending (pending is moderators only).
create or replace function public.community_manhwa_list(
    p_scope text default 'public', p_query text default '', p_genre text default null,
    p_sort text default 'latest', p_limit integer default 40, p_offset integer default 0)
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare
    v_uid uuid := auth.uid();
    v_q text := replace(replace(replace(trim(coalesce(p_query, '')), '\', '\\'), '%', '\%'), '_', '\_');
    v_result jsonb;
begin
    if p_scope not in ('public','mine','favorites','pending') then raise exception 'invalid_scope'; end if;
    if v_uid is null and p_scope in ('mine','favorites') then return '[]'::jsonb; end if;
    if p_scope = 'pending' and not public.has_admin_permission('resolve_reports') then raise exception 'forbidden'; end if;
    select coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb) into v_result from (
        select m.id, m.publisher_id, m.publisher_name, m.title_ar, m.title_en, m.alt_titles, m.description,
               m.cover_path, m.work_type, m.completion_status, m.author_name, m.artist_name, m.release_year,
               m.age_rating, m.genres, m.language, m.review_status, m.rejection_reason, m.view_count,
               m.published_at, m.updated_at,
               (select count(*) from public.community_manhwa_chapters c
                 where c.manhwa_id = m.id and (c.review_status = 'approved' or p_scope in ('mine','pending')))::int as chapter_count,
               (select count(*) from public.community_manhwa_chapters c
                 where c.manhwa_id = m.id and c.review_status = 'pending')::int as pending_chapters,
               (select coalesce(sum(c.page_count), 0) from public.community_manhwa_chapters c
                 where c.manhwa_id = m.id and (c.review_status = 'approved' or p_scope in ('mine','pending')))::int as total_pages,
               (select max(c.chapter_number) from public.community_manhwa_chapters c
                 where c.manhwa_id = m.id and (c.review_status = 'approved' or p_scope in ('mine','pending'))) as latest_chapter,
               (select count(*) from public.community_manhwa_favorites f where f.manhwa_id = m.id)::int as favorite_count,
               exists (select 1 from public.community_manhwa_favorites f where f.manhwa_id = m.id and f.user_id = v_uid) as is_favorite
        from public.community_manhwa m
        where case p_scope
                when 'public' then m.review_status = 'approved'
                when 'mine' then m.publisher_id = v_uid
                when 'favorites' then m.review_status = 'approved' and exists (
                    select 1 from public.community_manhwa_favorites f where f.manhwa_id = m.id and f.user_id = v_uid)
                else m.review_status = 'pending'
              end
          and (v_q = '' or m.title_ar ilike '%' || v_q || '%' or m.title_en ilike '%' || v_q || '%'
               or exists (select 1 from unnest(m.alt_titles) a where a ilike '%' || v_q || '%'))
          and (p_genre is null or p_genre = any(m.genres))
        order by case when p_sort = 'popular' then m.view_count end desc nulls last,
                 coalesce(m.published_at, m.created_at) desc
        limit least(greatest(p_limit, 1), 100) offset greatest(p_offset, 0)
    ) t;
    return v_result;
end;
$$;

create or replace function public.community_manhwa_details(p_id uuid)
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare v_uid uuid := auth.uid(); v_result jsonb;
begin
    select to_jsonb(t) into v_result from (
        select m.id, m.publisher_id, m.publisher_name, m.title_ar, m.title_en, m.alt_titles, m.description,
               m.cover_path, m.work_type, m.completion_status, m.author_name, m.artist_name, m.release_year,
               m.age_rating, m.genres, m.language, m.review_status, m.rejection_reason, m.view_count,
               m.published_at, m.updated_at,
               (select count(*) from public.community_manhwa_chapters c
                 where c.manhwa_id = m.id and (c.review_status = 'approved' or m.publisher_id = v_uid))::int as chapter_count,
               (select count(*) from public.community_manhwa_favorites f where f.manhwa_id = m.id)::int as favorite_count,
               exists (select 1 from public.community_manhwa_favorites f where f.manhwa_id = m.id and f.user_id = v_uid) as is_favorite,
               (select jsonb_build_object('chapter_id', p.chapter_id, 'page_index', p.page_index)
                  from public.community_manhwa_progress p where p.manhwa_id = m.id and p.user_id = v_uid) as my_progress
        from public.community_manhwa m
        where m.id = p_id
          and (m.review_status = 'approved' or m.publisher_id = v_uid or public.has_admin_permission('resolve_reports'))
    ) t;
    return v_result;
end;
$$;

create or replace function public.community_manhwa_chapter_list(p_id uuid)
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare v_uid uuid := auth.uid(); v_result jsonb; v_admin boolean := public.has_admin_permission('resolve_reports');
begin
    select coalesce(jsonb_agg(to_jsonb(t) order by t.chapter_number), '[]'::jsonb) into v_result from (
        select c.id, c.manhwa_id, c.chapter_number, c.title, c.page_count, c.size_bytes, c.cbz_path,
               c.review_status, c.rejection_reason, c.created_at
        from public.community_manhwa_chapters c
        join public.community_manhwa m on m.id = c.manhwa_id
        where c.manhwa_id = p_id
          and ((c.review_status = 'approved' and m.review_status = 'approved') or m.publisher_id = v_uid or v_admin)
    ) t;
    return v_result;
end;
$$;

create or replace function public.community_manhwa_increment_view(p_id uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
    perform set_config('msl.manhwa_internal', '1', true);
    update public.community_manhwa set view_count = view_count + 1 where id = p_id and review_status = 'approved';
    perform set_config('msl.manhwa_internal', '', true);
end;
$$;

-- Publisher sends the work (and every draft/rejected chapter) for review.
create or replace function public.community_manhwa_submit(p_id uuid)
returns jsonb language plpgsql security definer set search_path = public as $$
declare v_m public.community_manhwa%rowtype; v_total int; v_open int;
begin
    select * into v_m from public.community_manhwa where id = p_id and publisher_id = auth.uid() for update;
    if not found then raise exception 'not_owner'; end if;
    if coalesce(v_m.cover_path, '') = '' then raise exception 'cover_required'; end if;
    select count(*) into v_total from public.community_manhwa_chapters where manhwa_id = p_id;
    select count(*) into v_open from public.community_manhwa_chapters
        where manhwa_id = p_id and review_status in ('draft','rejected');
    if v_total = 0 then raise exception 'chapter_required'; end if;
    if v_m.review_status = 'approved' and v_open = 0 then raise exception 'nothing_to_submit'; end if;
    update public.community_manhwa_chapters set review_status = 'pending'
        where manhwa_id = p_id and review_status in ('draft','rejected');
    if v_m.review_status in ('draft','rejected') then
        update public.community_manhwa set review_status = 'pending' where id = p_id;
    end if;
    return jsonb_build_object('submitted_chapters', v_open);
end;
$$;

-- Moderators: kind = manhwa | chapter | report.
create or replace function public.community_manhwa_review(p_kind text, p_id uuid, p_approve boolean, p_reason text default null)
returns void language plpgsql security definer set search_path = public as $$
declare v_publisher uuid; v_title text; v_reason text := nullif(trim(coalesce(p_reason, '')), '');
begin
    if not public.has_admin_permission('resolve_reports') then raise exception 'forbidden'; end if;
    if p_kind = 'report' then
        update public.community_manhwa_reports set status = case when p_approve then 'resolved' else 'dismissed' end where id = p_id;
        if not found then raise exception 'not_found'; end if;
        return;
    end if;
    if not p_approve and v_reason is null then raise exception 'reason_required'; end if;
    if p_kind = 'manhwa' then
        update public.community_manhwa set
            review_status = case when p_approve then 'approved' else 'rejected' end,
            rejection_reason = case when p_approve then null else v_reason end,
            reviewed_by = auth.uid(), reviewed_at = now(),
            published_at = case when p_approve then coalesce(published_at, now()) else published_at end
        where id = p_id returning publisher_id, title_ar into v_publisher, v_title;
        if not found then raise exception 'not_found'; end if;
        if p_approve then
            update public.community_manhwa_chapters set review_status = 'approved', rejection_reason = null,
                reviewed_by = auth.uid(), reviewed_at = now()
            where manhwa_id = p_id and review_status = 'pending';
        end if;
    elsif p_kind = 'chapter' then
        update public.community_manhwa_chapters set
            review_status = case when p_approve then 'approved' else 'rejected' end,
            rejection_reason = case when p_approve then null else v_reason end,
            reviewed_by = auth.uid(), reviewed_at = now()
        where id = p_id returning manhwa_id into p_id;
        if not found then raise exception 'not_found'; end if;
        select publisher_id, title_ar into v_publisher, v_title from public.community_manhwa where id = p_id;
    else
        raise exception 'invalid_kind';
    end if;
    insert into public.community_notifications (recipient_id, actor_id, notification_type, entity_id, payload)
    values (v_publisher, auth.uid(), 'moderation', p_id,
            jsonb_build_object('kind', 'manhwa_' || p_kind, 'approved', p_approve, 'title', v_title, 'reason', v_reason))
    on conflict do nothing;
end;
$$;

create or replace function public.community_manhwa_admin_queue(p_kind text)
returns jsonb language plpgsql stable security definer set search_path = public as $$
declare v_result jsonb;
begin
    if not public.has_admin_permission('resolve_reports') then raise exception 'forbidden'; end if;
    if p_kind = 'chapter' then
        select coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb) into v_result from (
            select c.id, c.manhwa_id, m.title_ar, m.title_en, m.cover_path, m.publisher_name, c.chapter_number,
                   c.title, c.page_count, c.size_bytes, c.cbz_path, c.created_at
            from public.community_manhwa_chapters c join public.community_manhwa m on m.id = c.manhwa_id
            where c.review_status = 'pending' and m.review_status = 'approved'
            order by c.created_at limit 100) t;
    elsif p_kind = 'report' then
        select coalesce(jsonb_agg(to_jsonb(t)), '[]'::jsonb) into v_result from (
            select r.id, r.manhwa_id, r.chapter_id, r.reason, r.description, r.created_at, m.title_ar
            from public.community_manhwa_reports r join public.community_manhwa m on m.id = r.manhwa_id
            where r.status in ('open','reviewing') order by r.created_at limit 100) t;
    else
        raise exception 'invalid_kind';
    end if;
    return v_result;
end;
$$;

do $$
declare fn text;
begin
    foreach fn in array array[
        'community_manhwa_list(text,text,text,text,integer,integer)',
        'community_manhwa_details(uuid)',
        'community_manhwa_chapter_list(uuid)',
        'community_manhwa_increment_view(uuid)',
        'community_manhwa_submit(uuid)',
        'community_manhwa_review(text,uuid,boolean,text)',
        'community_manhwa_admin_queue(text)'
    ] loop
        execute format('revoke all on function public.%s from public, anon', fn);
        execute format('grant execute on function public.%s to authenticated', fn);
    end loop;
end $$;

-- Storage: public covers, private CBZ files gated by review status.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types) values
    ('manhwa-covers', 'manhwa-covers', true, 2097152, array['image/jpeg','image/png','image/webp']),
    ('manhwa-cbz', 'manhwa-cbz', false, 52428800,
     array['application/vnd.comicbook+zip','application/zip','application/x-cbz','application/octet-stream'])
on conflict (id) do nothing;

drop policy if exists manhwa_covers_insert_own on storage.objects;
create policy manhwa_covers_insert_own on storage.objects for insert to authenticated
    with check (bucket_id = 'manhwa-covers' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists manhwa_covers_update_own on storage.objects;
create policy manhwa_covers_update_own on storage.objects for update to authenticated
    using (bucket_id = 'manhwa-covers' and (storage.foldername(name))[1] = auth.uid()::text)
    with check (bucket_id = 'manhwa-covers' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists manhwa_covers_delete_own on storage.objects;
create policy manhwa_covers_delete_own on storage.objects for delete to authenticated
    using (bucket_id = 'manhwa-covers' and (storage.foldername(name))[1] = auth.uid()::text);

drop policy if exists manhwa_cbz_insert_own on storage.objects;
create policy manhwa_cbz_insert_own on storage.objects for insert to authenticated
    with check (bucket_id = 'manhwa-cbz' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists manhwa_cbz_update_own on storage.objects;
create policy manhwa_cbz_update_own on storage.objects for update to authenticated
    using (bucket_id = 'manhwa-cbz' and (storage.foldername(name))[1] = auth.uid()::text)
    with check (bucket_id = 'manhwa-cbz' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists manhwa_cbz_delete_own on storage.objects;
create policy manhwa_cbz_delete_own on storage.objects for delete to authenticated
    using (bucket_id = 'manhwa-cbz' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists manhwa_cbz_read on storage.objects;
create policy manhwa_cbz_read on storage.objects for select to authenticated using (
    bucket_id = 'manhwa-cbz' and (
        (storage.foldername(name))[1] = auth.uid()::text
        or public.has_admin_permission('resolve_reports')
        or exists (
            select 1 from public.community_manhwa_chapters c
            join public.community_manhwa m on m.id = c.manhwa_id
            where c.cbz_path = name and c.review_status = 'approved' and m.review_status = 'approved'
        )
    )
);

-- Return source id and item key with each public favorite so profiles can show "title + source"
-- cards and open the work when tapped.
create or replace function public.get_public_favorites(
    p_user_id uuid, p_item_type text, p_limit integer default 20, p_offset integer default 0
)
returns jsonb
language plpgsql stable security definer set search_path = public, pg_temp
as $$
declare v_visibility text; v_base text; v_allowed boolean; v_items jsonb;
begin
    if p_item_type not in ('manga','novel') then raise exception 'invalid favorite type'; end if;
    select coalesce(profile_visibility,'public'),
        case when p_item_type='novel' then coalesce(novel_favorites_visibility,'private') else coalesce(favorites_visibility,'private') end
    into v_base,v_visibility from public.user_profiles where user_id=p_user_id;
    if not found then v_base:='public'; v_visibility:='private'; end if;
    v_allowed := p_user_id=auth.uid() or
        (v_base='public' and v_visibility='public') or
        (v_base in ('public','followers') and v_visibility='followers' and exists(
            select 1 from public.user_follows f where f.follower_id=auth.uid() and f.followed_id=p_user_id
        ));
    if not v_allowed then return jsonb_build_object('allowed',false,'items','[]'::jsonb); end if;
    select coalesce(jsonb_agg(jsonb_build_object('title',x.title,'cover',x.cover,'source_id',x.source_id,'item_key',x.item_key,'added_at',x.added_at) order by x.added_at desc),'[]'::jsonb)
    into v_items
    from (
        select f.title,f.cover,f.source_id,f.item_key,f.created_at,f.added_at from public.user_favorites f
        where f.user_id=p_user_id and f.item_type=p_item_type
        order by f.added_at desc,f.item_key limit least(greatest(coalesce(p_limit,20),1),50) offset greatest(coalesce(p_offset,0),0)
    ) x;
    return jsonb_build_object('allowed',true,'items',v_items);
end;
$$;

revoke all on function public.get_public_favorites(uuid,text,integer,integer) from public;
grant execute on function public.get_public_favorites(uuid,text,integer,integer) to anon,authenticated;

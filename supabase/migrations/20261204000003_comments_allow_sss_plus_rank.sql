-- Keep comments compatible with the highest rank already emitted by the app/profile API.
-- Existing comments are preserved; only the accepted rank values are expanded.
alter table public.comments
    drop constraint if exists comments_rank_chk;

alter table public.comments
    add constraint comments_rank_chk
    check (rank in ('F', 'E', 'D', 'C', 'B', 'A', 'S', 'SS', 'SS+', 'SSS+'));

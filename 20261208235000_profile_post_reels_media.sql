create table if not exists public.reels (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  caption text not null default '',
  storage_path text not null,
  created_at timestamptz not null default now()
);
alter table public.reels enable row level security;
grant select, insert, update, delete on public.reels to authenticated;
create policy reels_read_authenticated on public.reels for select to authenticated using (true);
create policy reels_insert_own on public.reels for insert to authenticated with check ((select auth.uid()) = user_id);
create policy reels_update_own on public.reels for update to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
create policy reels_delete_own on public.reels for delete to authenticated using ((select auth.uid()) = user_id);
create index if not exists reels_created_at_idx on public.reels (created_at desc);
insert into storage.buckets (id,name,public,file_size_limit,allowed_mime_types)
values ('public-media','public-media',true,104857600,array['image/jpeg','image/png','image/webp','image/gif','video/mp4','video/webm'])
on conflict (id) do update set public=true,file_size_limit=excluded.file_size_limit,allowed_mime_types=excluded.allowed_mime_types;
grant select,insert,update,delete on storage.objects to authenticated;
create policy public_media_upload_own on storage.objects for insert to authenticated with check (bucket_id='public-media' and (storage.foldername(name))[1]=(select auth.uid())::text);
create policy public_media_update_own on storage.objects for update to authenticated using (bucket_id='public-media' and (storage.foldername(name))[1]=(select auth.uid())::text) with check (bucket_id='public-media' and (storage.foldername(name))[1]=(select auth.uid())::text);
create policy public_media_delete_own on storage.objects for delete to authenticated using (bucket_id='public-media' and (storage.foldername(name))[1]=(select auth.uid())::text);

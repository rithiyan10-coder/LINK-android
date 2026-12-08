create table if not exists public.conversation_typing (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  updated_at timestamptz not null default now(),
  primary key (conversation_id, user_id)
);
create index if not exists conversation_typing_updated_at_idx on public.conversation_typing (conversation_id, updated_at desc);
create index if not exists messages_conversation_created_at_idx on public.messages (conversation_id, created_at desc);
alter table public.conversation_typing enable row level security;
grant select, insert, update, delete on public.conversation_typing to authenticated;
create policy conversation_typing_read_members on public.conversation_typing for select to authenticated using (private.is_conversation_member(conversation_id));
create policy conversation_typing_write_self on public.conversation_typing for insert to authenticated with check ((select auth.uid()) = user_id and private.is_conversation_member(conversation_id));
create policy conversation_typing_update_self on public.conversation_typing for update to authenticated using ((select auth.uid()) = user_id and private.is_conversation_member(conversation_id)) with check ((select auth.uid()) = user_id and private.is_conversation_member(conversation_id));
create policy conversation_typing_delete_self on public.conversation_typing for delete to authenticated using ((select auth.uid()) = user_id and private.is_conversation_member(conversation_id));
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('chat-media', 'chat-media', false, 20971520, array['image/jpeg','image/png','image/webp','image/gif','video/mp4','video/webm'])
on conflict (id) do update set public = false, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;
grant select, insert, delete on storage.objects to authenticated;
create policy chat_media_read_members on storage.objects for select to authenticated using (bucket_id = 'chat-media' and private.is_conversation_member(((storage.foldername(name))[1])::uuid));
create policy chat_media_upload_members on storage.objects for insert to authenticated with check (bucket_id = 'chat-media' and private.is_conversation_member(((storage.foldername(name))[1])::uuid) and (storage.foldername(name))[2] = (select auth.uid())::text);
create policy chat_media_delete_own on storage.objects for delete to authenticated using (bucket_id = 'chat-media' and private.is_conversation_member(((storage.foldername(name))[1])::uuid) and (storage.foldername(name))[2] = (select auth.uid())::text);

create or replace function private.notify_link_activity()
returns trigger language plpgsql security definer set search_path = public, private, pg_temp as $$
declare row_data jsonb := to_jsonb(new); actor uuid; recipient uuid; target uuid; event_type text; event_body text;
begin
  if tg_table_name = 'follows' then
    actor := (row_data->>'follower_id')::uuid; recipient := (row_data->>'following_id')::uuid; event_type := 'new_follower'; event_body := 'You have a new follower.';
  elsif tg_table_name = 'likes' then
    actor := (row_data->>'user_id')::uuid; target := (row_data->>'post_id')::uuid; select author_id into recipient from public.posts where id = target; event_type := 'post_like'; event_body := 'Someone liked your post.';
  elsif tg_table_name = 'comments' then
    actor := (row_data->>'author_id')::uuid; target := (row_data->>'post_id')::uuid; select author_id into recipient from public.posts where id = target; event_type := 'post_comment'; event_body := 'Someone commented on your post.';
  elsif tg_table_name = 'messages' then
    actor := (row_data->>'sender_id')::uuid; target := (row_data->>'conversation_id')::uuid;
    insert into public.notifications(recipient_id, actor_id, type, entity_id, body, is_read)
      select cm.user_id, actor, 'new_message', (row_data->>'id')::uuid, 'You received a new message.', false
      from public.conversation_members cm where cm.conversation_id = target and cm.user_id <> actor;
    return new;
  elsif tg_table_name = 'reel_likes' then
    actor := (row_data->>'user_id')::uuid; target := (row_data->>'reel_id')::uuid; select user_id into recipient from public.reels where id = target; event_type := 'reel_like'; event_body := 'Someone liked your Reel.';
  elsif tg_table_name = 'reel_comments' then
    actor := (row_data->>'user_id')::uuid; target := (row_data->>'reel_id')::uuid; select user_id into recipient from public.reels where id = target; event_type := 'reel_comment'; event_body := 'Someone commented on your Reel.';
  else return new; end if;
  if recipient is not null and actor is not null and recipient <> actor then
    insert into public.notifications(recipient_id, actor_id, type, entity_id, body, is_read) values (recipient, actor, event_type, target, event_body, false);
  end if;
  return new;
end; $$;
revoke all on function private.notify_link_activity() from public, anon, authenticated;
drop trigger if exists link_follow_notification on public.follows;
create trigger link_follow_notification after insert on public.follows for each row execute function private.notify_link_activity();
drop trigger if exists link_post_like_notification on public.likes;
create trigger link_post_like_notification after insert on public.likes for each row execute function private.notify_link_activity();
drop trigger if exists link_post_comment_notification on public.comments;
create trigger link_post_comment_notification after insert on public.comments for each row execute function private.notify_link_activity();
drop trigger if exists link_message_notification on public.messages;
create trigger link_message_notification after insert on public.messages for each row execute function private.notify_link_activity();
drop trigger if exists link_reel_like_notification on public.reel_likes;
create trigger link_reel_like_notification after insert on public.reel_likes for each row execute function private.notify_link_activity();
drop trigger if exists link_reel_comment_notification on public.reel_comments;
create trigger link_reel_comment_notification after insert on public.reel_comments for each row execute function private.notify_link_activity();

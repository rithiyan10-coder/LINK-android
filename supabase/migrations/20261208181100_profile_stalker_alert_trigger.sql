create or replace function private.notify_profile_stalker()
returns trigger language plpgsql security definer set search_path = public, pg_temp as $$
declare visit_count integer; alerts_enabled boolean;
begin
  select coalesce(p.stalker_alerts_enabled, true) into alerts_enabled from public.profiles p where p.id = new.profile_id;
  if not coalesce(alerts_enabled, false) then return new; end if;
  select count(*) into visit_count from public.profile_visits
    where profile_id = new.profile_id and visitor_id = new.visitor_id and visited_at >= now() - interval '24 hours';
  if visit_count >= 5 and not exists (
    select 1 from public.notifications n where n.recipient_id = new.profile_id and n.actor_id = new.visitor_id
      and n.type = 'profile_stalker_alert' and n.created_at >= date_trunc('day', now())
  ) then
    insert into public.notifications(recipient_id, actor_id, type, entity_id, body, is_read)
    values (new.profile_id, new.visitor_id, 'profile_stalker_alert', new.visitor_id, 'Someone has viewed your profile repeatedly today.', false);
  end if;
  return new;
end; $$;
revoke all on function private.notify_profile_stalker() from public, anon, authenticated;
drop trigger if exists profile_stalker_alert_trigger on public.profile_visits;
create trigger profile_stalker_alert_trigger after insert on public.profile_visits for each row execute function private.notify_profile_stalker();

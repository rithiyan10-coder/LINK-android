create or replace function private.dedupe_profile_visit()
returns trigger language plpgsql security definer set search_path = public, pg_temp as $$
begin
  if exists (select 1 from public.profile_visits v where v.profile_id = new.profile_id and v.visitor_id = new.visitor_id and v.visited_at > now() - interval '30 minutes') then
    return null;
  end if;
  return new;
end; $$;
revoke all on function private.dedupe_profile_visit() from public, anon, authenticated;
drop trigger if exists profile_visit_dedupe on public.profile_visits;
create trigger profile_visit_dedupe before insert on public.profile_visits for each row execute function private.dedupe_profile_visit();

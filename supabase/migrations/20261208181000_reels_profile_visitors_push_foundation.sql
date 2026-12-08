alter table public.profiles
  add column if not exists profile_views_enabled boolean not null default true,
  add column if not exists stalker_alerts_enabled boolean not null default true;

create table if not exists public.profile_visits (
  id uuid primary key default gen_random_uuid(),
  profile_id uuid not null references public.profiles(id) on delete cascade,
  visitor_id uuid not null references public.profiles(id) on delete cascade,
  visited_at timestamptz not null default now(),
  constraint profile_visits_no_self check (profile_id <> visitor_id)
);
create index if not exists profile_visits_profile_time_idx on public.profile_visits(profile_id, visited_at desc);
create index if not exists profile_visits_visitor_time_idx on public.profile_visits(visitor_id, visited_at desc);
alter table public.profile_visits enable row level security;
drop policy if exists profile_visits_insert_self on public.profile_visits;
create policy profile_visits_insert_self on public.profile_visits for insert to authenticated
with check (visitor_id = (select auth.uid()) and profile_id <> (select auth.uid())
  and exists (select 1 from public.profiles p where p.id = profile_visits.profile_id and p.profile_views_enabled = true));
drop policy if exists profile_visits_read_owner on public.profile_visits;
create policy profile_visits_read_owner on public.profile_visits for select to authenticated
using (profile_id = (select auth.uid()));

create table if not exists public.reel_likes (
  reel_id uuid not null references public.reels(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (reel_id, user_id)
);
create table if not exists public.reel_comments (
  id uuid primary key default gen_random_uuid(),
  reel_id uuid not null references public.reels(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  body text not null check (char_length(body) between 1 and 2000),
  created_at timestamptz not null default now()
);
create index if not exists reel_comments_reel_time_idx on public.reel_comments(reel_id, created_at desc);
alter table public.reel_likes enable row level security;
alter table public.reel_comments enable row level security;
drop policy if exists reel_likes_read_auth on public.reel_likes;
create policy reel_likes_read_auth on public.reel_likes for select to authenticated using (true);
drop policy if exists reel_likes_insert_self on public.reel_likes;
create policy reel_likes_insert_self on public.reel_likes for insert to authenticated with check (user_id = (select auth.uid()));
drop policy if exists reel_likes_delete_self on public.reel_likes;
create policy reel_likes_delete_self on public.reel_likes for delete to authenticated using (user_id = (select auth.uid()));
drop policy if exists reel_comments_read_auth on public.reel_comments;
create policy reel_comments_read_auth on public.reel_comments for select to authenticated using (true);
drop policy if exists reel_comments_insert_self on public.reel_comments;
create policy reel_comments_insert_self on public.reel_comments for insert to authenticated with check (user_id = (select auth.uid()));
drop policy if exists reel_comments_delete_self on public.reel_comments;
create policy reel_comments_delete_self on public.reel_comments for delete to authenticated using (user_id = (select auth.uid()));

create table if not exists public.device_push_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  fcm_token text not null unique,
  platform text not null default 'android' check (platform in ('android')),
  updated_at timestamptz not null default now()
);
alter table public.device_push_tokens enable row level security;
drop policy if exists device_push_tokens_owner_all on public.device_push_tokens;
create policy device_push_tokens_owner_all on public.device_push_tokens for all to authenticated
using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));

grant select, insert on public.profile_visits to authenticated;
grant select, insert, delete on public.reel_likes to authenticated;
grant select, insert, delete on public.reel_comments to authenticated;
grant select, insert, update, delete on public.device_push_tokens to authenticated;

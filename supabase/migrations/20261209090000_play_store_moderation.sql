-- User-generated content safety: user blocks and abuse reports.
create table if not exists public.user_blocks (
    user_id uuid not null references auth.users(id) on delete cascade,
    blocked_user_id uuid not null references auth.users(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (user_id, blocked_user_id),
    constraint user_blocks_no_self_block check (user_id <> blocked_user_id)
);

create table if not exists public.content_reports (
    id uuid primary key default gen_random_uuid(),
    reporter_id uuid not null references auth.users(id) on delete cascade,
    target_type text not null check (target_type in ('post', 'user', 'reel')),
    target_id uuid not null,
    reason text not null check (char_length(reason) between 3 and 500),
    created_at timestamptz not null default now()
);

alter table public.user_blocks enable row level security;
alter table public.content_reports enable row level security;

drop policy if exists "Users can view their own blocks" on public.user_blocks;
create policy "Users can view their own blocks"
on public.user_blocks for select to authenticated
using (auth.uid() = user_id);

drop policy if exists "Users can block accounts" on public.user_blocks;
create policy "Users can block accounts"
on public.user_blocks for insert to authenticated
with check (auth.uid() = user_id and user_id <> blocked_user_id);

drop policy if exists "Users can unblock accounts" on public.user_blocks;
create policy "Users can unblock accounts"
on public.user_blocks for delete to authenticated
using (auth.uid() = user_id);

drop policy if exists "Users can submit content reports" on public.content_reports;
create policy "Users can submit content reports"
on public.content_reports for insert to authenticated
with check (auth.uid() = reporter_id);

-- Reports are intentionally not readable by ordinary clients.

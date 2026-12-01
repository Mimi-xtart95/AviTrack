create table if not exists public.barns (
    id text primary key,
    name text not null,
    breed text not null,
    initial_bird_count integer not null,
    created_at timestamptz default now()
);

create table if not exists public.daily_logs (
    id text primary key,
    barn_id text not null references public.barns(id) on delete cascade,
    epoch_day integer not null,
    analog_temp_min double precision not null,
    analog_temp_max double precision not null,
    digital_temp_min double precision not null,
    digital_temp_max double precision not null,
    relative_humidity_avg double precision not null,
    mortality_count integer not null,
    feed_kg double precision not null,
    water_m3 double precision not null,
    litter_percentage integer not null,
    notes text default '',
    updated_at timestamptz default now(),
    -- This unique index also supports lookups by barn_id.
    unique (barn_id, epoch_day)
);

alter table public.barns enable row level security;
alter table public.daily_logs enable row level security;

-- This demo uses a publishable key before any Supabase user authentication.
revoke all on table public.barns, public.daily_logs from public, anon;
grant usage on schema public to anon;
grant select, insert, update on table public.barns, public.daily_logs to anon;

create policy "Demo can read barns"
    on public.barns for select to anon
    using (true);

create policy "Demo can insert barns"
    on public.barns for insert to anon
    with check (true);

create policy "Demo can update barns"
    on public.barns for update to anon
    using (true)
    with check (true);

create policy "Demo can read daily logs"
    on public.daily_logs for select to anon
    using (true);

create policy "Demo can insert daily logs"
    on public.daily_logs for insert to anon
    with check (true);

create policy "Demo can update daily logs"
    on public.daily_logs for update to anon
    using (true)
    with check (true);

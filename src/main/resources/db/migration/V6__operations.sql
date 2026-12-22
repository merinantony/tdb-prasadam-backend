create table vendors(
 id uuid primary key, temple bigint references workspaces, zone varchar(80) not null,
 name varchar(120) not null, licence varchar(120) not null, unique(temple,licence));
create table rates(
 temple bigint, zone varchar(80), sku varchar(120), paise bigint not null, grams bigint not null,
 primary key(temple,zone,sku));
create table journal(
 seq bigint generated always as identity primary key, temple bigint references workspaces,
 ticket uuid not null, kind varchar(32) not null, subject varchar(120) not null,
 details varchar(4000) not null, logged timestamp with time zone default current_timestamp,
 photo blob, unique(temple,ticket));
create index journal_lookup on journal(temple,kind,subject,seq);
create table lots(
 id uuid primary key, temple bigint references workspaces, material varchar(120), supplier varchar(120),
 warehouse varchar(16), expiry date, received bigint, remaining bigint check(remaining>=0), quality varchar(20));
create index fefo on lots(temple,material,warehouse,quality,expiry);
create table issues(
 temple bigint, batch varchar(120), lot uuid references lots, grams bigint, product varchar(120),
 primary key(temple,batch,lot));
create table parcels(
 order_id uuid primary key references orders, temple bigint, stage varchar(16), tracking varchar(120) unique);
create table demand(
 temple bigint, material varchar(120), for_day date, visitors bigint, used_grams bigint,
 primary key(temple,material,for_day));

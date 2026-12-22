create table people(
 id uuid primary key, full_name varchar(100) not null, email varchar(254) not null unique,
 phone varchar(10) not null, password_hash varchar(200) not null,
 staff_temple bigint unique references workspaces);
alter table workspaces add upi varchar(100);
alter table items add archived boolean default false not null;
alter table orders add devotee uuid references people;
alter table orders add pickup varchar(5);
alter table orders add token bigint generated always as identity unique;
alter table orders add payment varchar(30) default 'UNVERIFIED' not null;
alter table orders add payment_ref varchar(60) unique;
alter table orders add payee varchar(100);
alter table orders add collected timestamp with time zone;
create index order_history on orders(devotee,placed_at);
create index pickup_slots on orders(temple,collection_date,status,pickup);
create table activity(
 seq bigint generated always as identity primary key, temple bigint not null,
 actor varchar(120) not null, action_name varchar(40) not null, detail varchar(600) not null,
 logged timestamp with time zone default current_timestamp);

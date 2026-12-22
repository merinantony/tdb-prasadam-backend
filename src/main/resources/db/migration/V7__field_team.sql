create table team(
 temple bigint references workspaces, member bigint references workspaces,
 duty varchar(20) not null, primary key(temple,member));
alter table journal add actor bigint;
alter table journal add observed timestamp with time zone default current_timestamp;
create index observed_events on journal(temple,kind,subject,observed);

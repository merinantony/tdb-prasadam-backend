create table followup(
 temple bigint, ticket uuid, state varchar(32), note varchar(120),
 primary key(temple,ticket),foreign key(temple,ticket) references journal(temple,ticket));
create table upkeep(
 temple bigint references workspaces, task varchar(120), due date, primary key(temple,task));

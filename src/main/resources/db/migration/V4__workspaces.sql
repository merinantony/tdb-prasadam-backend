create table workspaces (
 id bigint primary key,
 name varchar(100) not null,
 email varchar(254) unique not null,
 password_hash varchar(100) not null
);



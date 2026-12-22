alter table workspaces add staff_name varchar(100);
alter table workspaces add locality varchar(100);
alter table workspaces add temple_key varchar(250);
alter table workspaces add constraint unique_temple unique(temple_key);

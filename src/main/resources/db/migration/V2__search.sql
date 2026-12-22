create index orders_search_0 on orders(temple,placed_at,id);
create index orders_search_1 on orders(temple,phone,placed_at,id);
create index orders_search_2 on orders(temple,collection_date,placed_at,id);
create index orders_search_3 on orders(temple,status,placed_at,id);
create index orders_search_4 on orders(temple,collection_date,status,placed_at,id);

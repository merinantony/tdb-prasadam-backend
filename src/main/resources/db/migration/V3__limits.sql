alter table items add daily_limit integer check(daily_limit>=0);
create index lines_by_item on lines(item_id,order_id);

package temple;

import java.time.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/temples/{temple}")
class Api {
    final JdbcTemplate db;
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    Api(JdbcTemplate db) { this.db = db; }

    record Item(@NotBlank @Size(max=100) String name,
                @Positive @Max(100000000) long pricePaise, @NotNull Boolean active, @PositiveOrZero Integer dailyLimit) {}
    record Line(@Positive long itemId, @Positive @Max(10000) int quantity) {}
    record Order(@NotBlank @Size(max=100) String name,
                 @NotNull @Pattern(regexp="[0-9]{10}") String phone,
                 @NotBlank @Size(max=100) String counter,
                 @NotNull LocalDate collectionDate,
                 @NotEmpty @Size(max=100) List<@NotNull @Valid Line> lines) {}

    @PostMapping("/items")
    Map<String,Object> create(@PathVariable long temple, @Valid @RequestBody Item i) {
        return db.queryForMap("select * from final table(insert into items(temple,name,price_paise,active,daily_limit) values(?,?,?,?,?))",
                temple,i.name,i.pricePaise,i.active,i.dailyLimit);
    }

    @GetMapping("/items")
    List<Map<String,Object>> items(@PathVariable long temple) {
        return db.queryForList("select * from items where temple=? order by id", temple);
    }

    @PutMapping("/items/{id}")
    void update(@PathVariable long temple, @PathVariable long id, @Valid @RequestBody Item i) {
        if (db.update("update items set name=?,price_paise=?,active=?,daily_limit=? where temple=? and id=?",
                i.name,i.pricePaise,i.active,i.dailyLimit,temple,id)==0)
            throw new ResponseStatusException(NOT_FOUND,"Item not found");
    }

    @Transactional
    @PostMapping("/orders")
    Map<String,Object> place(@PathVariable long temple, @Valid @RequestBody Order o) {
        var now = ZonedDateTime.now(IST);
        if (o.collectionDate.isBefore(now.toLocalDate()))
            throw new ResponseStatusException(BAD_REQUEST,"Collection date is in the past");
        UUID id = UUID.randomUUID();
        db.update("insert into orders(id,temple,name,phone,counter,collection_date,placed_at,total_paise) values(?,?,?,?,?,?,?,0)",
                id,temple,o.name,o.phone,o.counter,o.collectionDate,now.toOffsetDateTime());
        long total = 0;
        Set<Long> seen = new HashSet<>();
        // Lock in a consistent order so overlapping carts cannot form a lock cycle.
        for (Line line : o.lines.stream().sorted(Comparator.comparingLong(Line::itemId)).toList()) {
            if (!seen.add(line.itemId))
                throw new ResponseStatusException(BAD_REQUEST,"Duplicate item");
            var rows = db.queryForList("select * from items where temple=? and id=? and active for update",temple,line.itemId);
            if (rows.isEmpty())
                throw new ResponseStatusException(BAD_REQUEST,"Unknown or inactive item");
            Integer limit = (Integer) rows.get(0).get("daily_limit");
            if (limit != null) {
                long used = db.queryForObject("""
                        select coalesce(sum(l.quantity),0) from lines l join orders o on o.id=l.order_id
                        where l.item_id=? and o.collection_date=? and o.status='CONFIRMED'
                        """,Long.class,line.itemId,o.collectionDate);
                if (used + line.quantity > limit)
                    throw new ResponseStatusException(CONFLICT,"Daily limit exceeded");
            }
            long price = (long) rows.get(0).get("price_paise");
            total += price * line.quantity;
            db.update("insert into lines values(?,?,?,?)",id,line.itemId,line.quantity,price);
        }
        db.update("update orders set total_paise=? where id=?",total,id);
        return get(temple,id);
    }

    @GetMapping("/orders/{id}")
    Map<String,Object> get(@PathVariable long temple, @PathVariable UUID id) {
        var rows = db.queryForList("select * from orders where temple=? and id=?",temple,id);
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"Order not found");
        var result = rows.get(0);
        result.put("lines",db.queryForList("select * from lines where order_id=? order by item_id",id));
        return result;
    }

    enum Status { CONFIRMED, CANCELLED }

    @GetMapping("/orders")
    List<Map<String,Object>> search(@PathVariable long temple,
            @RequestParam(required=false) LocalDate collectionDate,
            @RequestParam(required=false) Status status,
            @RequestParam(required=false) String phone,
            @RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="20") int size) {
        if (page < 1 || size < 1 || size > 100)
            throw new ResponseStatusException(BAD_REQUEST,"Use page >= 1 and size 1 to 100");
        String sql = "select * from orders where temple=?";
        List<Object> args = new ArrayList<>();
        args.add(temple);
        if (collectionDate != null) {
            sql += " and collection_date=?";
            args.add(collectionDate);
        }
        if (status != null) {
            sql += " and status=?";
            args.add(status.name());
        }
        if (phone != null) {
            if (!phone.matches("[0-9]{10}"))
                throw new ResponseStatusException(BAD_REQUEST,"Phone must contain ten digits");
            sql += " and phone=?";
            args.add(phone);
        }
        args.add(size);
        args.add((page-1L)*size);
        return db.queryForList(sql+" order by placed_at,id limit ? offset ?",args.toArray());
    }

    @Transactional
    @PostMapping("/orders/{id}/cancel")
    Map<String,Object> cancel(@PathVariable long temple, @PathVariable UUID id) {
        db.queryForList("select id from orders where temple=? and id=? for update",temple,id);
        if(db.queryForObject("select count(*) from parcels where temple=? and order_id=? and stage in ('DISPATCHED','DELIVERED')",Integer.class,temple,id)>0)
            throw new ResponseStatusException(CONFLICT,"Parcel already dispatched");
        db.update("update parcels set stage='CANCELLED' where temple=? and order_id=?",temple,id);
        db.update("update orders set status='CANCELLED' where temple=? and id=?",temple,id);
        return get(temple,id);
    }

    @GetMapping("/collection")
    Map<String,Object> report(@PathVariable long temple, @RequestParam LocalDate date) {
        var items = db.queryForList("""
                select item_id, sum(quantity) as quantity, sum(quantity*price_paise) as total_paise
                from orders o join lines l on l.order_id=o.id
                where temple=? and status='CONFIRMED' and placed_at>=? and placed_at<?
                group by item_id order by item_id
                """,temple,date.atStartOfDay(IST).toOffsetDateTime(),
                date.plusDays(1).atStartOfDay(IST).toOffsetDateTime());
        var total = items.stream().map(row -> new java.math.BigDecimal(row.get("total_paise").toString()))
                .reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add);
        return Map.of("items",items,"total_paise",total);
    }
}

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

    final Portal portal;
    Api(JdbcTemplate db,Portal portal) { this.db = db; this.portal=portal; }

    record Item(@NotBlank @Size(max=100) String name,
                @Positive @Max(100000000) long pricePaise, @NotNull Boolean active, @PositiveOrZero Integer dailyLimit) {}
    record Line(@Positive long itemId, @Positive @Max(10000) int quantity) {}
    record Order(@NotBlank @Size(max=100) String name,
                 @NotNull @Pattern(regexp="[0-9]{10}") String phone,
                 @NotBlank @Size(max=100) String counter,
                 @NotNull LocalDate collectionDate,
                 @NotEmpty @Size(max=100) List<@NotNull @Valid Line> lines,String pickup,String payment) {
        Order(String name,String phone,String counter,LocalDate date,List<Line> lines){
            this(name,phone,counter,date,lines,null,null);
        }
    }

    @Transactional
    @PostMapping("/items")
    Map<String,Object> create(@PathVariable long temple, @Valid @RequestBody Item i) {
        var row=db.queryForMap("select * from final table(insert into items(temple,name,price_paise,active,daily_limit) values(?,?,?,?,?))",
                temple,i.name,i.pricePaise,i.active,i.dailyLimit);
        portal.log(temple,"CREATE",row.toString());
        return row;
    }

    @GetMapping("/items")
    List<Map<String,Object>> items(@PathVariable long temple) {
        return db.queryForList("select * from items where temple=? and not archived order by id", temple);
    }

    @Transactional
    @PutMapping("/items/{id}")
    void update(@PathVariable long temple, @PathVariable long id, @Valid @RequestBody Item i) {
        if (db.update("update items set name=?,price_paise=?,active=?,daily_limit=? where temple=? and id=? and not archived",
                i.name,i.pricePaise,i.active,i.dailyLimit,temple,id)==0)
            throw new ResponseStatusException(NOT_FOUND,"Item not found");
        portal.log(temple,"EDIT",id+" "+i);
    }

    @Transactional
    @PostMapping("/orders")
    Map<String,Object> place(@PathVariable long temple, @Valid @RequestBody Order o) {
        var person=portal.current() instanceof Portal.User u && u.role().equals("DEVOTEE")?u:null;
        // Serialize admission for this temple until both the slot and food lines commit.
        var config=db.queryForMap("select upi from workspaces where id=? for update",temple);
        var now = ZonedDateTime.now(IST);
        if (o.collectionDate.isBefore(now.toLocalDate()))
            throw new ResponseStatusException(BAD_REQUEST,"Collection date is in the past");
        UUID id = UUID.randomUUID();
        var free=availability(temple,o.collectionDate);
        String pickup=o.pickup;
        if(person!=null && pickup==null)throw new ResponseStatusException(BAD_REQUEST,"Select a pickup slot");
        if(pickup==null)pickup=free.entrySet().stream().filter(e->e.getValue()>0).map(Map.Entry::getKey).findFirst().orElse("");
        if(free.getOrDefault(pickup,0)<=0)throw new ResponseStatusException(CONFLICT,"Slot full or unavailable. Select another slot or date.");
        String payment=o.payment==null?"COUNTER":o.payment;
        if(!payment.equals("COUNTER") && !(payment.equals("PREPAY") && person!=null && config.get("upi")!=null))
            throw new ResponseStatusException(BAD_REQUEST,"Choose an available payment method");
        db.update("""
            insert into orders(id,temple,name,phone,counter,collection_date,placed_at,total_paise,devotee,pickup,payment,payee)
            values(?,?,?,?,?,?,?,0,?,?,?,?)
            """,id,temple,person==null?o.name:person.name(),person==null?o.phone:person.phone(),
                o.counter,o.collectionDate,now.toOffsetDateTime(),person==null?null:person.uid(),pickup,payment,
                payment.equals("PREPAY")?config.get("upi"):null);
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
        result.put("lines",db.queryForList("select l.*,i.name as item_name from lines l join items i on i.id=l.item_id where order_id=? order by item_id",id));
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
        var locked=db.queryForList("select * from orders where temple=? and id=? for update",temple,id);
        if(!locked.isEmpty() && locked.get(0).get("collected")!=null)
            throw new ResponseStatusException(CONFLICT,"Already collected");
        if(db.queryForObject("select count(*) from parcels where temple=? and order_id=? and stage in ('DISPATCHED','DELIVERED')",Integer.class,temple,id)>0)
            throw new ResponseStatusException(CONFLICT,"Parcel already dispatched");
        db.update("update parcels set stage='CANCELLED' where temple=? and order_id=?",temple,id);
        db.update("update orders set status='CANCELLED' where temple=? and id=?",temple,id);
        if(!locked.isEmpty() && !"CANCELLED".equals(locked.get(0).get("status")))portal.log(temple,"CANCEL",id.toString());
        return get(temple,id);
    }

    @GetMapping("/collection")
    Map<String,Object> report(@PathVariable long temple, @RequestParam LocalDate date) {
        var items = db.queryForList("""
                select item_id,max(i.name) as item_name, sum(quantity) as quantity, sum(quantity*l.price_paise) as total_paise
                from orders o join lines l on l.order_id=o.id join items i on i.id=l.item_id
                where o.temple=? and status='CONFIRMED' and placed_at>=? and placed_at<?
                group by item_id order by item_id
                """,temple,date.atStartOfDay(IST).toOffsetDateTime(),
                date.plusDays(1).atStartOfDay(IST).toOffsetDateTime());
        var total = items.stream().map(row -> new java.math.BigDecimal(row.get("total_paise").toString()))
                .reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add);
        return Map.of("items",items,"total_paise",total);
    }

    @Transactional
    @DeleteMapping("/items/{id}")
    void remove(@PathVariable long temple,@PathVariable long id){
        if(db.update("update items set archived=true,active=false where temple=? and id=? and not archived",temple,id)!=1)
            throw new ResponseStatusException(NOT_FOUND,"Item not found");
        portal.log(temple,"DELETE","Item "+id);
    }

    Map<String,Integer> availability(long temple,LocalDate date){
        var now=ZonedDateTime.now(IST);
        Map<String,Integer> slots=new LinkedHashMap<>();
        for(int i=12;i<40;i++){
            var time=LocalTime.of(i/2,30*(i%2));
            if(date.atTime(time).isAfter(now.toLocalDateTime()))slots.put(time.toString(),10);
        }
        for(var row:db.queryForList("""
            select pickup,count(*) as used_count from orders where temple=? and collection_date=?
            and status='CONFIRMED' group by pickup
            """,temple,date)){
            slots.computeIfPresent((String)row.get("pickup"),(k,v)->v-((Number)row.get("used_count")).intValue());
        }
        return slots;
    }

    @GetMapping("/slots")
    Map<String,Object> slots(@PathVariable long temple,@RequestParam LocalDate date){
        return Map.of("slots",availability(temple,date),"prepay",
            db.queryForObject("select upi is not null from workspaces where id=?",Boolean.class,temple));
    }

    @GetMapping("/tokens/{token}")
    Map<String,Object> lookup(@PathVariable long temple,@PathVariable long token){
        var rows=db.queryForList("select id from orders where temple=? and token=?",UUID.class,temple,token);
        if(rows.isEmpty())throw new ResponseStatusException(NOT_FOUND,"Unknown token");
        return get(temple,rows.get(0));
    }

    @Transactional
    @PostMapping("/tokens/{token}/{action}")
    Map<String,Object> process(@PathVariable long temple,@PathVariable long token,@PathVariable String action,
                              @RequestParam UUID order){
        var rows=db.queryForList("""
            select * from orders where temple=? and token=? and id=? and status='CONFIRMED'
            and collected is null for update
            """,temple,token,order);
        if(rows.isEmpty())throw new ResponseStatusException(CONFLICT,"Invalid, cancelled or already collected token");
        var row=rows.get(0);
        if(action.equals("pay") && Set.of("COUNTER","REVIEW","UNVERIFIED").contains(row.get("payment"))){
            db.update("update orders set payment='PAID' where id=?",order);
        }else if(action.equals("collect") && "PAID".equals(row.get("payment"))){
            if(!LocalDate.now(IST).equals(((java.sql.Date)row.get("collection_date")).toLocalDate()))
                throw new ResponseStatusException(CONFLICT,"Not the booked collection date");
            if(db.queryForObject("select count(*) from parcels where order_id=?",Integer.class,order)>0)
                throw new ResponseStatusException(CONFLICT,"Postal order");
            db.update("update orders set collected=current_timestamp where id=?",order);
        }else throw new ResponseStatusException(CONFLICT,"Check payment status first");
        portal.log(temple,action,order+" token "+token);
        return get(temple,order);
    }
}

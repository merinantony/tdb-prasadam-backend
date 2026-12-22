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
                @Positive @Max(100000000) long pricePaise, @NotNull Boolean active) {}
    record Line(@Positive long itemId, @Positive @Max(10000) int quantity) {}
    record Order(@NotBlank @Size(max=100) String name,
                 @NotNull @Pattern(regexp="[0-9]{10}") String phone,
                 @NotBlank @Size(max=100) String counter,
                 @NotNull LocalDate collectionDate,
                 @NotEmpty @Size(max=100) List<@NotNull @Valid Line> lines) {}

    @PostMapping("/items")
    Map<String,Object> create(@PathVariable long temple, @Valid @RequestBody Item i) {
        return db.queryForMap("select * from final table(insert into items(temple,name,price_paise,active) values(?,?,?,?))",
                temple,i.name,i.pricePaise,i.active);
    }

    @GetMapping("/items")
    List<Map<String,Object>> items(@PathVariable long temple) {
        return db.queryForList("select * from items where temple=? order by id", temple);
    }

    @PutMapping("/items/{id}")
    void update(@PathVariable long temple, @PathVariable long id, @Valid @RequestBody Item i) {
        if (db.update("update items set name=?,price_paise=?,active=? where temple=? and id=?",
                i.name,i.pricePaise,i.active,temple,id)==0)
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
        for (Line line : o.lines) {
            if (!seen.add(line.itemId))
                throw new ResponseStatusException(BAD_REQUEST,"Duplicate item");
            var rows = db.queryForList("select * from items where temple=? and id=? and active",temple,line.itemId);
            if (rows.isEmpty())
                throw new ResponseStatusException(BAD_REQUEST,"Unknown or inactive item");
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
}

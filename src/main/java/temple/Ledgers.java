package temple;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/management")
class Ledgers {
    final Portal portal;
    final JdbcTemplate db;
    Ledgers(Portal portal,JdbcTemplate db){this.portal=portal;this.db=db;}

    private Long scope(Long temple){
        var current=portal.current();
        if(current instanceof Portal.User u && u.role().equals("SUPER"))return temple;
        if(current instanceof Workspace.Account a && (temple==null || temple==a.id()))return a.id();
        throw new ResponseStatusException(FORBIDDEN,"Administrator access required");
    }

    @GetMapping
    Map<String,Object> summary(@RequestParam(required=false) Long temple){
        Long id=scope(temple);
        Long permitted=scope(null);
        return Map.of("temples",db.queryForList("select id,name,locality,listed,upi from workspaces where (? is null or id=?) order by name",permitted,permitted),
            "totals",db.queryForList("""
                select status,payment,count(*) as bookings,sum(total_paise) as amount,
                count(collected) as collected from orders where (? is null or temple=?) group by status,payment
                """,id,id),
            "foods",db.queryForList("""
                select i.name,sum(l.quantity) as units from lines l join orders o on o.id=l.order_id
                join items i on l.item_id=i.id where o.status='CONFIRMED' and (? is null or o.temple=?)
                group by i.name order by units desc
                """,id,id),
            "ledgers",new TreeSet<>(sources.keySet()));
    }

    @PostMapping("/listing/{temple}")
    void listing(@PathVariable long temple,@RequestParam boolean listed){
        scope(temple);
        if(db.update("update workspaces set listed=? where id=?",listed,temple)!=1)
            throw new ResponseStatusException(NOT_FOUND,"Temple not found");
        portal.log(temple,"LISTING",String.valueOf(listed));
    }

    record Source(String sql,String key){}
    private static final Map<String,Source> sources=Map.ofEntries(
        Map.entry("Bookings",new Source("select * from orders","placed_at desc,id")),
        Map.entry("Payments",new Source("select temple,id,token,total_paise,payment,payment_ref,payee,status,placed_at from orders","placed_at desc,id")),
        Map.entry("Offerings",new Source("select * from items","id desc")),
        Map.entry("OrderLines",new Source("select o.temple,l.* from lines l join orders o on o.id=l.order_id","order_id,item_id")),
        Map.entry("Activity",new Source("select * from activity","seq desc")),
        Map.entry("Journal",new Source("select temple,seq,kind,ticket,subject,details,actor,observed,logged from journal","seq desc")),
        Map.entry("Lots",new Source("select * from lots","expiry,id")),
        Map.entry("Production",new Source("select * from issues","batch,lot")),
        Map.entry("Postal",new Source("select * from parcels","order_id")),
        Map.entry("Vendors",new Source("select * from vendors","id")),
        Map.entry("Rates",new Source("select * from rates","temple,zone,sku")),
        Map.entry("Forecast",new Source("select * from demand","for_day desc,temple,material")),
        Map.entry("Maintenance",new Source("select * from upkeep","due,temple,task")),
        Map.entry("Cases",new Source("select * from followup","temple,ticket")),
        Map.entry("Team",new Source("select * from team","temple,member")),
        Map.entry("Staff",new Source("select staff_temple as temple,id,full_name,email,phone from people where staff_temple is not null","id")),
        Map.entry("Admins",new Source("select id as temple,staff_name,email,name,locality from workspaces","temple")),
        Map.entry("Devotees",new Source("select distinct o.temple,p.id,p.full_name,p.email,p.phone from people p join orders o on o.devotee=p.id","temple,id")));

    @GetMapping("/{name}")
    List<Map<String,Object>> ledger(@PathVariable String name,@RequestParam(required=false) Long temple,
                                    @RequestParam(defaultValue="1") int page){
        Long id=scope(temple);
        var src=sources.get(name);
        if(src==null || page<1)throw new ResponseStatusException(BAD_REQUEST,"Unknown ledger or page");
        if(id==null && name.equals("Devotees"))
            return db.queryForList("select id,full_name,email,phone from people where staff_temple is null order by id limit 25 offset ?",25L*(page-1));
        return db.queryForList("select * from ("+src.sql+") records where (? is null or temple=?) order by "+
                src.key+" limit 25 offset ?",id,id,25L*(page-1));
    }
}

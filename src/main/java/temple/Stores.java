package temple;

import java.util.*;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import static temple.Operations.*;

@Service
class Stores {
    final JdbcTemplate db;
    Stores(JdbcTemplate db){ this.db=db; }

    void receive(long t, Map<String,String> m) {
        String category=choice(m,"warehouse","FOOD","CHEMICAL");
        long grams=number(m,"grams",1);
        db.update("insert into lots values(?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),t,
            material(m),text(m,"supplier"),category,LocalDate.parse(text(m,"expiry")),grams,grams,"PENDING");
    }

    String material(Map<String,String> m) {
        return text(m,"material").toLowerCase(Locale.ROOT);
    }

    void inspect(long t,Map<String,String> m) {
        require(db.update("update lots set quality=? where temple=? and id=? and quality='PENDING'",
            choice(m,"quality","APPROVED","FAILED"),t,UUID.fromString(text(m,"lot")))==1,"No pending lot");
    }

    void issue(long t,Map<String,String> m) {
        String batch=text(m,"batch"), product=text(m,"product");
        long needed=number(m,"grams",1);
        require(db.queryForObject("select count(*) from issues where temple=? and batch=? and product<>?",
            Integer.class,t,batch,product)==0,"Batch belongs to another product");
        var stock=db.queryForList("""
            select id,remaining from lots where temple=? and material=? and warehouse='FOOD'
            and quality='APPROVED' and expiry>=? and remaining>0 order by expiry,id for update
            """,t,material(m),LocalDate.now(Api.IST));
        for(var lot:stock) {
            long take=Math.min(needed,(long)lot.get("remaining"));
            db.update("update lots set remaining=remaining-? where id=?",take,lot.get("id"));
            db.update("insert into issues values(?,?,?,?,?)",t,batch,lot.get("id"),take,product);
            needed-=take;
            if(needed==0) return;
        }
        require(false,"Insufficient approved food stock");
    }

    void demand(long t,Map<String,String> m) {
        LocalDate date=LocalDate.parse(text(m,"date"));
        db.update("merge into demand key(temple,material,for_day) values(?,?,?,?,?)",
            t,material(m),date,number(m,"visitors",1),date.isBefore(LocalDate.now(Api.IST))?number(m,"used",0):null);
    }

    List<Map<String,Object>> forecast(long t){
        var now=LocalDate.now(Api.IST);
        return db.queryForList("""
            select d.material,d.for_day,d.visitors,
            ceil(d.visitors*h.ratio*1.1) as needed,
            coalesce((select sum(l.remaining) from lots l where l.temple=d.temple and l.material=d.material
            and warehouse='FOOD' and quality='APPROVED' and expiry>=d.for_day),0) as available
            from demand d left join (select material,avg(1.0*used_grams/visitors) ratio from demand
            where temple=? and for_day>=? and for_day<? group by material) h on d.material=h.material
            where d.temple=? and d.for_day between ? and ? order by d.material,d.for_day
            """,t,now.minusDays(7),now,t,now.plusDays(1),now.plusDays(2));
    }
}

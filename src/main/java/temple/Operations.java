package temple;

import java.util.*;
import java.time.*;
import java.io.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.DuplicateKeyException;
import static org.springframework.http.HttpStatus.*;

@RestController
class Operations {
    final JdbcTemplate db;
    final Stores stores;
    @org.springframework.beans.factory.annotation.Autowired
    jakarta.servlet.http.HttpServletRequest request;

    long actor(){
        var session=request.getSession(false);
        if(session!=null && session.getAttribute("account") instanceof Workspace.Account a)return a.id();
        throw new ResponseStatusException(FORBIDDEN,"Sign in required");
    }

    List<Map<String,Object>> zones(long temple){
        return db.queryForList("""
            select subject,details,logged from (
                select subject,details,logged,row_number() over(partition by subject order by observed desc,seq desc) as rn
                from journal where temple=? and kind='QUEUE'
            ) where rn=1
            """,temple);
    }
    Operations(JdbcTemplate db,Stores stores){this.db=db;this.stores=stores;}

    static void require(boolean check,String msg){
        if(!check) throw new ResponseStatusException(BAD_REQUEST,msg);
    }
    static String text(Map<String,String> m,String key){
        String v=m.get(key);
        require(v!=null && !v.isBlank() && v.length()<=120,"Invalid "+key);
        return v.strip();
    }
    static String choice(Map<String,String> m,String key,String... options){
        String value=text(m,key);
        require(Arrays.asList(options).contains(value),"Invalid "+key);
        return value;
    }
    static long number(Map<String,String> m,String key,long min){
        long n=Long.parseLong(text(m,key));
        require(n>=min && n<=1000000000L,"Invalid "+key);
        return n;
    }

    @ExceptionHandler({IllegalArgumentException.class,java.time.DateTimeException.class})
    @ResponseStatus(BAD_REQUEST)
    Map<String,String> invalid(){return Map.of("error","Check identifiers, dates and numeric fields");}

    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(CONFLICT)
    Map<String,String> duplicate(){return Map.of("error","Duplicate record or tracking ID");}

    @GetMapping("/temples/{temple}/ops")
    Map<String,Object> overview(@PathVariable long temple) {
        return Map.of(
            "vendors",db.queryForList("select * from vendors where temple=? order by name",temple),
            "rates",db.queryForList("select * from rates where temple=? order by zone,sku",temple),
            "lots",db.queryForList("select * from lots where temple=? order by expiry",temple),
            "issues",db.queryForList("select * from issues where temple=?",temple),
            "forecast",stores.forecast(temple),
            "parcels",db.queryForList("select * from parcels where temple=?",temple),
            "log",db.queryForList("""
                select ticket,kind,subject,details,actor,logged,photo is not null as proof
                from journal where temple=? order by seq desc limit 150
                """,temple),
            "casework",Map.of("upkeep",db.queryForList("select task,due from upkeep where temple=? order by due",temple),
                "cases",db.queryForList("""
                    select j.ticket,j.kind,j.details,j.subject,coalesce(f.state,'OPEN') as state,f.note
                    from journal j left join followup f on f.ticket=j.ticket and f.temple=j.temple
                    where j.temple=? and j.kind in ('GRIEVANCE','INSPECTION') and coalesce(f.state,'OPEN')<>'CLOSED'
                    order by j.seq desc
                    """,temple)),
            "team",db.queryForList("select member,duty,staff_name,name,locality from team join workspaces on member=id where temple=?",temple),
            "zones",zones(temple));
    }

    @GetMapping(value="/temples/{temple}/proof/{ticket}",produces="image/jpeg")
    byte[] photo(@PathVariable long temple,@PathVariable UUID ticket){
        var images=db.queryForList("select photo from journal where temple=? and ticket=? and photo is not null",
                byte[].class,temple,ticket);
        if(images.isEmpty())throw new ResponseStatusException(NOT_FOUND,"No proof");
        return images.get(0);
    }

    @GetMapping(value="/code",produces="image/png")
    byte[] code(@RequestParam UUID id,@RequestParam boolean parcel,jakarta.servlet.http.HttpServletRequest request) throws Exception {
        String url=org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath()
            .path("/ops.html").queryParam(parcel?"parcel":"stall",id).toUriString();
        var matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(url,com.google.zxing.BarcodeFormat.QR_CODE,256,256);
        var out=new ByteArrayOutputStream();
        com.google.zxing.client.j2se.MatrixToImageWriter.writeToStream(matrix,"PNG",out);
        return out.toByteArray();
    }

    Map<String,Object> vendor(UUID id){
        var rows=db.queryForList("select * from vendors where id=?",id);
        if(rows.isEmpty())throw new ResponseStatusException(NOT_FOUND,"Stall not found");
        return rows.get(0);
    }

    @GetMapping("/stalls/{id}")
    Map<String,Object> card(@PathVariable UUID id){
        var v=vendor(id);
        var scores=db.queryForList("""
            select details from journal where temple=? and kind='INSPECTION' and subject=? and observed>=?
            order by observed desc,seq desc limit 1
            """,String.class,v.get("temple"),id.toString(),Instant.now().minus(Duration.ofDays(30)));
        return Map.of("name",v.get("name"),"zone",v.get("zone"),"licence",v.get("licence"),
            "rating",scores.isEmpty()?"Unrated":scores.get(0).split(" ")[0],
            "rates",db.queryForList("select sku,paise,grams from rates where temple=? and zone=? order by sku",
                    v.get("temple"),v.get("zone")));
    }

    String charge(long t,String zone,Map<String,String> m){
        var rates=db.queryForList("select * from rates where temple=? and zone=? and sku=?",t,zone,text(m,"sku"));
        require(!rates.isEmpty(),"Unknown rate");
        var r=rates.get(0);
        long paid=number(m,"paise",0), grams=number(m,"grams",0);
        return (paid!=(long)r.get("paise") || grams<(long)r.get("grams")?"EXCEPTION ":"MATCH ")
                +text(m,"sku")+" paid "+paid+" paise / "+grams+" g, listed "+r.get("paise")+" paise / "+r.get("grams")+" g";
    }

    @Transactional
    @PostMapping("/stalls/{id}")
    Map<String,Object> grievance(@PathVariable UUID id,@RequestBody Map<String,String> m){
        var v=vendor(id);
        long t=(long)v.get("temple");
        String zone=(String)v.get("zone");
        return recordEvent(t,UUID.randomUUID(),"GRIEVANCE",id.toString(),zone+" squad | "+charge(t,zone,m),m);
    }

    Map<String,Object> recordEvent(long t,UUID ticket,String kind,String subject,String details,Map<String,String> m){
        byte[] photo=null;
        if(m.containsKey("photo")){
            require(m.get("photo").length()<=1400000,"Image too large");
            photo=Base64.getDecoder().decode(m.get("photo"));
            require(photo.length>3 && photo[0]==-1 && photo[1]==-40 && photo[2]==-1,"JPEG required");
        }
        if(m.containsKey("gps")) details+=" | GPS "+text(m,"gps");
        Instant observed=Set.of("QUEUE","INSPECTION").contains(kind)?Instant.parse(text(m,"observed")):Instant.now();
        require(!observed.isAfter(Instant.now().plusSeconds(300)),"Device clock ahead");
        db.update("insert into journal(temple,ticket,kind,subject,details,photo,actor,observed) values(?,?,?,?,?,?,?,?)",
                t,ticket,kind,subject,details,photo,kind.equals("GRIEVANCE")?null:actor(),observed);
        return Map.of("ticket",ticket,"details",details);
    }

    @Transactional
    @PostMapping("/temples/{temple}/ops/{kind}")
    Map<String,Object> submit(@PathVariable long temple,@PathVariable String kind,@RequestBody Map<String,String> m){
        long t=temple;
        UUID ticket=UUID.fromString(text(m,"ticket"));
        // Serialize writes per workspace, including offline retries.
        db.queryForObject("select id from workspaces where id=? for update",Long.class,t);
        var prior=db.queryForList("select details from journal where temple=? and ticket=? and actor=? and kind=?",String.class,t,ticket,actor(),kind);
        if(!prior.isEmpty())return Map.of("ticket",ticket,"details",prior.get(0));
        String subject=kind, details="";
        switch(kind){
            case "TEAM" -> {
                subject=text(m,"member");
                long member=Long.parseLong(subject);
                require(member!=t && db.queryForObject("select count(*) from workspaces where id=?",Integer.class,member)==1,"Unknown staff account");
                details=choice(m,"duty","INSPECTOR","VOLUNTEER","REVOKE");
                if(details.equals("REVOKE"))db.update("delete from team where temple=? and member=?",t,member);
                else db.update("merge into team key(temple,member) values(?,?,?)",t,member,details);
            }
            case "VENDOR" -> {
                subject=text(m,"name");
                details=text(m,"zone");
                db.update("insert into vendors values(?,?,?,?,?)",ticket,t,details,subject,text(m,"licence"));
            }
            case "RATE" -> {
                subject=text(m,"zone");
                details=text(m,"sku")+" "+number(m,"paise",1)+" paise "+number(m,"grams",1)+" g";
                db.update("merge into rates key(temple,zone,sku) values(?,?,?,?,?)",t,subject,text(m,"sku"),
                        number(m,"paise",1),number(m,"grams",1));
            }
            case "BILL","OPEN","INSPECTION" -> {
                UUID id=UUID.fromString(text(m,"vendor"));
                var v=vendor(id);
                require(v.get("temple").equals(t),"Unknown vendor");
                subject=id.toString();
                String zone=(String)v.get("zone");
                if(kind.equals("BILL")){
                    require(db.queryForObject("select count(*) from journal where temple=? and subject=? and kind='OPEN' and logged>=?",
                        Integer.class,t,subject,LocalDate.now(Api.IST).atStartOfDay(Api.IST).toOffsetDateTime())>0,"Complete today's hygiene checklist");
                    details=charge(t,zone,m);
                }else{
                    require(m.containsKey("photo"),"Photo required");
                    if(kind.equals("OPEN")){
                        text(m,"gps");
                        for(String k:List.of("prep","storage","clothing","waste"))choice(m,k,"on");
                        details="Prep, storage, protective clothing and waste checks passed";
                    }else{
                        String grade=choice(m,"grade","Green","Amber","Red");
                        long violations=db.queryForObject("select count(*) from journal where temple=? and subject=? and kind='INSPECTION' and details not like 'Green %'",Long.class,t,subject);
                        details=grade+" "+text(m,"note")+" | Proposed fine "+number(m,"fine",0)+" paise"
                            +(!grade.equals("Green") && violations>0?" | REPEAT: licence review":"");
                    }
                    details+=" | "+text(m,"officer")+" | observed "+Instant.parse(text(m,"observed"));
                }
            }
            case "QUEUE" -> {
                subject=text(m,"zone");
                details=choice(m,"alert","Water low","Snack stock low","Crowd surge","Runner sent","Resolved")
                    +" | "+text(m,"officer")+" | "+Instant.parse(text(m,"observed"));
            }
            case "FOLLOWUP" -> {
                UUID ref=UUID.fromString(text(m,"reference"));
                require(db.queryForObject("select count(*) from journal where temple=? and ticket=? and kind in ('GRIEVANCE','INSPECTION')",
                    Integer.class,t,ref)==1,"Unknown ticket");
                subject=ref.toString();
                String state=choice(m,"state","ASSIGNED","NOTICE DRAFTED","UNDER REVIEW","CLOSED");
                details=state+" | "+text(m,"note");
                db.update("merge into followup key(temple,ticket) values(?,?,?,?)",t,ref,state,text(m,"note"));
            }
            case "MAINTENANCE" -> {
                require(m.containsKey("photo"),"Photo required");
                subject=text(m,"task");
                require(number(m,"days",1)<=365,"Interval exceeds one year");
                db.update("merge into upkeep key(temple,task) values(?,?,?)",t,subject,LocalDate.now(Api.IST).plusDays(number(m,"days",1)));
                details="Next due "+LocalDate.now(Api.IST).plusDays(number(m,"days",1))+" | "+text(m,"officer");
            }
            case "LOT" -> {stores.receive(t,m); subject=text(m,"material");details=text(m,"supplier");}
            case "LAB" -> {stores.inspect(t,m); subject=text(m,"lot");details=text(m,"quality");}
            case "ISSUE" -> {stores.issue(t,m);subject=text(m,"batch");details=text(m,"material")+" "+text(m,"grams")+" g";}
            case "DEMAND" -> {stores.demand(t,m);subject=text(m,"material");details=text(m,"date");}
            case "POST" -> {
                subject=text(m,"order");
                details=advance(t,UUID.fromString(subject),m);
            }
            default -> throw new ResponseStatusException(BAD_REQUEST,"Unknown operation");
        }
        return recordEvent(t,ticket,kind,subject,details,m);
    }

    String advance(long t,UUID order,Map<String,String> m){
        var status=db.queryForList("select status from orders where temple=? and id=? and collected is null for update",String.class,t,order);
        require(status.equals(List.of("CONFIRMED")),"Confirmed order required");
        String next=choice(m,"stage","BOOKED","PACKED","DISPATCHED","DELIVERED");
        if(next.equals("BOOKED"))db.update("insert into parcels values(?,?,?,null)",order,t,next);
        else {
            String previous=switch(next){case "PACKED"->"BOOKED";case "DISPATCHED"->"PACKED";default->"DISPATCHED";};
            String tracking=next.equals("DISPATCHED")?text(m,"tracking").toUpperCase(Locale.ROOT):null;
            require(db.update("update parcels set stage=?,tracking=coalesce(?,tracking) where order_id=? and temple=? and stage=?",
                next,tracking,order,t,previous)==1,"Already processed or wrong sequence");
        }
        return next;
    }
}

package temple;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties="spring.datasource.url=jdbc:h2:mem:test;DATABASE_TO_LOWER=TRUE")
class ApiTest {
    @Autowired TestRestTemplate http;
    String base;
    @org.junit.jupiter.api.BeforeEach void register() {
        http.getRestTemplate().setInterceptors(List.of((request,body,next)->{
            request.getHeaders().set("X-Prasadam","1");
            return next.execute(request,body);
        }));
        var response=http.postForEntity("/session",Map.of("name","Test","staffName","Anu","locality",UUID.randomUUID().toString(),"email",UUID.randomUUID()+"@example.com","password","sample-password"),Map.class);
        base="/temples/"+response.getBody().get("id")+"/";
        String cookie=response.getHeaders().getFirst("Set-Cookie").split(";")[0];
        http.getRestTemplate().setInterceptors(List.of((request,body,next)->{
            request.getHeaders().set("Cookie",cookie);
            request.getHeaders().set("X-Prasadam","1");
            return next.execute(request,body);
        }));
    }

    @Test void isolated() {
        String other=base;
        register();
        assertEquals(403,http.getForEntity(other+"orders",Map.class).getStatusCode().value());
        assertEquals(200,http.getForEntity(other+"items",List.class).getStatusCode().value());
    }
    LocalDate date = LocalDate.now(Api.IST).plusDays(1);

    int item(String name, int price, boolean active) {
        return (int)http.postForObject(base+"items",new Api.Item(name,price,active,null),Map.class).get("id");
    }

    Api.Order order(Api.Line... lines) {
        return new Api.Order("Anu","9876543210","Pamba",date,List.of(lines));
    }

    @Test void malformedOrder() {
        var headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var body = new org.springframework.http.HttpEntity<>("{", headers);
        var response = http.postForEntity(base+"orders",body,Map.class);
        assertEquals(400,response.getStatusCode().value());
        assertEquals(Set.of("error"),response.getBody().keySet());
    }

    @Test void pricesAndAvailability() {
        int a=item("Aravana",10000,true), b=item("Appam",5000,true);
        var result=http.postForObject(base+"orders",order(new Api.Line(a,2),new Api.Line(b,1)),Map.class);
        assertEquals(25000,result.get("total_paise"));
        assertEquals(result,http.getForObject(base+"orders/"+result.get("id"),Map.class));
        var bad=http.postForEntity(base+"orders",order(new Api.Line(item("Closed",100,false),1)),Map.class);
        assertEquals(400,bad.getStatusCode().value());
        assertTrue(bad.getBody().containsKey("error"));
    }

    @Test void searchPages() {
        var request=order(new Api.Line(item("Rice",101,true),1));
        Set<Object> expected=new HashSet<>();
        for(int i=0;i<4;i++)
            expected.add(http.postForObject(base+"orders",request,Map.class).get("id"));
        http.postForObject(base+"orders",new Api.Order("Sam","1111111111","East",date,request.lines()),Map.class);
        for(int page=1;page<=2;page++) {
            var rows=http.getForObject(base+"orders?phone=9876543210&status=CONFIRMED&collectionDate="+date+"&size=2&page="+page,Map[].class);
            assertEquals(2,rows.length);
            for(var row:rows) assertTrue(expected.remove(row.get("id")));
        }
        assertTrue(expected.isEmpty());
    }

    int limited() {
        return (int)http.postForObject(base+"items",new Api.Item("Appam",105,true,5),Map.class).get("id");
    }

    int place(int id,int qty) {
        return http.postForEntity(base+"orders",order(new Api.Line(id,qty)),Map.class).getStatusCode().value();
    }

    @Test void boundary() {
        int id=limited();
        assertEquals(200,place(id,4));
        assertEquals(409,place(id,2));
        assertEquals(200,place(id,1));
    }

    @Test void simultaneous() throws Exception {
        int id=limited();
        var pool=Executors.newFixedThreadPool(20);
        var gate=new CyclicBarrier(20);
        try {
            List<Future<Integer>> results=new ArrayList<>();
            for(int i=0;i<20;i++) results.add(pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                return place(id,1);
            }));
            int accepted=0;
            for(var result:results) {
                int code=result.get(30,TimeUnit.SECONDS);
                if(code==200) accepted++;
                else assertEquals(409,code);
            }
            assertEquals(5,accepted);
        } finally {
            pool.shutdownNow();
        }
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate db;

    @Test void cancelAndReconcile() {
        int id=limited();
        var first=http.postForObject(base+"orders",order(new Api.Line(id,5)),Map.class);
        String cancel=base+"orders/"+first.get("id")+"/cancel";
        for(int i=0;i<2;i++)
            assertEquals("CANCELLED",http.postForObject(cancel,null,Map.class).get("status"));
        assertEquals(0,http.getForObject(base+"collection?date="+LocalDate.now(Api.IST),Map.class).get("total_paise"));
        var second=http.postForObject(base+"orders",order(new Api.Line(id,5),
                new Api.Line(item("Rice",123,true),2)),Map.class);
        db.update("update orders set placed_at=? where id=?",
                java.time.OffsetDateTime.parse("2026-01-01T18:45:00Z"),second.get("id"));
        var report=http.getForObject(base+"collection?date=2026-01-02",Map.class);
        assertEquals(771,report.get("total_paise"));
        var rows=(List<?>)report.get("items");
        assertEquals(2,rows.size());
        assertEquals(5,((Map<?,?>)rows.get(0)).get("quantity"));
        assertEquals(771,rows.stream().mapToInt(r->(int)((Map<?,?>)r).get("total_paise")).sum());
        assertEquals(0,http.getForObject(base+"collection?date=2026-01-01",Map.class).get("total_paise"));
    }

    @Test void searchIndexes() {
        for (String filter : List.of("phone='9876543210'", "status='CONFIRMED'",
                "collection_date=date '2030-01-01'")) {
            String plan=db.queryForObject("explain select * from orders where temple=1 and "+
                    filter+" order by placed_at,id limit 20",String.class);
            assertTrue(plan.toLowerCase(Locale.ROOT).contains("orders_search_"),plan);
        }
    }

    Map op(String kind,int status,String... args){
        var fields=new HashMap<String,String>();
        fields.put("ticket",UUID.randomUUID().toString());
        for(int i=0;i<args.length;i+=2) fields.put(args[i],args[i+1]);
        var result=http.postForEntity(base+"ops/"+kind,fields,Map.class);
        assertEquals(status,result.getStatusCode().value(),String.valueOf(result.getBody()));
        return result.getBody();
    }

    List<Map<String,Object>> rows(String key){
        return (List<Map<String,Object>>)http.getForObject(base+"ops",Map.class).get(key);
    }

    @Test void dispatch(){
        var o=http.postForObject(base+"orders",order(new Api.Line(item("Appam",101,true),1)),Map.class);
        String id=(String)o.get("id");
        op("POST",200,"order",id,"stage","BOOKED");
        op("POST",400,"order",id,"stage","DISPATCHED","tracking","AA001");
        op("POST",200,"order",id,"stage","PACKED");
        op("POST",400,"order",id,"stage","DISPATCHED");
        op("POST",200,"order",id,"stage","DISPATCHED","tracking","AA001");
        op("POST",400,"order",id,"stage","DISPATCHED","tracking","AA001");
        assertEquals(409,http.postForEntity(base+"orders/"+id+"/cancel",null,Map.class).getStatusCode().value());
        op("POST",200,"order",id,"stage","DELIVERED");
    }

    @Test void stock(){
        for(int i=0;i<3;i++)
            op("LOT",200,"material","Rice","supplier","mill","grams","100","warehouse",i==2?"CHEMICAL":"FOOD",
                "expiry",date.plusDays(i).toString());
        op("ISSUE",400,"material","rice","batch","A","product","Appam","grams","1");
        for(var row:rows("lots"))op("LAB",200,"lot",row.get("id").toString(),"quality","APPROVED");
        op("ISSUE",400,"material","rice","batch","A","product","Appam","grams","201");
        assertTrue(rows("issues").isEmpty());
        op("ISSUE",200,"material","rice","batch","A","product","Appam","grams","150");
        assertEquals(List.of(0,50,100),rows("lots").stream().map(r->r.get("remaining")).toList());
        op("DEMAND",200,"material","rice","date",date.minusDays(2).toString(),"visitors","10","used","100");
        op("DEMAND",200,"material","rice","date",date.toString(),"visitors","20");
        assertEquals(220,((Number)rows("forecast").get(0).get("needed")).intValue());
    }

    @Test void rateCard(){
        var vendor=op("VENDOR",200,"zone","Pamba","name","Test","licence","123");
        String id=vendor.get("ticket").toString();
        op("RATE",200,"zone","Pamba","sku","Meal","paise","5000","grams","300");
        assertEquals("Unrated",http.getForObject("/stalls/"+id,Map.class).get("rating"));
        var ticket=http.postForObject("/stalls/"+id,Map.of("sku","Meal","paise","6000","grams","200"),Map.class);
        assertTrue(ticket.get("details").toString().contains("EXCEPTION"));
        op("FOLLOWUP",200,"reference",ticket.get("ticket").toString(),"state","CLOSED","note","Test resolution");
        op("BILL",400,"vendor",id,"sku","Meal","paise","5000","grams","300");
        String first=base;
        register();
        assertEquals(403,http.getForEntity(first+"ops",Map.class).getStatusCode().value());
        assertTrue(rows("log").isEmpty());
    }

    @Test void offlineRetry(){
        String id=UUID.randomUUID().toString();
        for(int i=0;i<2;i++)op("QUEUE",200,"ticket",id,"zone","P1","alert","Water low",
            "observed",java.time.Instant.now().toString(),"officer","Test");
        assertEquals(1,rows("log").size());
        assertEquals(1,rows("zones").size());
    }
    @Test void delegatedAccess() {
        var staff=http.getRestTemplate().getInterceptors().get(0);
        String member=base.split("/")[2];
        register();
        var owner=http.getRestTemplate().getInterceptors().get(0);
        String path=base.replace("/temples/","/field/")+"ops";
        op("TEAM",200,"duty","VOLUNTEER","member",member);
        http.getRestTemplate().setInterceptors(List.of(staff));
        assertEquals(200,http.getForEntity(path,Map.class).getStatusCode().value());
        assertEquals(403,http.getForEntity(base+"ops",Map.class).getStatusCode().value());
        assertEquals(403,http.postForEntity(path+"/LAB",Map.of(),Map.class).getStatusCode().value());
        http.getRestTemplate().setInterceptors(List.of(owner));
        op("TEAM",200,"duty","REVOKE","member",member);
        http.getRestTemplate().setInterceptors(List.of(staff));
        assertEquals(403,http.getForEntity(path,Map.class).getStatusCode().value());
    }
    @Test void oneStaffPerTemple(){
        var form=new HashMap<>(Map.of("name","Hill Temple","locality","North","staffName","Anu",
                "email","north@example.org","password","test-password"));
        var first=http.postForEntity("/registrations",form,Map.class);
        assertEquals(200,first.getStatusCode().value());
        assertFalse(first.getBody().containsKey("staffName"));
        form.put("email","south@example.org");
        form.put("name","  hill   TEMPLE ");
        form.put("locality","NORTH");
        assertEquals(409,http.postForEntity("/registrations",form,Map.class).getStatusCode().value());
        form.put("locality","South");
        var second=http.postForEntity("/registrations",form,Map.class);
        assertEquals(200,second.getStatusCode().value());
        assertNotEquals(first.getBody().get("id"),second.getBody().get("id"));
        assertEquals(base,"/temples/"+http.getForObject("/session",Map.class).get("id")+"/");
        db.update("update workspaces set staff_name=null,locality=null,temple_key=null where id=?",Long.parseLong(base.split("/")[2]));
        var profile=Map.of("staffName","Anu","locality","West");
        assertEquals(200,http.postForEntity("/profile",profile,Map.class).getStatusCode().value());
        assertEquals(409,http.postForEntity("/profile",profile,Map.class).getStatusCode().value());
    }
    @Test void tenPerSlot() throws Exception {
        int id=item("Rice",100,true);
        var pool=Executors.newFixedThreadPool(20);
        var gate=new CyclicBarrier(20);
        try {
            List<Future<Integer>> results=new ArrayList<>();
            for(int i=0;i<20;i++)results.add(pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                return http.postForEntity(base+"orders",new Api.Order("Test","9999999999","A",date,
                    List.of(new Api.Line(id,1)),"09:00","COUNTER"),Map.class).getStatusCode().value();
            }));
            int accepted=0;
            for(var future:results){
                int status=future.get(30,TimeUnit.SECONDS);
                if(status==200)accepted++;
                else assertEquals(409,status);
            }
            assertEquals(10,accepted);
            var slots=(Map<?,?>)http.getForObject(base+"slots?date="+date,Map.class).get("slots");
            assertEquals(0,slots.get("09:00"));
            assertEquals(10,slots.get("09:30"));
            var rows=http.getForObject(base+"orders",Map[].class);
            assertEquals(10,Arrays.stream(rows).map(r->r.get("token")).distinct().count());
            http.postForObject(base+"orders/"+rows[0].get("id")+"/cancel",null,Map.class);
            assertEquals(1,((Map<?,?>)http.getForObject(base+"slots?date="+date,Map.class).get("slots")).get("09:00"));
        }finally{pool.shutdownNow();}
    }

    @Test void ledgerScope(){
        String other=base.split("/")[2];
        register();
        assertEquals(403,http.getForEntity("/management?temple="+other,Map.class).getStatusCode().value());
        var r=http.getForObject("/management",Map.class);
        for(var name:(List<?>)r.get("ledgers"))
            assertEquals(200,http.getForEntity("/management/"+name,Object.class).getStatusCode().value(),name.toString());
    }

    @Test void collectionIsSingleUse(){
        int id=item("Rice",100,true);
        var o=http.postForObject(base+"orders",order(new Api.Line(id,1)),Map.class);
        db.update("update orders set collection_date=? where id=?",LocalDate.now(Api.IST),o.get("id"));
        String path=base+"tokens/"+o.get("token")+"/";
        String suffix="?order="+o.get("id");
        assertEquals(409,http.postForEntity(path+"collect"+suffix,null,Map.class).getStatusCode().value());
        assertEquals(200,http.postForEntity(path+"pay"+suffix,null,Map.class).getStatusCode().value());
        assertEquals(200,http.postForEntity(path+"collect"+suffix,null,Map.class).getStatusCode().value());
        assertEquals(409,http.postForEntity(path+"collect"+suffix,null,Map.class).getStatusCode().value());
    }
}

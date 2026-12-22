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
        var response=http.postForEntity("/session",Map.of("name","Test","email",UUID.randomUUID()+"@example.com","password","sample-password"),Map.class);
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
}


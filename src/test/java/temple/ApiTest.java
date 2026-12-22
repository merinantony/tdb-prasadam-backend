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
    String base = "/temples/"+new Random().nextInt(100000000)+"/";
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
}

# Temple prasadam
Java 17, Spring Boot 3.5 and embedded H2. Run `mvn test` and `mvn spring-boot:run`. Flyway manages schema upgrades.

## Local use

Use JDK 17 and Maven 3.9. The server listens on port 8080 and creates prasadam.mv.db in the working directory. Tests use a separate in-memory H2 database. No external database is required. This demo assumes trusted clients and prepaid orders. Do not expose real personal data without authentication and access controls.

All routes below start with /temples/1. Replace 1 with the temple ID. Send application/json. Money is integer paise. Errors use {"error":"message"}.

| Method | Path | Purpose |
| --- | --- | --- |
| POST, GET | /items | Create or list items |
| PUT | /items/{id} | Replace item details, including limit |
| POST | /orders | Place a prepaid order |
| GET | /orders/{id} | Read order and price snapshots |
| GET | /orders?collectionDate=2030-01-01&status=CONFIRMED&phone=9876543210&page=1&size=20 | Search with optional filters |
| POST | /orders/{id}/cancel | Cancel and release stock |
| GET | /collection?date=2030-01-01 | Confirmed sales by placement day in India |

Create an item first.

```json
{"name":"Aravana","pricePaise":10000,"active":true,"dailyLimit":500}
```

Use its returned ID and a current or future collection date.

```json
{"name":"Anu","phone":"9876543210","counter":"Pamba","collectionDate":"2030-01-01","lines":[{"itemId":1,"quantity":2}]}
```

The result includes total_paise of 20000. A limit conflict returns HTTP 409 and rolls back the entire order. The daily report uses payment placement time, so a future pickup appears in today's report.

See PR1.md through PR4.md for assumptions and trade-offs. The initial Python scaffold was replaced before feature work to follow the Java requirement.

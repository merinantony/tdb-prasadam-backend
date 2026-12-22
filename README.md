# Temple prasadam
Java 17, Spring Boot 3.5 and embedded H2. Run `mvn test` and `mvn spring-boot:run`. Flyway manages schema upgrades.

## Local use

Use JDK 17 and Maven 3.9. The server listens on port 8080 and creates prasadam.mv.db in the working directory. Tests use a separate in-memory H2 database. No external database is required. Visit http://localhost:8080 and choose Register your temple. Add offerings, then share the ordering link. The preview uses sample data and never submits orders.

Each new temple has one staff account. POST /session with email, password (10 to 128 characters) and name to register. Omit name to sign in. Keep the session cookie and send X-Prasadam: 1 on all writes. Use the returned temple ID. Only item listing and order placement are public under the temple routes. DELETE /session signs out. Existing pre-workspace records need manual ownership assignment before use.

This local MVP assumes payment is handled externally. It does not verify payment or bill temples. Before public deployment plan HTTPS, email verification, account recovery, abuse controls, backups and staff permissions. H2 file storage is intended for one app instance.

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

The result includes total_paise of 20000. A limit conflict returns HTTP 409 and rolls back the entire order. The daily report uses order placement time, so a future pickup appears in today's report.

See PR1.md through PR4.md for assumptions and trade-offs. The initial Python scaffold was replaced before feature work to follow the Java requirement.


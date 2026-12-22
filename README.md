# Temple prasadam
Java 17, Spring Boot 3.5 and embedded H2. Run `mvn test` and `mvn spring-boot:run`. Flyway manages schema upgrades.

## Local use

Use JDK 17 and Maven 3.9. The server listens on port 8080 and creates prasadam.mv.db in the working directory. Tests use a separate in-memory H2 database. No external database is required. Visit http://localhost:8080 and choose Register your temple. Add offerings, then share the ordering link. The preview uses sample data and never submits orders.

Each temple has one primary staff account. Register with email, password (10 to 128 characters), staffName, name (temple) and locality (include district). POST /session registers and signs in. Use email and password alone for subsequent sign-ins. Operations > Team > Add staff & temple uses POST /registrations to preserve the current session. Staff names may repeat. Email and the combination of temple name and locality must be unique after normalization. Older accounts can use Complete staff details to set locality and staff name once. Until then their locality is unknown and uniqueness cannot be checked against them. Keep the session cookie and send X-Prasadam: 1 on all writes. Use the returned temple ID. Only item listing and order placement are public under the temple routes. DELETE /session signs out. Existing pre-workspace records need manual ownership assignment before use.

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

## Pilgrimage operations pilot

Run mvn clean package with Java 17 and start the jar. Sign in at / and open Operations (/ops.html). Flyway applies V6 to V8 on startup. Use synthetic data for demonstrations. This is an independent prototype with no official rate, inspection or payment authority.

1. Vendors. Add a licensed stall and a zone rate. Use identical zone and item spelling. Amounts are integer paise, weights are grams, and each bill represents one serving. Open Show QR code and try the public link in a private window. Localhost QR links work only on the host device. For phones, use an HTTPS deployment with the correct externally visible origin. The desk flags differences and accepts optional JPEG-converted receipt and location evidence. A zone label routes the case for manual assignment. The program does not contact an enforcement agency.
2. Field checks. Opening sign-off needs GPS, four checks and a photo each IST day before a bill can be recorded. The latest inspection observed within 30 days sets the public badge. A second non-green result flags licence review. Owners track cases and record proposals or close them. Sign off equipment, cleaning or pest work to calculate the next due date. These are internal records only.
3. Stores. Receive a food or chemical lot, enter a lab decision and issue eligible stock by earliest expiry. Enter a unique batch per production run. Add separate materials under the same batch and product. The batch ledger links production to source lots. No retail order allocation is inferred.
4. Forecast. Enter past visitor counts and consumed grams for each material, then expected counts for tomorrow and the day after. The estimate uses an unweighted average across reported days in the last week plus 10 percent. Coverage is conservative when stock expires between forecast dates. No Virtual-Q feed or external notifications are enabled.
5. Queues. Record checkpoint conditions and runner actions. An open control screen polls every 15 seconds. Postal. Copy the order UUID from Orders into Postal and confirm BOOKED. Open its QR link and confirm each next stage. Enter a unique tracking reference at dispatch. Delivery is a manual acknowledgement. No India Post API calls are made.
6. Team. A second registered account shares its account ID from Team. The owner assigns INSPECTOR or VOLUNTEER. The member opens their assignment under Team to submit inspections or checkpoint reports. Revoke access on the owner screen. Owner access covers all other functions.

Offline use requires localhost or HTTPS and an initial online visit. Inspections and queue events are held in IndexedDB until sync succeeds, scoped by signed-in account and desk. Return to the same desk and select Sync updates after reconnecting. Only the public app shell is cached by the service worker. Use dedicated devices because unsent records and photos remain on the device. The activity feed shows the latest 150 records.

Before public use, validate licensing and rate sources, integrate staff identity and separated approval duties, protect and expire evidence, add upload screening and abuse controls, verify legal workflows, and test peak traffic and recovery. H2 is a single-instance pilot. Operations writes serialize per workspace. No production throughput guarantee is implied.

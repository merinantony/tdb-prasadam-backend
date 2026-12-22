# Temple prasadam
Java 17, Spring Boot 3.5 and embedded H2. Run `mvn test` and `mvn spring-boot:run`. Flyway manages schema upgrades.

## Sign-in and booking

- **Devotee**. Choose Create account with name, email, ten-digit phone and password. Select a listed temple, date and 30-minute slot. My bookings displays the booking date, pickup time, amount, payment state, order ID and QR ticket. Each booking admits one person. Ten bookings share each slot across all counters of a temple from 06:00 to 20:00 IST. Future slots only. Cancellation releases capacity. Counter API orders without a slot take the earliest available slot.
- **Temple admin**. Existing workspace owners use Sign in > Temple admin. Analytics & ledgers shows temple-only charts, an activity log and paginated ledgers. Use Add staff login to create one additional counter account. Set UPI ID enables prepay for new orders. Only configure a verified payee. The separate Operations > Team area manages field assignments.
- **Temple staff**. Choose Sign in > Temple staff. Add, edit or delete offerings. Deletion archives items to preserve order history. Verify token accepts the number or QR scanner output (order UUID and token separated by a slash). Check the date, items, payment and identity before handover. The server enforces the pickup day and single redemption. Staff manage time windows on site.
- **Super admin**. Set PRASADAM_ADMIN_EMAIL and PRASADAM_ADMIN_PASSWORD in the server environment before startup. Use a unique password of 12 to 128 characters. Restart the app and choose Sign in > Super admin. No default credentials or public registration for this role exist. Select a temple to filter the ledgers or change its public listing. Super admin can view aggregate and detailed data without impersonating a temple owner.

UPI prepay opens an external app. The devotee submits a reference, which stays in REVIEW until staff check the actual receipt independently and confirm the funds. Counter payments also require staff confirmation. Confirmed order values include unpaid bookings. Verified payments exclude cancellations. Refunds and corrections require manual reconciliation. No automatic payment gateway, refund or payment timeout is configured. The QR encodes identifiers only. Private details require sign-in.

## Local use

Use JDK 17 and Maven 3.9. The server listens on port 8080 and creates prasadam.mv.db in the working directory. Tests use a separate in-memory H2 database. No external database is required. Visit http://localhost:8080 and choose Register your temple. Add offerings, then share the ordering link. The preview uses sample data and never submits orders.

Each temple has one organization administrator. Register with email, password (10 to 128 characters), staffName, name (temple) and locality (include district). POST /session registers and signs in. Use email and password alone for subsequent sign-ins. Operations > Team > Add staff & temple uses POST /registrations to preserve the current session. Staff names may repeat. Email and the combination of temple name and locality must be unique after normalization. Older accounts can use Complete staff details to set locality and staff name once. Until then their locality is unknown and uniqueness cannot be checked against them. Keep the session cookie and send X-Prasadam: 1 on all writes. Use the returned temple ID. Only item listing and slot availability are public under the temple routes. Orders require a signed-in devotee or the temple counter team. DELETE /session signs out. Existing pre-workspace records need manual ownership assignment before use.

This local MVP uses manual payment verification. Before public deployment plan HTTPS, email verification, account recovery, abuse controls, backups and staff permissions. H2 file storage is intended for one app instance.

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

# Prasadam delivery plan

Budget 90 minutes including reviews. Use Java 17, Spring Boot 3.x, H2 and integer paise. Keep separate temple catalogs. Treat accepted orders as prepaid.

1. Setup (5 min). Initialize main with README, dependencies, migration runner and this plan. Verify GitHub access and publish the public repository.
2. P1 (20 min). Build item management and order creation and retrieval. Snapshot prices, validate inputs and standardize errors. Test the ₹250 example and inactive items.
3. P2 (15 min). Migrate search indexes and add exact phone, collection date and status filters with stable ID pagination. Verify query plans and page boundaries.
4. P3 (15 min). Add nullable daily caps. Serialize availability checks and inserts in a Spring transaction with H2 row locks. Test boundaries and 20 concurrent attempts against five units.
5. P4 (15 min). Cancel atomically and exclude cancellations from capacity and reports. Group sales by IST placement day. Test midnight, reclaimed stock and paisa reconciliation.
6. Reserve 15 minutes for integration and publication issues. Spend the last five minutes verifying tests, README, public URL and PR history.

For each problem branch from refreshed main, make focused commits, run tests and open a PR covering problem, assumptions, decisions and testing. Read the full diff, comment inline, address the comment, merge and pull main. Record corrections for walkthrough.


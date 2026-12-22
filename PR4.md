## Problem
Cancel orders and reconcile sales.
## Assumptions
Cancellation is idempotent with no cutoff or refund processing. Reports reflect current confirmed orders by placement date, including later cancellations as exclusions. Counts are units by item ID.
## Decisions & trade-offs
Half-open IST midnight boundaries keep timestamp searches indexable. Sum projected item amounts for reconciliation. Historical reports can change after cancellation.
## How to test
Run mvn test. See cancelAndReconcile and GET /temples/1/collection?date=2026-01-02.

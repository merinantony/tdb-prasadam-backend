## Problem
Search a temple's orders.
## Assumptions
Exact phone and uppercase status, oldest first, one-based pages of 20 (maximum 100). Pages assume unchanged matching data.
## Decisions & trade-offs
Parameterized predicates and Flyway indexes support individual filters and date with status. UUID breaks timestamp ties. Offset supports direct page access at a cost for deep pages.
## How to test
Run mvn test. Try GET /temples/1/orders?phone=9876543210&page=2&size=2. See searchPages.

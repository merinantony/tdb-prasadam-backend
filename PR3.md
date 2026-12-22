## Problem
Prevent concurrent overselling.
## Assumptions
Null means unlimited, zero closes sales. Both channels share the endpoint. A reduced limit preserves accepted orders.
## Decisions & trade-offs
H2 SELECT FOR UPDATE locks items in ascending ID order through commit. This serializes different dates for the same item and sums confirmed lines without maintaining counters.
## How to test
Run mvn test. Set dailyLimit to 5 in item JSON. See boundary and simultaneous for HTTP conflict checks.

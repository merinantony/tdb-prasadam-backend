## Problem
Manage offerings and place prepaid orders.
## Assumptions
Temple IDs are supplied externally. Staff access and payments are trusted upstream. Names and counters are free text up to 100 characters. Phones have ten digits. Same-day IST pickup is allowed. Duplicate lines are invalid. Disable items via full PUT.
## Decisions & trade-offs
Integer paise and saved prices preserve historical amounts. Cap prices at 100 million paise, quantities at 10,000 and orders at 100 lines to bound arithmetic. UUID order IDs. Requests use camelCase and database projections use snake_case.
## How to test
Run mvn test -Dtest=ApiTest. POST /temples/1/items with {"name":"Appam","pricePaise":5000,"active":true}. See pricesAndAvailability for the full order example.

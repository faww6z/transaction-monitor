# Transaction intake API

`POST /api/transactions` accepts JSON and requires HTTP Basic authentication with the `ingest` identity. Use the analyst identity for browser login. Local Docker publishes HTTP only on loopback.

The original monetary fields and transaction type are required. Account, counterparty, external event ID and the event timestamp are optional. Amounts must be nonnegative with up to 17 integer and two decimal digits. Event timestamps are UTC ISO-8601 values and must describe an event that has already occurred.

```sh
curl -u ingest -X POST http://127.0.0.1:8080/api/transactions \
  -H 'Content-Type: application/json' \
  -d '{
    "type":"PAYMENT",
    "amount":185.75,
    "oldBalanceOrig":1000.00,
    "newBalanceOrig":814.25,
    "oldBalanceDest":400.00,
    "newBalanceDest":585.75,
    "accountId":"SYN-2001",
    "counterpartyId":"SYN-MERCHANT",
    "externalId":"synthetic-example-001"
  }'
```

The response contains `transactionId`, `riskScoreId`, `score`, `riskLevel`, and `triggeredRules`. The score ranges from 0 to 100 and prioritizes human review. The existing medium/high policy creates an alert. A request without account context falls back to the existing single-transaction rules.

| Status | Meaning |
| --- | --- |
| 201 | Accepted transaction or matching retry of a previously accepted external ID. |
| 400 | Invalid input, unsupported transaction type, or event time in the future. |
| 401 | The supplied ingester credentials are missing or invalid. |
| 403 | The authenticated account does not have the ingestion role. |
| 409 | The external ID is already associated with a different payload. |
| 415 | The body is not JSON. |

[OpenAPI document](openapi.yaml)

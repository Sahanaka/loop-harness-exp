# Spec: retries and dead-letter queue

Status: draft, waiting for approval.

## Goal

An `OrderPlaced` event is never silently lost. Each event ends in one of two ways:

- **Processed:** the order has exactly one row in PostgreSQL, and inventory accepted its reservation.
- **Dead-lettered:** the original message is on the DLQ with enough information to diagnose and replay it.

One failing event must not block the others while it waits for a retry.

## Processing one event

1. Parse and validate the event.
2. Insert the row, ignoring the insert if `order_id` already exists. If it exists, compare the
   stored `customer_id`, `sku` and `quantity` with the event. A mismatch is a permanent error.
3. Commit the database transaction.
4. Call `POST /reservations`, even if the row already existed.
5. Commit the Kafka offset.

Step 4 must not be skipped for an existing row: on a retry, the row is there because the
earlier inventory call failed.

## Decisions

| # | Decision | Reason | Accepted cost |
| --- | --- | --- | --- |
| D1 | Per-order ordering is not required. | Each order has only one event type today. | In Stage 7, `OrderCancelled` can arrive before its `OrderPlaced` and must handle that. |
| D2 | Retries are non-blocking, on separate retry topics. | Healthy orders keep flowing during long backoffs. | More topics, and no ordering. |
| D3 | 5 attempts in total: the first, then retries after 1s, 5s, 25s and 125s. Delays are minimums and configurable. | Rides out a restart or short outage. | A failing order takes at least 2.6 minutes to reach the DLQ. |
| D4 | Only the errors listed as retryable below are retried. Everything else goes straight to the DLQ. | Bugs surface quickly. | A transient error missing from the list gets no retry. |
| D5 | The idempotency key is `orderId`, enforced by a unique constraint on `orders.order_id`. | Fits one row per order, with no new table or event field. | An order can't be changed by sending a second `OrderPlaced`. |
| D6 | A known `orderId` with different data goes straight to the DLQ. The stored row is unchanged and inventory is not called. | It signals a producer bug, and must not be lost. | An extra read for duplicates. |
| D7 | `POST /reservations` is safe to repeat: the same `orderId` reserves stock only once. | A timeout or crash can always repeat the call. | Correctness relies on the inventory service keeping this contract. |
| D8 | The row is committed before the inventory call, and the offset after both. | A crash at any point leads to redelivery, which steps 2 and 4 make harmless. | A dead-lettered order can leave a row that looks like any other. |
| D9 | Database outages use the same retries and DLQ as other errors. | One mechanism to build and test. | A long outage moves affected orders to the DLQ, to be replayed by hand. |

## Error classification

| Error | Result |
| --- | --- |
| Malformed JSON or empty message | DLQ |
| Blank or missing `orderId`, `customerId` or `sku`; `quantity` missing or below 1 | DLQ |
| Known `orderId` with different data | DLQ |
| Database constraint or data error | DLQ |
| Inventory 4xx, except 408 and 429 | DLQ |
| Anything not listed in this table | DLQ |
| Inventory 5xx, 408 or 429 | Retry |
| Inventory timeout or connection failure | Retry |
| Database unreachable, connection lost, or timeout | Retry |

## Topics

| Topic | Purpose |
| --- | --- |
| `orders` | Incoming events |
| `orders-retry-0` to `orders-retry-3` | Retries after 1s, 5s, 25s and 125s |
| `orders-dlq` | Dead-lettered events |

Every topic has 3 partitions.

## DLQ message

The key and value are byte-for-byte those of the original message. These headers are added as
UTF-8 text:

| Header | Content |
| --- | --- |
| `dlq-reason` | `PERMANENT`, or `RETRIES_EXHAUSTED` when a retryable error failed on the last attempt |
| `dlq-attempts` | Attempts made, counting the first: 1 to 5 |
| `dlq-failed-at` | Time of the last failure, ISO-8601 in UTC |
| `dlq-original-topic`, `dlq-original-partition`, `dlq-original-offset` | Position in `orders`, not in a retry topic |
| `dlq-original-timestamp` | Kafka timestamp of the original message, in epoch milliseconds |
| `dlq-exception-class`, `dlq-exception-message` | The underlying error, not a framework wrapper |

No header contains a stack trace. The application log has it, along with one error line for each
dead-lettered message.

## Limits

| Limit | Value |
| --- | --- |
| Inventory connect timeout | 1s |
| Inventory read timeout | 3s |
| Wait for a database connection | 3s |
| Database query timeout | 3s |
| Records per poll | 20 |

A record can take about 13s in the worst case: 3s for a connection, 3s each for the insert and
the comparison on that connection, and 4s for inventory. A full poll then takes 260s, within
Kafka's default 300s poll limit. Changing one of these values means checking that sum again.

## Failure scenarios

| # | Scenario | Expected result |
| --- | --- | --- |
| F1 | The same event is delivered twice | One row. Nothing on the DLQ. |
| F2 | Inventory returns 503, then recovers | One row, a successful reservation, nothing on the DLQ. |
| F3 | Inventory fails with 503 on every attempt | Exactly 5 calls, then the DLQ with `RETRIES_EXHAUSTED` and 5 attempts. The row remains. |
| F4 | Inventory returns 422 | Exactly 1 call, then the DLQ with `PERMANENT` and 1 attempt. The row remains. |
| F5 | Malformed or invalid event | DLQ with `PERMANENT`. No row and no inventory call. Later messages are processed. |
| F6 | One order is waiting for a retry | Other orders, including on the same partition, are processed meanwhile. |
| F7 | The process dies after the database commit, before the offset commit | After restart: one row and a successful reservation. |
| F8 | The database is down, then recovers within the retry period | Every order gets one row. Nothing is lost. |
| F9 | The database is down for longer than the retry period | Every affected order is on the DLQ with `RETRIES_EXHAUSTED`. Nothing is lost. |
| F10 | A known `orderId` arrives with different data | DLQ with `PERMANENT`. The stored row is unchanged. No inventory call for that event. |
| F11 | Inventory accepts the reservation, but the response times out | The call is repeated with the same `orderId`. One row. |
| F12 | Publishing to a retry topic or the DLQ fails | The offset is not committed, so the message is delivered again. |
| F13 | The process dies after publishing to a retry topic or the DLQ, before the offset commit | The message may appear there twice. Still one row. |

## Out of scope

- A DLQ replay tool. Replay is manual, with Kafka command-line tools.
- Metrics and alerting. Consumer-lag metrics come in Stage 7.
- Exactly-once processing, Kafka transactions and an outbox table.
- Authentication, TLS, schema registry and event versioning.

## Done criteria

- F1 to F11 each have an automated test using real Kafka and PostgreSQL. F12 and F13 are
  checked in code review, because they are hard to trigger reliably.
- `./mvnw verify` passes from a clean clone with all those tests switched on.
- The baseline test still passes unchanged.
- Tests use shorter delays through configuration. One test checks that the defaults are
  1s, 5s, 25s and 125s.
- A Flyway migration adds the unique constraint. It fails if duplicates already exist, rather
  than deleting data.

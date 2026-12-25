# Spec: retries and dead-letter queue

Status: draft, waiting for approval.

## Goal

An `OrderPlaced` event is never silently lost, as long as it is handled within its topic's
retention period. Each event ends in at least one of two ways:

- **Processed:** the order has exactly one row in PostgreSQL, inventory accepted its reservation,
  and `reserved_at` is set.
- **Dead-lettered:** the original message is on the DLQ with enough information to diagnose and replay it.

A crash or a replay can make the same event end in both.

One failing event must not block the others while it waits for a retry. The one exception is F12:
if the event can't be published to a retry topic or the DLQ, its partition waits.

## Processing one event

1. Parse and validate the event.
2. Insert the row, ignoring the insert if `order_id` already exists. If it exists, compare the
   stored `customer_id`, `sku` and `quantity` with the event. A mismatch is a permanent error.
3. Commit the database transaction.
4. Call `POST /reservations`, even if the row already existed.
5. On any 2xx response, set `reserved_at` if it is still null.
6. Commit the Kafka offset.

Step 4 must not be skipped for an existing row: on a retry, the row is there because the
earlier inventory call failed.

## Decisions

| # | Decision | Reason | Accepted cost |
| --- | --- | --- | --- |
| D1 | Per-order ordering is not required. | Each order has only one event type today. | In Stage 7, `OrderCancelled` can arrive before its `OrderPlaced` and must handle that. |
| D2 | Retries are non-blocking, on separate retry topics. | Healthy orders keep flowing during long backoffs. | More topics, and no ordering. |
| D3 | 5 attempts in total: the first, then retries after 1s, 5s, 25s and 125s. Delays are minimums and configurable. A crash or a failed publish (F7, F12, F13) can add attempts. | Rides out a restart or short outage. | A failing order takes at least 2.6 minutes to reach the DLQ. |
| D4 | Only the errors listed as retryable below are retried. Everything else goes straight to the DLQ. | Bugs surface quickly. | A transient error missing from the list gets no retry. |
| D5 | The idempotency key is `orderId`, enforced by a unique constraint on `orders.order_id`. | Fits one row per order, with no new table or event field. | An order can't be changed by sending a second `OrderPlaced`. |
| D6 | A known `orderId` with different data goes straight to the DLQ. The stored row is unchanged and inventory is not called. | It signals a producer bug, and must not be lost. | An extra read for duplicates. |
| D7 | `POST /reservations` is safe to repeat: the same `orderId` reserves stock only once, however much later the repeat comes. | A timeout or crash can always repeat the call, and a replay can repeat it weeks later. | Correctness relies on the inventory service keeping this contract and remembering every `orderId` indefinitely. |
| D8 | The row is committed before the inventory call, with a nullable `reserved_at` that is set once inventory accepts. The offset is committed last. | A crash at any point leads to redelivery, which steps 2 and 4 make harmless. Rows without a confirmed reservation are visible. | A second write per order. A null `reserved_at` means unconfirmed, not unreserved: inventory may have accepted a call whose response was lost. |
| D9 | Database outages use the same retries and DLQ as other errors. | One mechanism to build and test. | A long outage moves affected orders to the DLQ, to be replayed by hand. |

## Error classification

| Error | Result |
| --- | --- |
| Malformed JSON or empty message | DLQ |
| Blank or missing `orderId`, `customerId` or `sku`; `quantity` missing or below 1 | DLQ |
| Known `orderId` with different data | DLQ |
| Database constraint or data error, or any SQLSTATE not listed below | DLQ |
| Inventory 4xx, except 408 and 429 | DLQ |
| Inventory 3xx (redirects are not followed) | DLQ |
| Anything not listed in this table | DLQ |
| Inventory 5xx, 408 or 429 | Retry |
| Inventory timeout or connection failure | Retry |
| Database error with a retryable SQLSTATE, listed below | Retry |
| Timeout waiting for a database connection | Retry |

Any inventory 2xx is a success.

Retryable SQLSTATEs:

| SQLSTATE | Meaning |
| --- | --- |
| Class `08` | Connection failure |
| Class `40` | Transaction rollback, such as a deadlock |
| Class `53` | Insufficient resources, such as too many connections |
| `57014` | Query cancelled, which is how PostgreSQL reports our query timeout |
| `57P01`, `57P02`, `57P03` | Server shutting down, crashed, or not ready to accept connections |
| `25006` | Read-only transaction, such as during a failover |

## Topics

| Topic | Purpose | Retention |
| --- | --- | --- |
| `orders` | Incoming events | 7 days |
| `orders-retry-0` to `orders-retry-3` | Retries after 1s, 5s, 25s and 125s | 7 days |
| `orders-dlq` | Dead-lettered events | 30 days |

Every topic has 3 partitions. All consumers use `auto.offset.reset=earliest`.

Forwarding a message adds headers, so the message must be allowed to grow. Otherwise an event near
the size limit could never reach the DLQ, and would block its partition forever (F12).

| Size limit | Value |
| --- | --- |
| `max.message.bytes` on `orders` | 1 MiB |
| `max.message.bytes` on the retry topics and the DLQ | 2 MiB |
| `max.request.size` on the worker's producer | 2 MiB |

This assumes events are at most 1 MiB before compression: Kafka checks the topic limit after
compression, but the producer limit before it.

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
| `dlq-exception-class`, `dlq-exception-message` | The underlying error, not a framework wrapper. The message is cut to at most 1 KB (1,024 bytes of UTF-8), without splitting a character. |

No header contains a stack trace. The application log has it, along with one error line for each
dead-lettered message.

## Limits

| Limit | Value |
| --- | --- |
| Inventory connect timeout | 1s |
| Whole inventory call, from connecting to the last byte of the response | 4s |
| Wait for a database connection | 3s |
| Database query timeout | 3s |
| PostgreSQL `socketTimeout` | 5s |
| Publishing to a retry topic or the DLQ, in total, including waiting for metadata | 10s |
| Records per poll | 10 |
| `max.poll.interval.ms` | 600s |

`socketTimeout` is longer than the query timeout, so a slow query is normally cancelled first.
It covers a dead connection, and commits, which have no query timeout.

Worst case for one record:

| Step | Time |
| --- | --- |
| Get a connection | 3s |
| Insert | 3s |
| Compare, on the same connection | 3s |
| Commit | 5s |
| Inventory call | 4s |
| Get a connection | 3s |
| Set `reserved_at`, failing on `socketTimeout` | 5s |
| Publish to a retry topic or the DLQ | 10s |
| **Total** | **36s** |

A full poll can take 10 × 36s = 360s. That exceeds Kafka's default 300s poll limit, so
`max.poll.interval.ms` is raised to 600s. Changing one of these values means checking that sum
again.

## Failure scenarios

| # | Scenario | Expected result |
| --- | --- | --- |
| F1 | The same event is delivered twice | One row with `reserved_at` set. Nothing on the DLQ. |
| F2 | Inventory returns 503, then recovers | One row with `reserved_at` set, a successful reservation, nothing on the DLQ. |
| F3 | Inventory fails with 503 on every attempt | Without a crash or failed publish: exactly 5 calls, then the DLQ with `RETRIES_EXHAUSTED` and 5 attempts. The row remains, with `reserved_at` null. |
| F4 | Inventory returns 422 | Exactly 1 call, then the DLQ with `PERMANENT` and 1 attempt. The row remains, with `reserved_at` null. |
| F5 | Malformed or invalid event | DLQ with `PERMANENT`. No row and no inventory call. Later messages are processed. |
| F6 | One order is waiting for a retry | Other orders, including on the same partition, are processed meanwhile. |
| F7 | The process dies after the database commit, before the offset commit | After restart: one row with `reserved_at` set, and a successful reservation. |
| F8 | The database is down, then recovers within the retry period | Every order gets one row. Nothing is lost. |
| F9 | The database is down for longer than the retry period | Every affected order is on the DLQ with `RETRIES_EXHAUSTED`. Nothing is lost. |
| F10 | A known `orderId` arrives with different data | DLQ with `PERMANENT`. The stored row is unchanged. No inventory call for that event. |
| F11 | Inventory accepts the reservation, but the response times out | The call is repeated with the same `orderId`. One row. |
| F12 | Publishing to a retry topic or the DLQ fails | The offset is not committed, and the partition blocks until publishing succeeds. The message is redelivered and processed again each time, so inventory may get extra calls. If processing itself succeeds on a redelivery, that also unblocks the partition. Later messages are then processed, and none are lost. |
| F13 | The process dies after publishing to a retry topic or the DLQ, before the offset commit | The message may appear there twice, and at most one row exists. The order may be both processed and dead-lettered. |
| F14 | An event dead-lettered by a fault outside the message, such as an outage, is replayed to `orders` after the fault is fixed, using its original key and value without the DLQ headers | One row with `reserved_at` set, and a successful reservation. |

## Out of scope

- A DLQ replay tool. Replay is manual, with Kafka command-line tools.
- Metrics and alerting. Consumer-lag metrics come in Stage 7.
- Exactly-once processing, Kafka transactions and an outbox table.
- Authentication, TLS, schema registry and event versioning.

## Done criteria

- F1 to F12 and F14 each have an automated test using real Kafka and PostgreSQL. F13 is checked
  in code review, because it is hard to trigger reliably. The F14 test sends the replay itself,
  since a replay tool is out of scope.
- Automated tests also check:
  - each retryable SQLSTATE class or code, and that an unlisted one goes straight to the DLQ
  - that a 2xx other than 201 counts as success
  - that an inventory response that keeps trickling in is cut off at 4s
  - that `dlq-exception-message` never exceeds 1 KB
  - that an invalid event close to 1 MiB reaches the DLQ and doesn't block later messages
  - the retention and size limits of every topic, and the values in the limits table
- `./mvnw verify` passes from a clean clone with all those tests switched on.
- The baseline test still passes unchanged.
- Tests use shorter delays through configuration. One test checks that the defaults are
  1s, 5s, 25s and 125s.
- A Flyway migration adds the unique constraint and the nullable `reserved_at` column. It fails if
  duplicates already exist, rather than deleting data.

# Progress

| Stage | Status |
| --- | --- |
| 0 Baseline | Built, waiting for review |
| 1 Spec | SPEC.md written, waiting for approval |

## Stage 0 evidence

`./mvnw verify` from a clean clone of the baseline commit (2026-12-25):

```
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
Total time:  46.801 s
```

A throwaway probe (not committed) sent a malformed message, an order whose inventory
call returns 500, the same order twice, then a normal order:

- The malformed message was logged and lost. It did not block later messages.
- The failing order got one inventory call, kept its row, and was never retried.
- The duplicate order produced two rows.

## Stage 1 evidence

The interview covered every decision listed in BRIEF.md, and the answers are in SPEC.md.
No production code changed. `./mvnw verify` (2026-12-25):

```
Tests run: 1, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
Total time:  17.043 s
```

SPEC.md was then revised after review: retention, poll budget, SQLSTATE list, `reserved_at`,
F12 now has an automated test, and F14 was added. Six contradictions found in that revision were
resolved in SPEC.md.

These details were chosen while writing, so check them when approving SPEC.md:

- Topic names: `orders-retry-0` to `orders-retry-3`, and `orders-dlq`.
- DLQ header names and formats.
- `max.poll.interval.ms` of 600s, because the worst-case poll of 360s exceeds Kafka's default 300s.
- A 3s database query timeout, a 5s `socketTimeout` and a 4s limit for the whole inventory call.
- Size limits: 1 MiB on `orders`, 2 MiB on the retry topics, the DLQ and the producer.
- `reserved_at` keeps the first confirmation time.
- Inventory 3xx goes straight to the DLQ.
- Replay copies only the key and value, not the DLQ headers.
- During F12, each redelivery processes the event again, and a success also unblocks the partition.
- F13 is the only scenario checked in code review instead of by an automated test.

## Interventions

None yet.

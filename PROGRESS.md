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

These details were not asked in the interview, so check them when approving SPEC.md:

- Topic names: `orders-retry-0` to `orders-retry-3`, and `orders-dlq`.
- DLQ header names and formats.
- A 3s database query timeout, added to the agreed limits so that a hung query can't exceed the poll limit.
- F12 and F13 are checked in code review instead of by automated tests.

## Interventions

None yet.

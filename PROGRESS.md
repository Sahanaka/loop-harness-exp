# Progress

| Stage | Status |
| --- | --- |
| 0 Baseline | Built, waiting for review |
| 1 Spec | Not started |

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

## To decide in Stage 1

These are baseline placeholders, not decisions:

- Order of work: the row is inserted before the inventory call, with no shared transaction, so a failed call leaves a row behind.
- Event fields: `orderId`, `customerId`, `sku`, `quantity`.
- Inventory contract: `POST /reservations`. Is it safe to repeat for the same order?
- The inventory call has no configured timeout.
- The `orders` topic uses the broker's default partition count, which matters for ordering.

## Interventions

None yet.

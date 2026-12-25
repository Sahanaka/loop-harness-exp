# order-worker

BRIEF.md holds the stages and rules. Do only the stage the user names.

## Commands

- `./mvnw verify`: build and run all tests (needs Docker)
- `./mvnw test -Dtest=OrderPlacedIntegrationTest`: one test class
- `./mvnw spring-boot:test-run`: run the app locally with Kafka, PostgreSQL and the inventory stub

## Conventions

- Flyway versions are timestamps: `VyyyyMMddHHmmss__description.sql`
- Pin container image versions; never use `latest`
- Tests share `TestcontainersConfiguration`

## Gotchas

- `KafkaConfiguration` turns off Spring Kafka's default of 10 attempts. A failed message is logged, skipped and lost until retries and the DLQ exist.
- `orders.order_id` is not unique on purpose until the idempotency key is decided in SPEC.md.
- Keep `http2PlainDisabled(true)` on every WireMock server, or it receives empty request bodies.

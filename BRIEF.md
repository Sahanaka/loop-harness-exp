# Brief: order-worker, a practice project for agentic development

## Purpose

I'm a senior Java engineer learning to run agents end to end without guiding
them session by session. This project is the vehicle. Two goals, in order:

1. Learn the workflow: spec -> approved tests -> unattended build -> PR -> merge.
2. End up with a working Kafka worker that has retries and a dead-letter queue.

Principle: **I own the decisions and the definition of correct. Agents own the
implementation.** If something isn't decided here or in SPEC.md, stop and ask.
In an unattended run, write the question to QUESTIONS.md and stop.

## The system

A small Spring Boot service that:

- consumes `OrderPlaced` events from the Kafka topic `orders`
- writes one row per order to PostgreSQL
- calls a stubbed downstream "inventory" HTTP API, which can fail

The feature to add on top: retries with backoff, then a dead-letter queue (DLQ).

Stack: Java 25, Spring Boot, Spring Kafka, PostgreSQL, Flyway, Maven wrapper,
Testcontainers, WireMock for the inventory stub. Check for current stable
versions instead of assuming them. Everything runs locally with Docker.
No AWS, no real data, no code from my employer.

## Decisions that are mine

Interview me on these in Stage 1. Recommend an option and explain the trade-off,
but don't decide for me.

- Non-blocking retry topics, or blocking retries in the consumer?
- How many retries, and what backoff?
- Which errors are retryable, and which go straight to the DLQ?
- Is per-order ordering required? (Non-blocking retries can break it.)
- What is the idempotency key, and where is it stored?
- What happens if the process dies between the DB write and the offset commit?
- What metadata does a DLQ message carry?
- What is out of scope?

## Stages

Do only the stage I name. At the end of each: run `./mvnw verify`, show me the
output, update PROGRESS.md, commit, and stop. I'll `/clear` before the next one.

### Stage 0: Baseline
The service above with no retry or DLQ logic, plus one Testcontainers test
proving an event becomes a row. Add a short CLAUDE.md: commands, conventions
and gotchas only.
**Done when:** `./mvnw verify` passes from a clean clone.

### Stage 1: Spec
Interview me, then write SPEC.md: goal, decisions with reasons, out of scope,
failure scenarios, and done criteria. No production code.
**Done when:** I've approved SPEC.md.

### Stage 2: Acceptance tests
Write tests from SPEC.md in `src/test/java/.../acceptance/`, using real Kafka and
PostgreSQL through Testcontainers. Cover at least:

- the same event delivered twice gives one row
- a temporary downstream failure recovers through retry
- a poison message reaches the DLQ and doesn't block later messages
- a crash after the DB write but before the offset commit gives no duplicate
- the database being unavailable loses no messages

Tests for the new behaviour must fail now, for the right reason. Show me why
each one fails. Keep them out of the default `verify` until their task is built,
and record in PROGRESS.md which task switches on which test.
**Done when:** I've approved the tests. Then tag the commit `acceptance-v1`.

### Stage 3: Tasks and guardrails
- Split the work into `tasks/01-*.md`, `tasks/02-*.md`, and so on. Each fits one
  fresh session and lists its scope, the acceptance tests it must turn green,
  and its dependencies.
- Add deny rules in `.claude/settings.json` for editing the acceptance tests,
  SPEC.md and CI files.
- Write `scripts/loop.sh`. For each unfinished task:
  1. run a fresh `claude -p` with limited tools, `--permission-mode dontAsk`
     and a `--max-turns` cap
  2. fail if the acceptance tests differ from the `acceptance-v1` tag, since a
     shell command can bypass an edit rule
  3. run `./mvnw verify` with that task's acceptance tests switched on
  4. on failure, retry with the log, at most 3 attempts, then stop for a human
  5. on success, have a fresh read-only reviewer compare the diff with SPEC.md
     and report correctness gaps only
  6. the script, not the agent, makes the commit
- The mechanism that switches on acceptance tests must live outside the
  protected test files.

**Done when:** I've read the script, and a dry run works on a trivial task.

### Stage 4: Unattended build
I run `scripts/loop.sh` and walk away. Afterwards, summarise: attempts per task,
what failed, what the reviewer caught, and anything in QUESTIONS.md.
**Done when:** all acceptance tests pass.

### Stage 5: Break it 10 ways
On a throwaway branch, introduce 10 realistic bugs one at a time. Examples:
remove the idempotency check, commit the offset early, swallow an exception,
classify a permanent error as retryable, retry forever. Record which ones
`./mvnw verify` catches. Never merge this branch. Then try PIT and compare.
**Done when:** every missed bug has a proposed test for me to approve.

### Stage 6: PR loop
Move to GitHub: one PR per task, CI on every PR, a PR template with Testing,
Risk and How to revert. Then try auto-fix on open PRs, and a merge trigger
that starts the next task, filtered by the label `agent-task`.

### Stage 7: Parallel work
Merge a shared contract first (event envelope and consumer interface). Then build
two features in separate git worktrees: consumer-lag metrics, and a new
`OrderCancelled` event. Merge one at a time, re-running all tests each time.

## Rules for every stage

- Never weaken, skip or delete a test to get a green build.
- Show evidence: the command and its output, not "tests pass".
- Use timestamped Flyway versions so parallel branches don't collide.
- Keep CLAUDE.md short. Don't describe what the code already shows.
- When I have to step in, propose a test, hook or rule that would have made it
  unnecessary, and log it in PROGRESS.md under "Interventions".

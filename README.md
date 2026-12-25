# Velocity limits

A Spring Boot application that reads load attempts from a file, accepts or declines each one against the customer's velocity limits, and writes one JSON response per line.

## Quick start

Only Java 21 is needed. The database runs in memory.

```bash
./gradlew bootRun --args='--app.input=test-data/input/00-provided.txt --app.output=actual-output.txt'
```

This processes the file provided with the task. Compare the result with the expected output (the provided file has Windows line endings):

```bash
diff --strip-trailing-cr test-data/expected-output/00-provided.txt actual-output.txt && echo OK
```

To run it as a JAR with your own files:

```bash
./gradlew bootJar
java -jar build/libs/venn-backend-1.0.0.jar --app.input=input.txt --app.output=output.txt
```

`--app.input` is required. Without `--app.output`, responses go to standard output. Logs always go to standard error.

## Rules

| Limit | Default | Property |
|---|---|---|
| Amount per day | $5,000 | `app.limits.daily-amount` |
| Amount per week | $20,000 | `app.limits.weekly-amount` |
| Loads per day | 3 | `app.limits.daily-count` |

- Days are in UTC and weeks start on Monday.
- A load ID is unique per customer. A repeated ID gets no response, even if the first attempt was declined.

### Assumptions

The task does not settle these points, so they are choices made here:

- **Only accepted loads count toward the limits.** The provided output confirms this for amounts. For the 3 loads per day it is an assumption, because the task says loads "performed".
- **Invalid lines get no response**, including loads of `$0.00`. They are logged and skipped, and their ID can be used again.
- **A numeric `id` or `customer_id` is read as text**, so `3` and `"3"` are the same ID. `load_amount` and `time` must be strings in the documented format.
- **`24:00:00` is accepted as midnight of the next day.** Java's ISO 8601 parser allows it, although RFC 3339 does not.
- **Late loads are checked against their own day and week.** The task says input is in chronological order, so this only defines what happens if that is ever not true.

## How it works

```
FileRunner -> JsonLinesProcessor -> LoadProcessingService -> LoadRepository -> database
 (files)       (JSON lines)          (one transaction)  \-> LoadValidator, VelocityLimits
```

Each limit is one rule in the list in `VelocityLimits`, so a new limit is a new rule and not another branch. A limit over a new period also needs its total in `Usage`.

`LoadProcessingService` knows nothing about files, so an HTTP endpoint or a queue consumer could call it unchanged.

**Why these choices**

- **Money is stored as whole cents**, so there are no rounding errors.
- **Each load is decided in one transaction that locks the customer's row.** Two simultaneous loads for one customer cannot both use the same remaining limit, and different customers do not wait for each other.
- **Usage is calculated from stored loads**, not kept in separate counters that could drift. An index on customer and week keeps the query small.
- **Flyway manages the schema**, and the same migration runs on H2 and PostgreSQL.

## Troubleshooting

Every decline is logged with the limit that caused it and the usage at that moment. The reason is also stored in `load_attempt.decline_reason`.

```
Load declined: customer_id=273, id=7528, reason=DAILY_AMOUNT_EXCEEDED, amount_cents=586258, daily_cents=0, daily_count=0, weekly_cents=0
```

| Situation | Behaviour |
|---|---|
| Malformed JSON, invalid UTF-8 or invalid field | The line is logged with its number and skipped. It gets no response. |
| Database or output file failure | Processing stops with the line number where available and exit code 1. |
| Missing input file, or input and output are the same file | The application fails before writing anything and names the wrong property. |

The last log line counts accepted, declined, duplicate and invalid loads.

## Security

- **SQL injection:** every query uses bound parameters. Test files put SQL into each field.
- **Ambiguous input:** JSON with a repeated field is rejected, so two systems cannot read different amounts from one line.
- **Resource exhaustion:** lines over 16,384 characters are skipped before parsing, and JSON nesting is limited by the parser.
- **Logs:** the content of rejected lines is never logged, and IDs cannot contain line breaks or other control characters.
- **Supply chain:** the Gradle download is verified by checksum, and the CI job has read-only access.

The application opens no network port, so there is no authentication here. Before real use, the PostgreSQL setup needs a password from a secret store instead of the local default, TLS to the database, and a separate database user for the application without rights to change the schema.

## Running with PostgreSQL

The `postgres` profile keeps history between runs. It needs Docker, or your own server configured through `VENN_DB_HOST`, `VENN_DB_PORT`, `VENN_DB_NAME`, `VENN_DB_USER` and `VENN_DB_PASSWORD`.

```bash
docker compose up -d --wait
./gradlew bootRun --args='--spring.profiles.active=postgres --app.input=test-data/input/00-provided.txt --app.output=actual-output.txt'
```

Loads seen in an earlier run are duplicates and get no new response. For that reason this profile adds to the output file instead of replacing it. To start again, run `docker compose down -v` and delete the output file.

## Tests

```bash
./gradlew test
```

- In the provided file every decline is caused by the daily amount. The weekly limit and the daily count are never reached, so they have their own tests.
- Unit tests cover validation, limits, configuration and JSON handling.
- The same behaviour tests, including concurrent loads, run on H2 and on PostgreSQL through Testcontainers. The PostgreSQL tests are skipped if Docker is not running.
- Every file in `test-data/input` is processed on both databases and compared with the file of the same name in `test-data/expected-output`. `00-provided.txt` is the pair provided with the task. To add a case, add a pair of files; the tests pick it up and fail if one of the two is missing.
- Random loads are compared with a simple in-memory model, which also reaches the limits that the provided file does not.
- End-to-end tests start the application with real files and compare the result with the provided output.

## Running as a service

The task asks for a file, so there is no HTTP endpoint. `POST /loads` could call the same `LoadProcessingService`, which is already safe for simultaneous requests. These points would change:

- **A repeated load ID returns the stored decision**, not an empty response. A client that lost the first response must be able to find out whether the load was accepted. The decision is already in `load_attempt`. If the amount or time differs from the first attempt, the answer is `409`.
- **Errors need status codes:** `400` for invalid input and `503` when the database is unavailable, so the client knows whether to retry.
- **Simultaneous loads for one customer are decided in the order they get the lock**, not in the order of their `time`.
- **Callers must be authenticated** and allowed to load funds for that customer.

## Known limitations

- If the process is killed after a decision is saved but before its response is written, that response is missing from the output. The decision is still in `load_attempt`. In a service, the client would repeat the request and get the stored decision.
- Stored timestamps are truncated to microseconds so database rounding cannot move a load into the next day.
- Appending to an output file without a final newline inserts a line separator before new responses.

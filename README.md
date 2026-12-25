# Velocity limits

A Spring Boot application that reads load attempts from a file, accepts or declines each one against the customer's velocity limits, and writes one JSON response per line.

## Quick start

Only Java 21 is needed. The database runs in memory.

```bash
./gradlew bootRun --args='--app.output=actual-output.txt'
```

This processes `data/input.txt`. Compare the result with the expected output (the provided file has Windows line endings):

```bash
diff --strip-trailing-cr data/expected-output.txt actual-output.txt && echo OK
```

To run it as a JAR with your own files:

```bash
./gradlew bootJar
java -jar build/libs/venn-backend-1.0.0.jar --app.input=input.txt --app.output=output.txt
```

Without `--app.output`, responses go to standard output. Logs always go to standard error.

## Rules

| Limit | Default | Property |
|---|---|---|
| Amount per day | $5,000 | `app.limits.daily-amount` |
| Amount per week | $20,000 | `app.limits.weekly-amount` |
| Loads per day | 3 | `app.limits.daily-count` |

- Days are in UTC and weeks start on Monday.
- Only accepted loads count toward the limits. The provided output confirms this for amounts. For the number of loads it is an assumption, because the task says loads "performed".
- A load ID is unique per customer. A repeated ID gets no response, even if the first attempt was declined.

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
| Missing input file, or input and output are the same file | The application fails before writing anything. |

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
./gradlew bootRun --args='--spring.profiles.active=postgres --app.output=actual-output.txt'
```

Loads seen in an earlier run are duplicates and get no new response. For that reason this profile adds to the output file instead of replacing it. To start again, run `docker compose down -v` and delete the output file.

## Tests

```bash
./gradlew test
```

- In the provided file every decline is caused by the daily amount. The weekly limit and the daily count are never reached, so they have their own tests.
- Unit tests cover validation, limits, configuration and JSON handling.
- The same behaviour tests, including concurrent loads, run on H2 and on PostgreSQL through Testcontainers. The PostgreSQL tests are skipped if Docker is not running.
- `data/edge-cases` holds small input files, with the expected responses in `data/edge-cases/expected`. To add a case, add a pair of files; the tests pick it up.
- Random loads are compared with a simple in-memory model, which also reaches the limits that the provided file does not.
- End-to-end tests start the application with real files and compare the result with the provided output.

## Known limitations

- If the process is killed after a decision is saved but before its response is written, that response is missing from the output. The decision is still in `load_attempt`. A service would solve this with a transactional outbox.
- Input is expected in chronological order, as the task states. Late loads are checked against their own day and week.
- Stored timestamps are truncated to microseconds so database rounding cannot move a load into the next day.
- Appending to an output file without a final newline inserts a line separator before new responses.

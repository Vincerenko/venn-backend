# Velocity limits

A Spring Boot application that reads load attempts from a file, accepts or declines each one against the customer's velocity limits, and writes one JSON response per line. The same decisions are also available over HTTP.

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

## HTTP API

The `api` profile starts a server on port 8080 instead of processing a file:

```bash
./gradlew bootRun --args='--spring.profiles.active=api'
```

```bash
curl -i -H 'Content-Type: application/json' -d '{"id":"1","customer_id":"1","load_amount":"$123.45","time":"2026-01-05T12:00:00Z"}' http://localhost:8080/loads
```

| Situation | Response |
|---|---|
| Decided load | `200` with the same JSON as in the output file |
| Repeated load | `200` with the stored decision |
| Known load ID with a different amount or time | `409` |
| Invalid load, or a request much longer than any valid load | `400` |
| Database unavailable | `503`. Sending the same load again is safe. |

- **A repeated load is answered here, but not in the file.** The task asks for no response in the output. An HTTP client that lost the first response must be able to find out whether the load was accepted.
- **Simultaneous loads for one customer are decided in the order they get the lock**, not in the order of their `time`.
- **There is no authentication**, so the server only accepts connections from the same computer.
- History is kept in memory. Use `--spring.profiles.active=postgres,api` to keep it between restarts.

## Rules

| Limit | Default | Property |
|---|---|---|
| Amount per day | $5,000 | `app.limits.daily-amount` |
| Amount per week | $20,000 | `app.limits.weekly-amount` |
| Loads per day | 3 | `app.limits.daily-count` |

- Days are in UTC and weeks start on Monday.
- A load ID is unique per customer. A repeated ID gets no response in the output file, even if the first attempt was declined.

### Assumptions

The task does not settle these points, so they are choices made here:

- **Only accepted loads count toward the limits.** The provided output confirms this for amounts. For the 3 loads per day it is an assumption, because the task says loads "performed".
- **Invalid lines get no response**, including loads of `$0.00`. They are logged and skipped, and their ID can be used again.
- **A numeric `id` or `customer_id` is read as text**, so `3` and `"3"` are the same ID. `load_amount` and `time` must be strings in the documented format.
- **`24:00:00` is accepted as midnight of the next day.** Java's ISO 8601 parser allows it, although RFC 3339 does not.
- **Late loads are checked against their own day and week.** The task says input is in chronological order, so this only defines what happens if that is ever not true.

## How it works

```
file:  FileRunner -> JsonLinesProcessor --+
                                          +--> LoadProcessingService -> LoadRepository -> database
HTTP:  LoadController --------------------+     (one transaction, uses
                                                 LoadValidator and VelocityLimits)
```

Each limit is one rule in the list in `VelocityLimits`, so a new limit is a new rule and not another branch. A limit over a new period also needs its total in `Usage`.

`LoadProcessingService` knows nothing about files or HTTP. Both use the same validation, limits and lock, so they give the same decisions.

**Why these choices**

- **Money is stored as whole cents**, so there are no rounding errors.
- **Each load is decided in one transaction that locks the customer's row.** Two simultaneous loads for one customer cannot both use the same remaining limit, and different customers do not wait for each other.
- **Usage is calculated from stored loads**, not kept in separate counters that could drift. An index on customer and week keeps the query small.
- **Flyway manages the schema**, and the same migration runs on H2 and PostgreSQL.

## Performance

In file mode, one thread processes the file line by line. This is deliberate: loads must be decided in chronological order, and responses keep the order of the input. The file is never held in memory as a whole.

Measured on a laptop (Apple M2 Max), with PostgreSQL in local Docker:

| Scenario | Result |
|---|---|
| One load on PostgreSQL | about 1.1 ms (p50), 1.4 ms (p99) |
| One thread on PostgreSQL | about 900 loads per second |
| File of 100,000 loads on H2, including startup | about 9 seconds |

Each load makes several database calls, so a database on another server would be slower.

Over HTTP, each request has its own thread. Loads for different customers run in parallel, and loads for one customer wait for each other at the row lock. This also holds for several application instances that share a database. If a file ever needs to be faster, lines can be split between threads by customer, which keeps each customer's order.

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
- **Resource exhaustion:** lines over 16,384 characters are skipped before parsing, the parser stops reading HTTP requests of about the same length, and JSON nesting is limited.
- **Logs:** the content of rejected lines and requests is never logged or returned, and IDs cannot contain line breaks or other control characters.
- **Supply chain:** the Gradle download is verified by checksum, and the CI job has read-only access.

In file mode the application opens no network port. The API has no authentication and listens only on `127.0.0.1`. Before real use, it needs authentication, a check that the caller may load funds for that customer, and HTTPS. The PostgreSQL setup needs a password from a secret store instead of the local default, TLS to the database, and a separate database user for the application without rights to change the schema.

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
- API tests send real HTTP requests on both databases, including simultaneous loads for one customer and every load of the provided file.
- End-to-end tests start the application with real files and compare the result with the provided output.

## Known limitations

- If the process is killed after a decision is saved but before its response is written, that response is missing from the output. The decision is still in `load_attempt`. Over HTTP, the client repeats the request and gets the stored decision.
- Waiting requests hold a database connection. Many simultaneous HTTP requests for one customer can use up the pool of 10 and delay other customers. A limit on requests per customer would prevent this.
- Stored timestamps are truncated to microseconds so database rounding cannot move a load into the next day.
- Appending to an output file without a final newline inserts a line separator before new responses.

# Velocity limits

A Spring Boot application that reads load attempts from a file, accepts or declines each one against the customer's velocity limits, and writes one JSON response per line.

## Quick start

Only Java 21 is needed. The database runs in memory.

```bash
./gradlew bootRun --args='--app.input=src/test/resources/test-data/provided/input.txt --app.output=output.txt'
```

This processes the file provided with the task. Compare the result with the expected output (the provided file has Windows line endings):

```bash
diff --strip-trailing-cr src/test/resources/test-data/provided/output.txt output.txt && echo OK
```

To run it as a JAR with your own files:

```bash
./gradlew bootJar
java -jar build/libs/venn-backend-1.0.0.jar --app.input=input.txt --app.output=output.txt
```

`--app.input` is required. Without `--app.output`, responses go to standard output. Logs always go to standard error.

The output file is written under a temporary name and renamed when the run succeeds, so a failed run leaves the previous file as it was. A run also fails if the file has invalid lines and not a single valid one, which usually means it is the wrong file.

## Rules

| Limit | Default | Property |
|---|---|---|
| Amount per day | $5,000 | `app.limits.daily-amount` |
| Amount per week | $20,000 | `app.limits.weekly-amount` |
| Loads per day | 3 | `app.limits.daily-count` |

The limits are in the currency set by `app.currency`, which is `CAD` by default.

- Each limit is the highest allowed value: exactly $5,000 in a day is accepted, $5,000.01 is declined.
- Days are in UTC and weeks start on Monday.
- A load ID is unique per customer. A repeated ID gets no response in the output file, even if the first attempt was declined.

### Assumptions

The task does not settle these points, so they are choices made here:

- **Only accepted loads count toward the limits.** The provided output confirms this for amounts. For the 3 loads per day it is an assumption, because the task says loads "performed".
- **Amounts are in Canadian dollars.** A load has only a `$` sign, which several currencies use, and Venn is a Canadian company. `app.currency` changes this.
- **Only that one currency is accepted.** A load may name it in an optional `currency` field, and any other code makes the line invalid. Amounts in different currencies cannot be added up, and separate limits per currency would let a customer get around them.
- **IDs are 1 to 64 digits**, as in the provided file, where the longest has 5.
- **A load time is between 2000-01-01 and now.** The provided file starts on that date, and a load cannot happen in the future.
- **Invalid lines get no response**, including loads of `$0.00`. They are logged and skipped, and their ID can be used again.
- **A numeric `id` or `customer_id` is read as text**, so `3` and `"3"` are the same ID. `load_amount` and `time` must be strings in the documented format.
- **`24:00:00` is accepted as midnight of the next day.** Java's ISO 8601 parser allows it, although RFC 3339 does not.
- **Late loads are checked against their own day and week.** The task says input is in chronological order, so this only defines what happens if that is ever not true.

## How it works

```
FileRunner -> JsonLinesProcessor -> FundLoadProcessingService -> FundLoadRepository -> database
                                    (one transaction, uses
                                     FundLoadValidator and VelocityLimits)
```

Each limit is one rule in the list in `VelocityLimits`, so a new limit is a new rule and not another branch. A limit over a new period also needs its total in `Usage`.

`FundLoadProcessingService` knows nothing about files, so another way of receiving loads, such as an HTTP API, can use the same decisions.

**Why these choices**

- **Money is a decimal with its currency**: `BigDecimal` in Java and `DECIMAL(19,4)` in the database. There are no rounding errors, and currencies with up to four decimal places fit.
- **Tables have numeric keys from sequences.** The IDs from the input are stored once, in unique columns, and everything else refers to the short numeric key.
- **Each load is decided in one transaction that locks the customer's row.** Two simultaneous loads for one customer cannot both use the same remaining limit, and different customers do not wait for each other. The file runner processes one load at a time, so the lock is for callers that run concurrently. The tests cover it.
- **Usage is calculated from stored loads**, not kept in separate counters that could drift. The day and the week are ranges of the load time, and an index on customer and time keeps the query small.
- **The database is H2 in memory**, as the task prefers. It needs no setup, and every run starts with an empty history, so running the same file again gives the same output.
- **`JdbcTemplate` with hand-written SQL**, not Spring Data. There are only a few statements, all in one class, so it shows exactly what runs, including the lock. Spring Data JDBC would add entity records and repository interfaces, `INSERT ... ON CONFLICT DO NOTHING` and the totals would still be SQL, and H2 would need `CASE_INSENSITIVE_IDENTIFIERS=TRUE`.
- **Flyway creates the tables** from a versioned SQL file. A later change of the schema is a new file, and the same tool works with other databases.

### Alternatives considered

| Alternative | Why not here | When I would choose it |
|---|---|---|
| Daily and weekly counters per customer | A second copy of the totals that must always match the stored loads | One customer has so many loads in a week that summing them becomes slow |
| Redis for counters or locks | One more system to run. It cannot be updated in the same transaction as the stored load. | A limit that may be slightly wrong, such as requests per second |
| `SERIALIZABLE` transactions without a lock | Conflicting transactions fail and must be retried, and every caller needs that retry code | Rules that read data of several customers, where there is no single row to lock |
| JPA | Two tables and a few queries, where the lock and the sum matter most and should be visible as SQL | Many related entities that are loaded, changed and saved |

## Performance

One thread processes the file line by line. This is deliberate: loads must be decided in chronological order, and responses keep the order of the input. The file is never held in memory as a whole.

On a laptop (Apple M2 Max), a file of 100,000 loads takes about 9 seconds including startup. Each load makes several database calls, so a database on another server would be slower.

If a file ever needs to be faster, lines can be split between threads by customer, which keeps each customer's order. The lock on the customer's row already makes this safe.

## Troubleshooting

Every decline is logged with the limit that caused it and the usage at that moment. The reason is also stored in `load_attempt.decline_reason`.

```
Load declined: customer_id=273, id=7528, reason=DAILY_AMOUNT_EXCEEDED, amount=5862.58, daily_amount=0, daily_count=0, weekly_amount=0
```

| Situation | Behaviour |
|---|---|
| Malformed JSON or invalid field, including damaged UTF-8 | The line is logged with its number and skipped. It gets no response. |
| Invalid lines and no valid one | The run fails with exit code 1, and the previous output file is kept. |
| Database or output file failure | Processing stops with the line number where available and exit code 1. The previous output file is kept. |
| Standard output cannot be written | Reported after the whole file is processed, with exit code 1. |
| Input missing or unreadable, output not a file or its folder missing or read-only, or input and output are the same file | The application fails before writing anything and names the wrong property. |
| Invalid limits, for example a weekly amount below the daily amount | The application does not start and names the wrong property. |

The last log line counts accepted, declined, duplicate and invalid loads.

## Security

- **SQL injection:** every query uses bound parameters. Test files put SQL into each field.
- **Ambiguous input:** JSON with a repeated field is rejected, so two systems cannot read different amounts from one line.
- **Resource exhaustion:** an amount has at most 15 digits before the point, checked before it is parsed, and JSON nesting, number length and string length are limited by the parser.
- **Logs:** the content of rejected lines is never logged, and IDs are digits only, so they cannot break a log line.
- **Supply chain:** the Gradle download is verified by checksum, and the CI job has read-only access.

The application opens no network port.

## Tests

```bash
./gradlew test
```

- In the provided file every decline is caused by the daily amount. The weekly limit and the daily count are never reached, so they have their own tests.
- Unit tests cover validation, limits, configuration and JSON handling.
- Behaviour tests run the real service with the database, including concurrent loads for one customer. They fail if the row lock is removed.
- Every file in `src/test/resources/test-data/input` is processed and compared with the file of the same name in `expected-output`. To add a case, add a pair of files; the tests pick it up and fail if one of the two is missing.
- Random loads are compared with a simple in-memory model, which also reaches the limits that the provided file does not.
- End-to-end tests start the application with real files. One of them processes the `input.txt` provided with the task and compares the result with the provided `output.txt`. Both files are in `src/test/resources/test-data/provided`.

## Known limitations

- History is lost when the process stops. A file that was interrupted must be processed again from the start. A process that is killed can leave a `.tmp` file next to the output.
- Real use needs a database that keeps its data, such as PostgreSQL. That means a different driver and connection settings, and running the tests on that database, because locking differs between databases. The application would also have to keep earlier responses, because loads from an earlier run would be duplicates.
- Stored timestamps are truncated to microseconds so database rounding cannot move a load into the next day.

# Venn Backend

A Java 21 and Spring Boot application that processes JSON Lines, checks load limits, and stores decisions in PostgreSQL using Spring JDBC.

## Start PostgreSQL

Install and start Docker Desktop or Docker Engine with Compose. From the project root, run

~~~bash
docker compose -f docker/docker-compose.yml up -d --build --wait
~~~

By default, the application connects to PostgreSQL at localhost:5432 using the database venn, user venn, and password venn_local. These settings are intended for local development.

You can override the settings with the VENN_DB_PORT, VENN_DB_NAME, VENN_DB_USER, and VENN_DB_PASSWORD environment variables. When running Java from IntelliJ, set the same values in the run configuration. The values must match those used when the database was first created.

To view the container status and logs or stop it, run

~~~bash
docker compose -f docker/docker-compose.yml ps
docker compose -f docker/docker-compose.yml logs postgres
docker compose -f docker/docker-compose.yml down
~~~

Data is stored in the named volume postgres-data and persists after down.

## Run the application

Java 21 is required. After starting PostgreSQL, run

~~~bash
./gradlew bootRun --args='--app.input=data/input.txt --app.output=actual-output.txt'
~~~

To build and run the JAR, use

~~~bash
./gradlew bootJar
java -jar build/libs/venn-backend-1.0.0.jar \
  --app.input=data/input.txt --app.output=actual-output.txt
~~~

In IntelliJ, open build.gradle as a Gradle project, refresh the Gradle dependencies, and run VennApplication. Set the working directory to the project root.

By default, the input is data/input.txt and the output goes to standard output. The value --app.output=- also selects standard output. Application logs go to stderr.

History persists in PostgreSQL between runs. When the same file is processed again, previously seen operations are skipped. Use a separate empty database for a full replay.

## Tests

With PostgreSQL running, execute

~~~bash
./gradlew test
~~~

The tests use a separate schema named venn_test in the local database. The database user must be allowed to create schemas. The tests clear the attempts table only in this schema. Sample files are in data.

## Processing rules

- The daily amount cannot exceed $5,000 and the weekly amount cannot exceed $20,000.
- At most three loads are accepted per day.
- Only accepted loads count toward the limits.
- Days are based on UTC and weeks start on Monday at 00:00 UTC.
- The operation key consists of customer_id and id. A duplicate produces no output line, even if the first attempt was declined.
- Lines are processed in their original order. Timestamps are assumed to be in ascending order.

## Design

FileRunner opens the files, and JsonLinesProcessor reads and writes lines. LoadValidator checks fields and calculates period boundaries. LoadProcessingService makes the decision in a transaction. LoadRepository stores the history in PostgreSQL. VelocityLimits contains the limit rules.

Amounts are stored as integer cents. Input amounts must use the format $123.45 with two decimal places and a positive value that fits in a long after conversion to cents. Identifiers remain strings of up to 255 characters. Timestamps are parsed as ISO 8601 timestamps.

A lock on one processing_lock row serializes the checks and saves in the shared database. The lock applies to all customers and limits throughput under high load.

An invalid line stops processing with its line number in the error message. Previously written responses remain in the output file. Blank lines are skipped. Amount and time are validated for new attempts. For duplicates with valid identifiers, the remaining fields are not validated after JSON parsing.

The schema is initialized at startup using schema.sql. Use migrations for future changes to the structure of an existing database.

# Migration Tool — Architecture & Code Documentation

**Java 8 · Apache Ant · Oracle → Oracle (JDBC + HikariCP)**

This document explains every core class in the codebase: its purpose, its fields and
methods, how it works internally, and how it fits into the overall pipeline.

---

## 1. High-Level Flow

```
MigrationController (entry point)
        │
        ▼
  AppContext.initialize()
        │  (loads config, opens DataSources, opens error log)
        ▼
  ServiceFactory.create(name, ctx)  ──►  AbstractService subclasses
        │
        ▼
  MigrationRunner.runStep1 / runStep2 / runAll
        │
        ▼
  AbstractService.run()
        │
        ├─ precondition()
        ├─ select()
        ├─ transform()
        ├─ save()
        └─ postflight()
```

Two entry points exist:

- **CLI mode** — `--step N --services A,B` → runs one step headlessly.
- **GUI mode** — no args → launches `MigrationUI` (Swing).

Both paths share the same `AppContext`, `ServiceFactory`, `MigrationRunner`, and service
classes. The UI is just a thin trigger around the same pipeline the CLI uses.

---

## 2. AppContext

**File:** `src/com/migration/AppContext.java`

The single dependency-injection object for the whole application. Every service
receives this object once (via constructor) and stores it as a field — no
parameters are passed through pipeline methods, no static state, no singleton.

### Fields

| Field | Type | Purpose |
|---|---|---|
| `source` | `DataSource` | Connection pool to the source Oracle DB |
| `target` | `DataSource` | Connection pool to the target Oracle DB |
| `props` | `Properties` | Raw contents of `config/app.properties` |
| `errorLog` | `ErrorLogWriter` | Shared CSV error logger (one file per run-day) |

All fields are `public final` — once built, an `AppContext` cannot change. This makes
it safe to share across services and threads (the Swing UI runs services on
background threads).

### `initialize()`

Static factory method — the *only* way to build an `AppContext`:

1. Loads `config/app.properties` via `loadProperties()`.
2. Creates `source`/`target` `DataSource` objects via `DataSourceProvider.create(...)`
   (currently commented out in the scaffold — placeholders are `null` until wired to
   real HikariCP pools).
3. Opens the `ErrorLogWriter` (creates/append to `logs/error_YYYYMMDD.csv`).
4. Registers a **JVM shutdown hook** that calls `errorLog.close()` — guarantees the
   CSV writer is flushed and closed even on `System.exit()` or Ctrl-C.
5. Returns a new immutable `AppContext`.

### `loadProperties()`

Reads `config/app.properties` from the working directory using a plain
`FileInputStream`. Any `IOException` is wrapped and rethrown as
`ConfigurationException` — a fatal, unrecoverable startup error (see §9).

**Why this design:** centralizing construction in one static method means there is
exactly one code path that can produce a valid `AppContext`. No partial/half-built
contexts can exist, and there's nothing to mock except this one object in tests.

---

## 3. Persistence Layer

### 3.1 DataSourceProvider

**File:** `src/com/migration/persistence/DataSourceProvider.java`

A static factory that builds a HikariCP connection pool from `Properties`, keyed by a
prefix (`"source"` or `"target"`).

```java
DataSourceProvider.create(props, "source")
DataSourceProvider.create(props, "target")
```

Reads these properties (prefix-qualified):

- `{prefix}.db.url`
- `{prefix}.db.username`
- `{prefix}.db.password`
- `{prefix}.db.pool.size` (default `5`)

Fixed Hikari settings, regardless of prefix:

- `autoCommit = false` — every service controls its own commit boundaries
  (important for `BatchInsertExecutor`'s batch-commit logic).
- `connectionTimeout = 30000` ms
- `maxLifetime = 1800000` ms (30 min) — recycles connections before Oracle/firewall
  idle-timeouts kill them.

**Why one method for both DBs:** source and target need identical pooling behavior
(same timeouts, same autoCommit policy) — only the credentials differ. Parameterizing
by prefix avoids duplicating the Hikari setup.

---

### 3.2 JdbcHelper

**File:** `src/com/migration/persistence/JdbcHelper.java`

Static utility for **read-side** JDBC operations. Three responsibilities:

#### `streamQuery(ds, sql, fetchSize, mapper, consumer)`

The core extraction primitive. Opens connection → statement → result set in a single
try-with-resources block, sets `Statement.setFetchSize(fetchSize)` (so the Oracle JDBC
driver fetches rows in chunks via a server-side cursor instead of materializing the
entire result set), then iterates:

```java
while (rs.next()) {
    consumer.accept(mapper.map(rs));
}
```

- `RowMapper<T>` — `T map(ResultSet rs)` — converts the current row into a domain
  object (e.g. `SampleMaster`).
- `RowConsumer<T>` — `void accept(T row)` — does something with that object (typically
  `rows.add(row)` into an in-memory `List` for batch processing downstream).

Both interfaces are `@FunctionalInterface`, so call sites pass lambdas. Any
`SQLException` anywhere in the loop is wrapped as `MigrationException` — a streaming
query failure is always treated as fatal for that service.

**Why streaming, not `ResultSet` → `List` conversion in one shot:** Oracle cursors with
a bounded fetch size keep memory flat regardless of table size — critical for
multi-million row master/transaction tables.

#### `queryCount(ds, sql)`

Runs a `SELECT COUNT(*)`-style query and returns `rs.getInt(1)`, or `0` if no row.
Used by `precondition()` (is the source empty?) and `postflight()` (did the target
receive the same row count?).

#### `loadSql(path)`

Loads a `.sql` file from the **classpath** (not the filesystem) via
`getClassLoader().getResourceAsStream(path)`. This works because `build.xml`'s
`compile` target copies `sql/**` into `build/classes`, so the SQL files end up
alongside the compiled `.class` files and inside the final JAR.

Reads the stream fully via a private `readAllBytes()` helper (manual byte-buffer loop —
no Java 9+ `InputStream.readAllBytes()`, since this is a Java 8 project), decodes as
UTF-8, and `.trim()`s the result. Throws `MigrationException` if the resource is
missing or unreadable.

---

### 3.3 BatchInsertExecutor

**File:** `src/com/migration/persistence/BatchInsertExecutor.java`

Static utility for **write-side** JDBC operations — the counterpart to
`JdbcHelper.streamQuery`.

```java
BatchInsertExecutor.execute(target, sql, rows, (ps, row) -> { ...bind ps from row... });
```

- `RowBinder<T>` — `void bind(PreparedStatement ps, T row)` — sets `?` placeholders
  from one domain object.
- `BATCH_SIZE = 500` — fixed batch size constant.

#### Algorithm

1. If `rows` is `null`/empty, return immediately (nothing to insert).
2. Open one connection + one `PreparedStatement` for the entire operation
   (try-with-resources).
3. For each row: call `binder.bind(ps, row)`, then `ps.addBatch()`.
4. Every 500 rows: `ps.executeBatch()` followed by `conn.commit()`.
5. After the loop: one final `executeBatch()` + `commit()` to flush the remainder
   (rows.size() % 500 rows that didn't reach a full batch).

Any `SQLException` becomes a `MigrationException`.

**Why commit every 500 rows instead of one giant transaction:** keeps Oracle UNDO/REDO
usage bounded for very large datasets, and means a failure partway through doesn't
lose *all* progress — though note there's no resume logic here, a mid-run failure still
surfaces as a `MigrationException` and aborts the service.

---

## 4. Pipeline Contract — AbstractService

**File:** `src/com/migration/service/AbstractService.java`

The template-method base class every migration service extends. Defines a **fixed
5-step pipeline** and a uniform error/logging contract.

### Fields

- `ctx` (`protected final AppContext`) — injected once via constructor.
- `log` (`protected final Logger`) — SLF4J logger scoped to the concrete subclass
  (`LoggerFactory.getLogger(getClass())`).

### `run()` — the template method (`final`, cannot be overridden)

```java
public final void run() {
    String serviceName = getClass().getSimpleName();
    LocalDateTime start = LocalDateTime.now();
    MigrationLogger migrationLogger = new MigrationLogger(ctx);
    try {
        precondition();
        select();
        transform();
        save();
        postflight();
        migrationLogger.logDone(serviceName, start);
    } catch (PreconditionException e) {
        // log + record as PRECONDITION failure, swallow — service is skipped
    } catch (Exception e) {
        // log + record as failure, then rethrow as MigrationException
    }
}
```

#### Step order (always this order, never configurable)

1. **`precondition()`** — sanity-check before doing any work (e.g. "is the source
   table empty?"). Throwing `PreconditionException` here means *this service* is
   skipped, but the `MigrationRunner` continues on to the next service in the list.
2. **`select()`** — pull rows from the source DB into an in-memory `List` (via
   `JdbcHelper.streamQuery`).
3. **`transform()`** — clean/validate/convert each row in place using
   `TransformUtils`, writing any per-field errors to `ctx.errorLog`.
4. **`save()`** — batch-insert the transformed rows into the target DB (via
   `BatchInsertExecutor`).
5. **`postflight()`** — verify the target row count matches expectations; log a
   warning (not an error) on mismatch.

#### Exception handling contract

| Exception thrown by any step | Effect |
|---|---|
| `PreconditionException` | Logged as `WARN`, recorded in `migration_log` as `FAILED` with reason `PRECONDITION: ...`. **Swallowed** — `run()` returns normally. Runner proceeds to the next service. |
| Any other `Exception` | Logged as `ERROR`, recorded in `migration_log` as `FAILED` with the exception message. **Rethrown** wrapped as `MigrationException` — this propagates up and (in the runner) would stop processing of the remaining services in that step. |
| No exception | Recorded in `migration_log` as `DONE`. |

**Why `run()` is `final`:** the pipeline order and error-handling/logging behavior must
be identical for every service — subclasses can only customize the *content* of each
step, never the *sequence* or *error contract*. This is what makes
`MigrationRunner.runServices()` able to treat every service uniformly.

---

## 5. Sample Services (Reference Implementation)

Both sample services follow **the exact same shape** — they're templates for any
future service. Only table names, SQL files, and field mappings differ.

### 5.1 SampleMasterService (Step 1)

**File:** `src/com/migration/service/master/SampleMasterService.java`

- **State:** `private List<SampleMaster> rows = new ArrayList<>();` — shared mutable
  state across the pipeline steps (select fills it, transform mutates it in place,
  save reads it).

- **`precondition()`** — runs `SELECT COUNT(*) FROM sample_master_table` against
  `ctx.source`. If `count == 0`, throws `PreconditionException` (service skipped).

- **`select()`** — loads `sql/master/sample_master_select.sql`, streams the result set
  via `JdbcHelper.streamQuery(ctx.source, sql, 500, mapper, row -> rows.add(row))`. The
  mapper builds a `SampleMaster` from columns `id`, `code`, `name`, `created_date`
  (converted from `java.sql.Date` to `LocalDate`, with a null check).

- **`transform()`** — for each row:
  - `trim()` on `code` and `name`.
  - `rejectIfNull()` on `id` and `code` — if either is blank, the field is set to
    `null` *and* an `ErrorLogRecord` (rule `NOTNULL_001`) is written to
    `ctx.errorLog`. Note: the row itself is **not removed** from `rows` — it still
    gets inserted (with `null` in that column), the error log is purely a side-channel
    audit trail.

- **`save()`** — loads `sql/master/sample_master_insert.sql`, calls
  `BatchInsertExecutor.execute(ctx.target, sql, rows, binder)`. The binder sets 4
  `PreparedStatement` parameters: `id`, `code`, `name`, `created_date` (converted back
  to `java.sql.Date`, or `null`).

- **`postflight()`** — runs `SELECT COUNT(*) FROM target_sample_master`, compares
  against `rows.size()`. Mismatch → `log.warn(...)` only (non-fatal).

### 5.2 SampleTransactionService (Step 2)

**File:** `src/com/migration/service/transaction/SampleTransactionService.java`

Identical structure, different domain:

- Table: `sample_transaction_table` → `target_sample_transaction`
- Model: `SampleTransaction` (`id`, `masterId`, `description`, `transactionDate`)
- SQL files: `sql/transaction/sample_transaction_select.sql` /
  `sample_transaction_insert.sql`
- `transform()` trims `description`, and `rejectIfNull`s `id` and `masterId` (the FK
  reference to the master record).

**Why two near-identical classes instead of one generic service:** each migration
target has its own table names, column mappings, and validation rules that don't
generalize cleanly across a switch/config — keeping each service as a concrete,
readable class makes the per-table logic auditable at a glance and easy to copy as a
template for new tables.

---

## 6. Orchestration Layer

### 6.1 ServiceConstants

**File:** `src/com/migration/registry/ServiceConstants.java`

A non-instantiable holder for string constants identifying each service:

```java
SAMPLE_MASTER_SERVICE      = "SampleMasterService"
SAMPLE_TRANSACTION_SERVICE = "SampleTransactionService"
```

These strings are the single source of truth used by the CLI (`--services` argument),
`ServiceFactory`'s switch, and `MigrationUI`'s checkbox labels — keeping them in one
place avoids typos causing silent mismatches between UI labels and factory cases.

### 6.2 ServiceFactory

**File:** `src/com/migration/registry/ServiceFactory.java`

```java
public static AbstractService create(String name, AppContext ctx)
```

A `switch` on the service-name string. Each case `new`s up the corresponding concrete
service, passing in the shared `AppContext`. An unrecognized name throws
`ConfigurationException` (fatal — bad input from CLI args or a stale UI checkbox should
crash loudly, not silently no-op).

**Why a switch instead of reflection/a Map:** explicit and IDE-navigable — "find usages"
on a constructor works, and adding a new service is a one-line, compile-checked
addition.

### 6.3 MigrationRunner

**File:** `src/com/migration/runner/MigrationRunner.java`

Deliberately "dumb" — it has **no knowledge** of what a service does, only that it has
a `run()` method.

```java
runStep1(List<AbstractService> services)   // logs START/DONE, calls runServices()
runStep2(List<AbstractService> services)   // same
runAll(step1, step2)                       // runStep1(step1) then runStep2(step2)
private runServices(services)             // for each: log START, service.run(), log DONE
```

All methods are `static`; the class has a private no-op constructor (`private
MigrationRunner() {}`) — it's purely a namespace for these utilities, never
instantiated.

**Why the runner doesn't build the service list itself:** keeps "which services are
selected" (a UI/CLI concern) decoupled from "how to execute a list of services" (an
orchestration concern). The caller (UI or CLI) decides *what* to run; the runner only
decides *how* to run it (sequentially, with start/done logging per service and per
step).

---

## 7. Transform Layer

### 7.1 TransformRule

**File:** `src/com/migration/transform/TransformRule.java`

An `enum` cataloguing every validation/transformation rule that can produce an error
log entry:

| Constant | Code | Description |
|---|---|---|
| `TRIM_001` | `TRIM_001` | Trim whitespace |
| `TOINT_001` | `TOINT_001` | Convert to integer |
| `TODATE_001` | `TODATE_001` | Convert to date |
| `ENCODING_001` | `ENCODING_001` | Fix encoding |
| `NOTNULL_001` | `NOTNULL_001` | Not null check |
| `ZEROPAD_001` | `ZEROPAD_001` | Zero pad |
| `MAXLEN_001` | `MAXLEN_001` | Max length truncate |

Each constant carries a `code` (machine-readable, written to the CSV) and a
human-readable `ruleName`. `ErrorLogRecord.Builder.rule(TransformRule)` copies
`code`, `ruleName`, **and** `name()` (the enum constant's own name, e.g.
`"NOTNULL_001"`) into the record's `ruleCode`, `ruleName`, and `errorEnum` columns
respectively — one call sets three CSV columns consistently.

### 7.2 TransformUtils

**File:** `src/com/migration/transform/TransformUtils.java`

Static, stateless transformation helpers. **Contract: never throw — on failure, log a
warning, write an `ErrorLogRecord`, and return `null`.** This lets `transform()` apply
each rule unconditionally without try/catch noise; a failed field simply becomes
`null` in the row and is recorded in the audit CSV.

| Method | Behavior on success | Behavior on failure |
|---|---|---|
| `trim(value)` | `value.trim()`, or `null` if input `null` | n/a — cannot fail |
| `toInt(svc, table, field, value, errorLog)` | `Integer.parseInt(value.trim())` | catches `NumberFormatException`, logs `TOINT_001`, returns `null` |
| `toDate(svc, table, field, value, pattern, errorLog)` | delegates to `DateUtils.parse(value, pattern)` | catches `DateTimeParseException`, logs `TODATE_001`, returns `null` |
| `fixEncoding(value)` | re-encodes `value` from `MS932` bytes → `UTF-8` string (fixes mojibake from Shift-JIS sources) | falls back to returning the original `value` unchanged if `UnsupportedEncodingException` (practically never, both charsets are always available) |
| `rejectIfNull(svc, table, field, value, errorLog)` | returns `value` unchanged if non-blank | if `null`/blank: logs `NOTNULL_001`, returns `null` |
| `zeroPad(value, length)` | delegates to `StringUtils.leftPad(value.trim(), length, '0')` | n/a — cannot fail |
| `truncate(value, maxLength)` | returns `value` unchanged if `length <= maxLength`, else `value.substring(0, maxLength)` | n/a — cannot fail |

Every fallible method takes `serviceName`, `tableName`, `fieldName`, and `errorLog` so
the resulting `ErrorLogRecord` is fully attributable — when a CSV row says
`"SampleMasterService,...,sample_master_table,code,...,NOTNULL_001,..."` you know
exactly which service, table, column, and rule produced it.

---

## 8. Error Logging

### 8.1 ErrorLogRecord

**File:** `src/com/migration/error/ErrorLogRecord.java`

An immutable value object representing one row of the error CSV, built via a
**Builder** (`ErrorLogRecord.Builder`).

Fields: `serviceName`, `uniqueId`, `tableName`, `fieldName`, `actualValue`, `ruleCode`,
`ruleName`, `errorEnum`, `sourceRow`, and `timestamp` (auto-set to
`LocalDateTime.now()` at construction — **not** settable via the builder).

Builder methods are individually settable except `rule(TransformRule)`, which sets
`ruleCode`, `ruleName`, and `errorEnum` together from one enum constant (see §7.1).
All string fields default to `""` if never set.

#### `toCsvLine()`

Joins all 10 fields with commas, after passing each through `escape()`:

```java
private String escape(String value) {
    if (value == null) return "";
    if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
    return value;
}
```

Standard RFC-4180-style CSV escaping: wraps the value in double quotes and doubles any
embedded quotes if the value contains a comma, quote, or newline. `null` values become
empty string (not the literal `"null"`).

### 8.2 ErrorLogWriter

**File:** `src/com/migration/error/ErrorLogWriter.java`

Manages **one CSV file per calendar day** for the entire application run.

#### `open()` (static factory)

1. Computes today's date as `yyyyMMdd`.
2. Ensures `logs/` directory exists (`mkdirs()` if not).
3. Opens `logs/error_{date}.csv` in **append mode** (`new FileWriter(file, true)`).
4. If the file is brand new (`file.length() == 0`), writes the header row:
   ```
   service_name,unique_id,table_name,field_name,actual_value,rule_code,rule_name,error_enum,source_row,timestamp
   ```
5. Wraps in a `BufferedWriter` and returns a new `ErrorLogWriter`.

#### `write(record)` — `synchronized`

Writes `record.toCsvLine()` + newline, then **flushes immediately**. `synchronized`
because multiple services (and potentially multiple threads, since the Swing UI runs
each step on its own background thread) may call this concurrently — the lock
serializes writes so lines never interleave mid-row. Any `IOException` is caught and
logged as a `WARN` (a logging failure must never abort a migration).

#### `close()`

Flushes and closes the underlying writer. Called exactly once, from the shutdown hook
registered in `AppContext.initialize()` — guarantees the file is properly closed even
if the JVM exits abnormally mid-run.

**Why one file per day instead of one per run:** every service across every run on a
given day appends to the same file, giving a single daily audit trail without the
caller needing to manage file handles or filenames — `AppContext` opens it once,
everything funnels through `ctx.errorLog`.

---

## 9. Exceptions

**Files:** `src/com/migration/exception/{MigrationException, PreconditionException,
ConfigurationException}.java`

All three are plain `RuntimeException` subclasses (message + optional cause
constructors, nothing else) — but each has a **distinct meaning in the control flow**:

| Exception | Meaning | Who catches it | Effect |
|---|---|---|---|
| `PreconditionException` | "This specific service should not run right now" (e.g. empty source table) | `AbstractService.run()` | That service is skipped; logged as `FAILED`/`PRECONDITION:...` in `migration_log`; **runner continues** to the next service |
| `MigrationException` | "Something went wrong during select/transform/save/postflight, or in a persistence helper" | `AbstractService.run()` (re-wraps), then propagates to caller | Logged as `FAILED` in `migration_log`; **rethrown** — stops further processing in that step unless the caller (UI) catches it |
| `ConfigurationException` | "The application itself is misconfigured" (bad properties file, unknown service name, bad CLI args, unknown truncate group) | Nobody — propagates to `main()` | Fatal — crashes immediately. There's no sensible way to "skip" a configuration error |

**Why three separate types instead of one with an error code:** the type itself *is*
the routing decision — `catch (PreconditionException e)` vs `catch (Exception e)` in
`AbstractService.run()` is a one-line `instanceof`-free dispatch, and
`ConfigurationException` deliberately has **no catch block anywhere** in the codebase,
so it always surfaces as an unhandled exception with a full stack trace at startup.

---

## 10. Migration Job Logging — MigrationLogger

**File:** `src/com/migration/log/MigrationLogger.java`

Writes one row per service-run attempt into the **target database's** `migration_log`
table — a durable, queryable audit trail (separate from the per-field CSV error log).

```sql
INSERT INTO migration_log
  (service_name, status, started_at, finished_at, duration_ms, error_message)
VALUES (?, ?, ?, ?, ?, ?)
```

### Connection strategy

Unlike everything else, `MigrationLogger` does **not** use the HikariCP pool
(`ctx.target`). Instead its constructor reads `target.db.url` / `username` / `password`
directly from `ctx.props` and, on every call to `logDone`/`logFailed`, opens a brand
new `DriverManager.getConnection(...)` with `autoCommit(true)`, writes one row, and
closes it.

**Why bypass the pool:** if the migration failed *because* the connection pool is
exhausted or broken, logging the failure through that same pool could itself fail or
deadlock. A separate, always-autocommit, throwaway connection guarantees the audit
record can be written independently of the pool's health.

### `logDone(serviceName, start)` / `logFailed(serviceName, start, errorMessage)`

Both delegate to private `writeLog(serviceName, status, start, errorMessage)`:

- Computes `durationMs = ChronoUnit.MILLIS.between(start, now)`.
- `errorMessage` is truncated to 512 chars (matches the `VARCHAR2(512)` column).
- **Never throws** — any `Exception` (connection failure, SQL error, whatever) is
  caught and logged as `WARN`. A broken audit-log write must never mask or replace the
  real migration result.

### Target table DDL (for reference / README)

```sql
CREATE TABLE migration_log (
    service_name  VARCHAR2(128),
    status        VARCHAR2(16),
    started_at    TIMESTAMP,
    finished_at   TIMESTAMP,
    duration_ms   NUMBER,
    error_message VARCHAR2(512),
    PRIMARY KEY (service_name, started_at)
);
```

Primary key on `(service_name, started_at)` means each run of a given service gets its
own row — re-running `SampleMasterService` doesn't overwrite history, it adds a new
entry with a new `started_at`.

---

## 11. Maintenance — Truncate Tables

### 11.1 TruncateRegistry

**File:** `src/com/migration/maintenance/TruncateRegistry.java`

A static, non-instantiable lookup of which tables belong to which "group":

```java
MASTER_TABLES      = ["target_sample_master"]
TRANSACTION_TABLES = ["target_sample_transaction"]
ALL_TABLES         = TRANSACTION_TABLES + MASTER_TABLES   // transaction first!
```

`getTablesForGroup(group)` — case-insensitive switch on `"MASTER"`, `"TRANSACTION"`,
`"ALL"`; anything else throws `ConfigurationException`.

**Why `ALL` orders transaction tables before master tables:** this is the **FK-safe
truncate order** — transaction rows reference master rows via foreign key
(`SampleTransaction.masterId` → `SampleMaster.id`), so child tables must be emptied
before parent tables to avoid FK constraint violations during `TRUNCATE`.

### 11.2 TruncateService

**File:** `src/com/migration/maintenance/TruncateService.java`

```java
new TruncateService(ctx).truncate("ALL")
```

For each table returned by `TruncateRegistry.getTablesForGroup(group)`:

1. Logs `"Truncating table: {table}"`.
2. Opens a connection from `ctx.target`, sets `setAutoCommit(true)` **on that
   connection** (overriding the pool's default `autoCommit=false` from
   `DataSourceProvider`), runs `TRUNCATE TABLE {table}`, then closes the connection
   (returns it to the pool).
3. Logs `"Truncated: {table}"`.

Any `SQLException` → `MigrationException`, which aborts the whole truncate operation
(no partial-continue — if one table fails to truncate, the operation stops, since
remaining tables may have FK dependencies on the failed one).

**Why per-connection autoCommit override instead of changing the pool default:**
`TRUNCATE` is DDL and auto-commits in Oracle regardless, but setting it explicitly here
keeps the intent clear and avoids relying on driver-specific implicit-commit behavior —
plus it means this is the *only* place in the codebase where autoCommit deviates from
the pool's `false` default, making that deviation easy to spot.

---

## 12. Model Classes

**Files:** `src/com/migration/model/{SampleMaster, SampleTransaction}.java`

Plain data carriers, annotated with Lombok (`@Data @NoArgsConstructor
@AllArgsConstructor`) — generates getters/setters/`equals`/`hashCode`/`toString` and
both a no-arg and all-args constructor.

```java
SampleMaster:      id, code, name, createdDate (LocalDate)
SampleTransaction: id, masterId, description, transactionDate (LocalDate)
```

`SampleTransaction.masterId` is the foreign key linking a transaction to its parent
`SampleMaster.id` — this relationship is what drives the FK-safe ordering in
`TruncateRegistry` (§11.1).

---

## 13. General Utilities

### 13.1 DateUtils

**File:** `src/com/migration/util/DateUtils.java`

Two static methods, both pattern-driven via `DateTimeFormatter`:

- `parse(value, pattern)` — `null`/blank input → `null`; otherwise
  `LocalDate.parse(value.trim(), formatter)`. Throws `DateTimeParseException` on bad
  input (caught upstream by `TransformUtils.toDate`, which converts it into a
  `TODATE_001` error-log entry).
- `format(date, pattern)` — `null` input → `null`; otherwise formats the date with the
  given pattern.

### 13.2 StringUtils

**File:** `src/com/migration/util/StringUtils.java`

- `isBlank(value)` — `null` or all-whitespace → `true`.
- `trimToNull(value)` — trims, then converts empty string to `null` (useful for
  normalizing "" vs `null` from JDBC reads before validation).
- `leftPad(value, length, padChar)` — manual left-padding (no Apache Commons
  dependency). `null` input treated as `""`. If already `>= length`, returned
  unchanged. Used by `TransformUtils.zeroPad`.

---

## 14. User Interface — MigrationUI

**File:** `src/com/migration/ui/MigrationUI.java`

A Swing GUI that mirrors the CLI's capabilities. **No log panel** — logging goes to
`logs/migration.log` (via logback) and the CSV error log; the UI only shows
high-level progress.

### Layout

```
┌─────────────────────────────────────────┐
│           Migration Tool                │
├─────────────────────────────────────────┤
│ STEP 1 — Master Data                    │
│ ☑ SampleMasterService                   │
│ [Select All] [Clear All] [▶ Run Step 1] │
├─────────────────────────────────────────┤
│ STEP 2 — Transaction Data               │
│ ☑ SampleTransactionService              │
│ [Select All] [Clear All] [▶ Run Step 2] │
├─────────────────────────────────────────┤
│ STEP 3 — Post Processing                │
│ [▶ Run Step 3]                          │
├─────────────────────────────────────────┤
│ [ Clean Data ]        [ ▶ Run All ]     │
├─────────────────────────────────────────┤
│ Status: Ready                           │
└─────────────────────────────────────────┘
```

500×~520px fixed-size, non-resizable window. Run-step buttons (130–140px), Select
All/Clear All (90–100px), color-coded action buttons (Run Step = dark gray, Clean Data
= red, Run All = green), and a one-line status bar pinned to the bottom.

### Key fields

- `cbSampleMaster`, `cbSampleTransaction` — checkboxes, hardcoded to
  `ServiceConstants.SAMPLE_MASTER_SERVICE` / `SAMPLE_TRANSACTION_SERVICE` labels.
- `btnStep1`, `btnStep2`, `btnStep3`, `btnRunAll`, `btnCleanData` — the five action
  buttons, each independently disable/enable-able.
- `statusBar` — `JLabel`, updated to e.g. `"✔ Step 1 completed — 14:32:05"`.

### Action handlers

Each `onRunStepN()` / `onRunAll()` / `onCleanData()`:

1. **Builds** the relevant `List<AbstractService>` via `ServiceFactory.create(...)`,
   based on which checkboxes are checked (Step 1/2/Run All only).
2. If nothing is selected → warning dialog, abort.
3. Shows a **confirmation dialog** (`JOptionPane.showConfirmDialog`) describing what
   will run. Run All's dialog lists every selected service per step; Clean Data's
   dialog warns it will truncate target tables.
4. On confirm → `runInBackground(triggerButton, task, label)`.

`onRunStep3()` calls `executePostProcessing()` — a **direct DB update with no service
pipeline and no checkboxes** (per spec, Step 3 is not part of the
precondition/select/transform/save/postflight contract). Currently a placeholder
no-op statement (`UPDATE target_sample_master SET code = code WHERE 1 = 0`) marked for
real post-processing SQL later.

### `runInBackground(triggerButton, task, label)`

The thread-safety backbone of the UI:

1. `setAllRunButtonsEnabled(false)` — disables **all** run buttons, both checkboxes,
   Clean Data, and Run All (prevents overlapping migrations).
2. Sets `triggerButton`'s text to `"⟳ Running..."` and disables it.
3. Spawns a `new Thread(...)` (not the Swing Event Dispatch Thread) that:
   - Runs `task.run()` — the actual `MigrationRunner.runStepX(...)` /
     `runAll(...)` / `TruncateService.truncate(...)` / `executePostProcessing()` call.
   - **On success:** via `SwingUtilities.invokeLater` — sets button text to `"✔
     Done"`, re-enables everything, updates `statusBar` to
     `"✔ {label} completed — HH:mm:ss"`, and starts a 3-second `Timer` that resets the
     button text back to its default label.
   - **On exception:** via `SwingUtilities.invokeLater` — resets button text to
     default, re-enables everything, and shows an error `JOptionPane`. Status bar is
     **not** updated on failure (it only ever reflects the *last completed* action).

**Why a raw `Thread` instead of `SwingWorker`:** the spec calls for simple
disable-during-run / done-after semantics with no progress reporting — a `Thread` +
`invokeLater` for the two terminal outcomes (success/failure) is the minimal
correct solution; `SwingWorker`'s `publish`/`process` machinery would be unused
ceremony here.

### `setAllRunButtonsEnabled(enabled)`

Single source of truth for the "is something running?" UI state — toggles all five
buttons **and** both checkboxes together. Always called inside
`SwingUtilities.invokeLater` (it's invoked from both the EDT and background threads).

### `defaultLabel(button)`

Maps each button back to its idle-state label (`"▶ Run Step 1"`, `"Clean Data"`, etc.)
— used by the 3-second reset `Timer` and by the failure path.

---

## 15. Entry Point — MigrationController

**File:** `src/com/migration/controller/MigrationController.java`

```java
public static void main(String[] args) {
    AppContext ctx = AppContext.initialize();
    if (args.length > 0) {
        runCli(ctx, args);
        System.exit(0);
    } else {
        SwingUtilities.invokeLater(() -> new MigrationUI(ctx).show());
    }
}
```

One `AppContext` is built regardless of mode — both CLI and GUI share identical
config loading, DataSources, and error logging.

### `runCli(ctx, args)`

Minimal hand-rolled argument parser supporting exactly:

```
--step <1|2> --services <ServiceA,ServiceB,...>
```

- `--step` value must parse as an `int`; non-numeric → `ConfigurationException`.
- `--services` value is split on `,` (whitespace around names is trimmed when each
  service is created).
- If `step < 1` or no services were given → `ConfigurationException` with a usage
  message.
- Each service name is resolved via `ServiceFactory.create(name.trim(), ctx)` — an
  unknown name throws `ConfigurationException` from the factory itself.
- Dispatches to `MigrationRunner.runStep1(services)` or `runStep2(services)`; any
  other step number → `ConfigurationException`.

Note: `runCli` cannot drive `runAll` or the truncate/post-processing operations — those
are GUI-only actions in this version.

**Why `System.exit(0)` only in CLI mode:** the GUI must keep the JVM alive for the
Swing event loop (and the `AppContext` shutdown hook still fires on window close via
`EXIT_ON_CLOSE`); CLI mode runs synchronously to completion and should terminate
cleanly and immediately afterward.

---

## 16. Configuration Files

### `config/app.properties`

```properties
source.db.url=jdbc:oracle:thin:@//localhost:1521/SOURCEDB
source.db.username=source_user
source.db.password=source_pass
source.db.pool.size=5

target.db.url=jdbc:oracle:thin:@//localhost:1521/TARGETDB
target.db.username=target_user
target.db.password=target_pass
target.db.pool.size=5
```

Consumed by `AppContext.loadProperties()` → `DataSourceProvider.create()` (per-DB
HikariCP pools) and directly by `MigrationLogger` (target credentials, bypassing the
pool — see §10).

### `config/logback.xml`

- Console appender pattern: `%d{HH:mm:ss.SSS} [%-5level] %logger{36} - %msg%n`
- Rolling file appender → `logs/migration.log`
- Root logger level: `INFO`

All `LoggerFactory.getLogger(...)` calls throughout the codebase (one per class, named
after that class) inherit this configuration.

---

## 17. SQL Files

Each service owns exactly two `.sql` files, loaded at runtime via
`JdbcHelper.loadSql(path)` (classpath resource, copied in by the Ant `compile` target):

```
sql/master/sample_master_select.sql       → SELECT id, code, name, created_date FROM sample_master_table
sql/master/sample_master_insert.sql       → INSERT INTO target_sample_master (...) VALUES (?,?,?,?)
sql/transaction/sample_transaction_select.sql → SELECT ... FROM sample_transaction_table
sql/transaction/sample_transaction_insert.sql → INSERT INTO target_sample_transaction (...) VALUES (?,?,?,?)
```

Table/column names are intentionally dummy/sample — this is structural scaffolding;
real services follow the same SQL-file-per-direction pattern with real names.

---

## 18. Build — build.xml (Apache Ant)

| Target | Depends on | Produces |
|---|---|---|
| `clean` | — | deletes `build/` and `dist/` |
| `compile` | — | compiles `src/**/*.java` to `build/classes`, copies `config/**` (except `app.properties`) and `sql/**` into `build/classes` |
| `jar` | `compile` | thin jar (`dist/migration-tool.jar`) — classes + resources only, no dependencies |
| `dist` | `compile` | **fat jar** — `compile` output + every jar in `lib/` merged via `<zipgroupfileset>`, with `Main-Class: com.migration.controller.MigrationController` in the manifest |

`lib/` contains (user-supplied, not generated): HikariCP, SLF4J API, Logback
(classic + core), Lombok, ojdbc8. `ant dist` is the normal "build me a runnable jar"
command — `java -jar dist/migration-tool.jar [args]`.

---

## 19. End-to-End Example — Running Step 1

1. `java -jar dist/migration-tool.jar --step 1 --services SampleMasterService`
2. `MigrationController.main` → `AppContext.initialize()` → config loaded, pools
   created, `logs/error_YYYYMMDD.csv` opened, shutdown hook registered.
3. `runCli` parses `step=1`, `services=["SampleMasterService"]`.
4. `ServiceFactory.create("SampleMasterService", ctx)` → `new SampleMasterService(ctx)`.
5. `MigrationRunner.runStep1([service])` → logs `=== Step 1 START ===`, calls
   `runServices([service])`.
6. `service.run()`:
   - `precondition()` — counts `sample_master_table`; if `0`, throws
     `PreconditionException`, logged + recorded as `FAILED`/`PRECONDITION`, `run()`
     returns.
   - `select()` — streams all rows into `rows` (List<SampleMaster>).
   - `transform()` — trims `code`/`name`; nulls out + logs any row missing `id` or
     `code` to the CSV.
   - `save()` — batch-inserts `rows` into `target_sample_master`, 500 at a time.
   - `postflight()` — compares target row count to `rows.size()`, warns on mismatch.
   - On full success → `migrationLogger.logDone("SampleMasterService", start)` writes
     a `DONE` row to `migration_log` in the target DB.
7. `MigrationRunner` logs `=== Step 1 DONE ===`.
8. `MigrationController` calls `System.exit(0)`.

If run from the **Swing UI** instead, steps 3–7 happen on a background thread spawned
by `runInBackground`, with the button/status-bar updates described in §14 marking
progress, and the JVM stays alive afterward for further UI interaction.

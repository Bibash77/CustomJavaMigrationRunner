# Migration Tool — Claude Code Instructions

## Overview

Java 8 data migration tool. Apache Ant build. Oracle to Oracle via JDBC + HikariCP.
No Spring. No Lombok. Plain Java only.

Generate every file completely. No placeholders except inside sample service pipeline methods.

---

## Build

- **Build tool:** Apache Ant
- **Output:** fat JAR via `ant dist`
- **build.xml targets:** `compile`, `jar`, `dist`, `clean`
- **Dependencies in `lib/`** (user drops jars here — do not generate):
  - hikaricp-4.0.3.jar
  - slf4j-api-1.7.36.jar
  - logback-classic-1.2.11.jar
  - logback-core-1.2.11.jar
  - lombok-1.18.24.jar
  - ojdbc8.jar

---

## Project Structure

```
migration-tool/
├── build.xml
├── README.md
├── CLAUDE.md
├── config/
│   ├── app.properties
│   └── logback.xml
├── lib/
├── sql/
│   ├── master/
│   │   ├── sample_master_select.sql
│   │   └── sample_master_insert.sql
│   └── transaction/
│       ├── sample_transaction_select.sql
│       └── sample_transaction_insert.sql
└── src/com/migration/
    ├── AppContext.java
    ├── controller/
    │   └── MigrationController.java
    ├── ui/
    │   └── MigrationUI.java
    ├── runner/
    │   └── MigrationRunner.java
    ├── registry/
    │   ├── ServiceFactory.java
    │   └── ServiceConstants.java
    ├── service/
    │   ├── AbstractService.java
    │   ├── master/
    │   │   └── SampleMasterService.java
    │   └── transaction/
    │       └── SampleTransactionService.java
    ├── persistence/
    │   ├── DataSourceProvider.java
    │   ├── JdbcHelper.java
    │   └── BatchInsertExecutor.java
    ├── transform/
    │   ├── TransformUtils.java
    │   └── TransformRule.java
    ├── maintenance/
    │   ├── TruncateService.java
    │   └── TruncateRegistry.java
    ├── log/
    │   └── MigrationLogger.java
    ├── error/
    │   ├── ErrorLogWriter.java
    │   └── ErrorLogRecord.java
    ├── exception/
    │   ├── MigrationException.java
    │   ├── PreconditionException.java
    │   └── ConfigurationException.java
    ├── model/
    │   ├── SampleMaster.java
    │   └── SampleTransaction.java
    └── util/
        ├── DateUtils.java
        └── StringUtils.java
```

---

## Architecture Decisions

### AppContext
- Single initializer, returns one immutable object
- No static fields. No singleton. No MigrationContext. No AppConfig.
- Holds everything services need

```java
public class AppContext {
    public final DataSource source;
    public final DataSource target;
    public final Properties props;
    public final ErrorLogWriter errorLog;

    private AppContext(DataSource source, DataSource target,
                       Properties props, ErrorLogWriter errorLog) { ... }

    public static AppContext initialize() {
        // load config/app.properties
        // create source DataSource via DataSourceProvider
        // create target DataSource via DataSourceProvider
        // create ErrorLogWriter (opens CSV file)
        // register shutdown hook to close ErrorLogWriter
        // return new AppContext(...)
    }
}
```

- Services receive AppContext in constructor, store as field
- Nothing is passed on pipeline method calls

---

### DataSourceProvider

```java
public static DataSource create(Properties props, String prefix) {
    // prefix = "source" or "target"
    HikariConfig config = new HikariConfig();
    config.setJdbcUrl(props.getProperty(prefix + ".db.url"));
    config.setUsername(props.getProperty(prefix + ".db.username"));
    config.setPassword(props.getProperty(prefix + ".db.password"));
    config.setMaximumPoolSize(Integer.parseInt(
        props.getProperty(prefix + ".db.pool.size", "5")));
    config.setAutoCommit(false);
    config.setConnectionTimeout(30000);
    config.setMaxLifetime(1800000);
    return new HikariDataSource(config);
}
```

---

### config/app.properties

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

---

### AbstractService — pipeline contract

Pipeline: `precondition → select → transform → save → postflight`

- AppContext injected via constructor, stored as field
- No parameters on any pipeline method
- Each step is a protected method, called in order by `run()`
- On `PreconditionException`: log and abort that service only — runner continues to next
- On any other exception: log error, throw `MigrationException`

```java
public abstract class AbstractService {
    protected final AppContext ctx;
    protected final Logger log = LoggerFactory.getLogger(getClass());

    protected AbstractService(AppContext ctx) {
        this.ctx = ctx;
    }

    public final void run() {
        // call precondition, select, transform, save, postflight in order
        // handle PreconditionException and general exceptions as described
    }

    protected abstract void precondition();
    protected abstract void select();
    protected abstract void transform();
    protected abstract void save();
    protected abstract void postflight();
}
```

---

### MigrationRunner

- Receives `List<AbstractService>` — caller builds instances, runner just iterates
- Runner is dumb: iterate list, call `service.run()`, log start and done per service
- Static step methods

```java
public class MigrationRunner {
    public static void runStep1(List<AbstractService> services) { ... }
    public static void runStep2(List<AbstractService> services) { ... }
    public static void runAll(List<AbstractService> step1,
                              List<AbstractService> step2) { ... }
}
```

---

### ServiceFactory

- Switch/case on service name string constant
- Returns new service instance with AppContext
- Throws `ConfigurationException` for unknown name

---

### ServiceConstants

```java
public static final String SAMPLE_MASTER_SERVICE      = "SampleMasterService";
public static final String SAMPLE_TRANSACTION_SERVICE = "SampleTransactionService";
```

---

### JdbcHelper — cursor streaming

Oracle cursor-based streaming. Never loads full result into memory.

```java
public static <T> void streamQuery(
    DataSource ds,
    String sql,
    int fetchSize,
    RowMapper<T> mapper,
    RowConsumer<T> consumer) {
    // try-with-resources connection + statement + resultset
    // statement.setFetchSize(fetchSize)
    // while rs.next(): consumer.accept(mapper.map(rs))
}
```

- `RowMapper<T>`: `T map(ResultSet rs) throws SQLException`
- `RowConsumer<T>`: `void accept(T row) throws SQLException`
- SQL loaded from file via helper method `loadSql(String path)`

---

### BatchInsertExecutor

```java
public class BatchInsertExecutor {
    private static final int BATCH_SIZE = 500;

    public static <T> void execute(
        DataSource target,
        String sql,
        List<T> rows,
        RowBinder<T> binder) {
        // try-with-resources connection + prepared statement
        // addBatch() per row
        // executeBatch() + commit every BATCH_SIZE rows
        // final executeBatch() + commit for remainder
    }
}
```

- `RowBinder<T>`: `void bind(PreparedStatement ps, T row) throws SQLException`

---

### SQL Files

Each service has exactly two SQL files:

- `sql/master/sample_master_select.sql` — SELECT from source DB
- `sql/master/sample_master_insert.sql` — INSERT into target DB

SQL files use dummy/sample table and column names since this is structural only.
JdbcHelper loads SQL from file at runtime using `loadSql(path)`.

Sample SELECT:
```sql
SELECT
    id,
    code,
    name,
    created_date
FROM
    sample_master_table
```

Sample INSERT:
```sql
INSERT INTO target_sample_master (
    id,
    code,
    name,
    created_date
) VALUES (?, ?, ?, ?)
```

---

### ErrorLogWriter

- Opened once in `AppContext.initialize()`
- Single CSV file for entire session: `logs/error_{yyyyMMdd}.csv`
- Closed via JVM shutdown hook registered in AppContext
- Thread-safe: synchronized write method
- CSV columns: `service_name, unique_id, table_name, field_name, actual_value, rule_code, rule_name, error_enum, source_row, timestamp`
- `close()` flushes and closes writer

---

### ErrorLogRecord — Builder pattern

```java
public class ErrorLogRecord {
    // fields: serviceName, uniqueId, tableName, fieldName,
    //         actualValue, ruleCode, ruleName, errorEnum, sourceRow
    // builder pattern
    // rule(TransformRule rule) sets ruleCode + ruleName + errorEnum together
    // toCsvLine() with proper CSV escaping
}
```

---

### TransformRule enum

```java
public enum TransformRule {
    TRIM_001("TRIM_001", "Trim whitespace"),
    TOINT_001("TOINT_001", "Convert to integer"),
    TODATE_001("TODATE_001", "Convert to date"),
    ENCODING_001("ENCODING_001", "Fix encoding"),
    NOTNULL_001("NOTNULL_001", "Not null check"),
    ZEROPAD_001("ZEROPAD_001", "Zero pad"),
    MAXLEN_001("MAXLEN_001", "Max length truncate");

    public final String code;
    public final String ruleName;
}
```

---

### TransformUtils — static methods

All methods log to `ErrorLogWriter` on failure and return `null`. Never throw.

```java
public static String trim(String value)
public static Integer toInt(String serviceName, String tableName, String fieldName, String value, ErrorLogWriter errorLog)
public static LocalDate toDate(String serviceName, String tableName, String fieldName, String value, String pattern, ErrorLogWriter errorLog)
public static String fixEncoding(String value)
public static String rejectIfNull(String serviceName, String tableName, String fieldName, String value, ErrorLogWriter errorLog)
public static String zeroPad(String value, int length)
public static String truncate(String value, int maxLength)
```

---

### MigrationLogger

- Writes job-level DONE/FAILED to `migration_log` table in target DB
- Uses a separate always-autocommit connection (not from pool)
- Never throws — logs warning if DB write fails
- Methods:
  - `logDone(String serviceName, LocalDateTime start)`
  - `logFailed(String serviceName, LocalDateTime start, String errorMessage)`

Target table DDL (include this in README.md):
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

---

### TruncateService

- `truncate(String group)` — gets table list from TruncateRegistry, truncates in order
- Uses target DataSource with autoCommit=true per connection (get connection, set autocommit true, truncate, close)
- Logs each table being truncated

### TruncateRegistry

```java
// Groups: MASTER, TRANSACTION, ALL
// ALL = transaction tables first then master (FK-safe order)
// Uses sample table names matching SQL files
```

---

### Exceptions

```java
// MigrationException extends RuntimeException   — general failure
// PreconditionException extends RuntimeException — skip service, runner continues
// ConfigurationException extends RuntimeException — bad config, crash immediately
```

---

### Model Classes

Plain Java. No Lombok. Fields, constructor, getters, setters only.

```java
// SampleMaster.java
public class SampleMaster {
    private String id;
    private String code;
    private String name;
    private LocalDate createdDate;
    // constructor, getters, setters
}

// SampleTransaction.java
public class SampleTransaction {
    private String id;
    private String masterId;
    private String description;
    private LocalDate transactionDate;
    // constructor, getters, setters
}
```

---

### Sample Services

These are the reference implementation. All future services follow this exact pattern.

#### SampleMasterService (Step 1)

```java
public class SampleMasterService extends AbstractService {

    private List<SampleMaster> rows = new ArrayList<>();

    public SampleMasterService(AppContext ctx) {
        super(ctx);
    }

    protected void precondition() {
        // check source row count > 0
        // throw PreconditionException if empty
    }

    protected void select() {
        // load SQL from sql/master/sample_master_select.sql
        // JdbcHelper.streamQuery(ctx.source, sql, 500, rs -> map to SampleMaster, row -> rows.add(row))
    }

    protected void transform() {
        // iterate rows
        // apply TransformUtils methods (trim, rejectIfNull, toDate etc)
        // pass ctx.errorLog for error recording
        // keep transformed results in rows list
    }

    protected void save() {
        // load SQL from sql/master/sample_master_insert.sql
        // BatchInsertExecutor.execute(ctx.target, sql, rows, (ps, row) -> bind each field)
    }

    protected void postflight() {
        // check target row count matches source count
        // log warning if mismatch
    }
}
```

#### SampleTransactionService (Step 2)

Same pattern as SampleMasterService but uses transaction SQL files and SampleTransaction model.

---

### MigrationUI — Swing

No log panel. Layout:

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
└─────────────────────────────────────────┘
```

Behavior:
- Services hardcoded using ServiceConstants
- Caller builds `List<AbstractService>` and passes to MigrationRunner
- Each Run Step button shows confirm popup before running
- Run All shows confirm popup listing all selected services then calls `MigrationRunner.runAll()`
- Clean Data shows confirm popup then calls `TruncateService.truncate("ALL")`
- Step 3 button calls a direct DB update method — no service pipeline, no checkboxes
- Each step runs on background `Thread` (not EDT) — UI stays responsive
- Button states:
  - Default: `▶ Run Step N`
  - Running: `⟳ Running...` — disabled
  - Done: `✔ Done` — re-enabled, resets to default after 3 seconds
- While any step is running: all other run buttons and Run All are disabled
- All UI updates from background thread use `SwingUtilities.invokeLater`

---

### MigrationController — entry point

```java
public static void main(String[] args) {
    AppContext ctx = AppContext.initialize();
    if (args.length > 0) {
        // CLI mode
        // parse --step N --services ServiceA,ServiceB
        // build List<AbstractService> via ServiceFactory
        // call MigrationRunner.runStep1() or runStep2()
        System.exit(0);
    } else {
        // Swing UI mode
        SwingUtilities.invokeLater(() -> new MigrationUI(ctx).show());
    }
}
```

---

### config/logback.xml

- Console appender: `%d{HH:mm:ss.SSS} [%-5level] %logger{36} - %msg%n`
- Rolling file appender → `logs/migration.log`
- Root level INFO

---

## What NOT to implement

- No real business logic
- No real table names or column mappings
- No real transformation rules beyond sample
- Sample SQL uses dummy table/column names — that is intentional
- No runId anywhere
- No migration-params.properties
- No Spring or any framework beyond what is in lib/

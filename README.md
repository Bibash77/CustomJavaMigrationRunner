# Migration Tool

Java 8 Oracle-to-Oracle data migration tool.

## Setup

1. Drop required jars into `lib/`:
   - hikaricp-4.0.3.jar
   - slf4j-api-1.7.36.jar
   - logback-classic-1.2.11.jar
   - logback-core-1.2.11.jar
   - ojdbc8.jar

2. Configure `config/app.properties` with source and target DB credentials.

3. Run `ant dist` to build fat JAR.

## Run

**UI mode:**
```
java -jar dist/migration-tool.jar
```

**CLI mode:**
```
java -jar dist/migration-tool.jar --step 1 --services SampleMasterService
java -jar dist/migration-tool.jar --step 2 --services SampleTransactionService
```

## DDL

Run on target DB before first migration:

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

## Adding a New Service

1. Copy `SampleMasterService.java` or `SampleTransactionService.java`
2. Rename class and update constructor
3. Add SQL files under `sql/master/` or `sql/transaction/`
4. Create model class under `model/`
5. Add constant to `ServiceConstants.java`
6. Add case to `ServiceFactory.java`
7. Add checkbox to `MigrationUI.java` in the appropriate step panel
# CustomJavaMigrationRunner

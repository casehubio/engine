# Durable Scheduler and DataStore Repo — Design Spec

**Issue:** #1398 (Phase 3, items 3.9 + 3.10)
**Parent:** #1380 (Phase 3 — Survive a restart)
**Findings:** PERS-F3, PERS-F15, PERS-F19
**Scale:** M | **Complexity:** Med

## Problem

Two gaps prevent the engine from surviving a JVM restart when using
the DataStore persistence module or the db-scheduler backend:

**DataStoreCaseInstanceRepository (PERS-F3):** `updateStateAndAppendEvent`
silently drops the `EventLog` parameter — it delegates to `update()` and
never appends events. No `EventLogRepository` dependency exists. The
recovery strategy is never called, so context snapshots go stale. The
mapper omits `pendingActionGate`, `propagationContext`, `reachedGoalNames`.
Updates use no optimistic locking. After restart, `idSeq` resets to 1,
colliding with pre-restart cases. The module does not implement
`CrossTenantCaseInstanceRepository`, so startup recovery (`findNonTerminal`)
is a no-op.

**db-scheduler datasource (PERS-F15):** `DbSchedulerLifecycle.createDataSource()`
hard-codes `jdbc:h2:mem:dbscheduler` — SLA timers, delayed triggers, cron
chains, and pending retries are all lost on restart. There is no config
property to point it at a durable datasource.

**Quartz multi-node guard (PERS-F15 adjacent):** `persistence-hibernate`
ships `quarkus.quartz.clustered=false` with `store-type=jdbc-cmt`. Quartz
already survives single-node restart via `jdbc-cmt`. The `clustered=false`
issue only affects multi-node deployments sharing a database, where it causes
double-firing. This is tracked separately as #1457.

## Design

### 3.10 — Self-Contained DataStore Persistence Module

#### Tenant Isolation Model: Synthetic System Tenant

The DataStore SPI is tenant-scoped: every `DataCollection` method requires a
`DataContext(tenantId, appId)`, and both `SqliteDocumentDataCollection` and
`InMemoryDataCollection` filter all queries by tenant. There is no wildcard
or cross-tenant query capability in the SPI.

Engine-internal data (case instances, event logs) requires cross-tenant
access for startup recovery (`findNonTerminal`), cross-tenant event queries,
and global startup counter initialization. `InMemoryCaseInstanceRepository`
achieves this by not using the DataStore at all — it stores everything in a
single `ConcurrentHashMap<UUID, CaseInstance>` and filters by `tenancyId` in
Java when needed.

The DataStore repositories adopt the same logical model:

**All engine data is stored under a single synthetic system tenant:**
```java
private static final DataContext SYSTEM_CTX = new DataContext("__engine__", "engine");
```

**Tenant isolation is a data-level concern, not a DataStore-level concern:**
- `tenancyId` is stored as a field in the JSON data (via `toRecord`)
- Tenant-scoped methods (e.g. `findByUuid(UUID, tenancyId)`, `findByStatus`,
  `findAll`) add `Filter("tenancyId", EQ, tenancyId)` to their queries
- Cross-tenant methods (e.g. `findByUuid(UUID)`, `findNonTerminal`) omit
  the tenancyId filter — the system DataContext sees all data
- Startup max(id) queries see all records globally — no per-tenant blind spots

This matches `InMemoryCaseInstanceRepository` semantically: one global store,
tenant filtering in the repository layer. No DataStore SPI changes required.

SETTLED: Synthetic system tenant for engine DataStore data — tenant isolation
via data-level filtering, not DataContext scoping (from R2-01)

#### New: DataStoreEventLogRepository

A new `EventLogRepository` and `CrossTenantEventLogRepository` implementation
backed by `DataStore`, making the persistence-datastore module self-contained.

**EventLogSchema** defines the `event_logs` collection with fields:
- `id` (Long, indexed — initialized on startup from `max(id) + 1`)
- `seq` (Long, indexed — initialized on startup from `max(seq) + 1`)
- `caseId` (UUID, indexed)
- `eventType` (CaseHubEventType enum name)
- `streamType` (EventStreamType enum name)
- `workerId` (String, indexed)
- `timestamp` (Instant, stored as ISO-8601)
- `payload` (JsonNode)
- `metadata` (JsonNode)
- `tenancyId` (String, indexed — used for tenant-scoped queries)

All DataCollection calls use `SYSTEM_CTX`. The `tenancyId` field in the
JSON data provides tenant scoping for tenant-scoped methods.

**Startup counter initialization:** On construction, `DataStoreEventLogRepository`
queries the `event_logs` collection for the maximum `id` and `seq` values:
```
Query([], [SortField("id", DESC)], page=0, size=1)  → max id via SYSTEM_CTX
Query([], [SortField("seq", DESC)], page=0, size=1) → max seq via SYSTEM_CTX
```
Since all event log data is under `SYSTEM_CTX`, this sees the global maximum
across all tenants. The `AtomicLong` counters are initialized to `max + 1`
(or 1 if the collection is empty). No multi-tenant ID collision.

**Query methods** — all SPI methods implemented (tenant-scoped, using `Filter("tenancyId", EQ, tenancyId)`):
- `append` / `appendAndReturnId` — insert with startup-initialized id and seq
- `findById` — by id + tenancyId filter
- `findByCaseAndTypes` — filter by caseId, event type set, and tenancyId
- `findSchedulingEvents` — filter by caseId, workerId, tenancyId, and optional `after` timestamp
- `findByWorkerAndType` / `findByCaseAndWorkerAndType` — compound filters with tenancyId
- `findByCaseWithFilters` — filter by caseId, event types, stream types, and tenancyId
- `deleteByCaseAndWorkerAndType` — delete matching entries (tenant-scoped)
- `query` / `count` — `EventLogQuery`-based pagination with ordering by timestamp + seq

**CrossTenantEventLogRepository** — also implemented in the same class
(same `SYSTEM_CTX`, but no `tenancyId` filter):
- `findByTypes(types)` — query across all tenancies
- `findByCaseAndTypes(caseId, types)` — no tenancyId filter
- `findSubmittedWorkWithoutCompletion()` — full scan + set difference
- `findByWorkerAndTypeAcrossTenants(workerId, type)` — compound filter, no tenancyId
- `findById(id)` — no tenancyId filter
- `findByCaseAndWorkerAndType(caseId, workerId, type)` — no tenancyId filter

**EventLogMapper** maps between `EventLog` domain objects and `ObjectNode`
records, handling all fields including nullable payload/metadata and `tenancyId`.

#### Fix: DataStoreCaseInstanceRepository

**New constructor dependencies:**
- `EventLogRepository` (also `CrossTenantEventLogRepository`) — for event appending
- `Instance<CaseContextRecoveryStrategy>` — for snapshot refresh (lazy,
  matching the JPA pattern)

**Implements:** `CaseInstanceRepository` **and** `CrossTenantCaseInstanceRepository`

All DataCollection calls use `SYSTEM_CTX`. Tenant-scoped methods add
`Filter("tenancyId", EQ, tenancyId)` to queries. Cross-tenant methods omit it.

**CrossTenantCaseInstanceRepository implementation:**
- `findByUuid(UUID)` — `collection.get(uuid.toString(), SYSTEM_CTX)` — returns
  the case regardless of which real tenant it belongs to (UUID is globally unique,
  `doc_id` is the UUID string, and all data is under the same system tenant)
- `findNonTerminal(batchSize)` — use `FilterOp.IN` with the non-terminal states
  (`STARTING`, `RUNNING`, `WAITING`, `SUSPENDED`, `COMPENSATING`, `COMPENSATION_FAULTED`),
  no tenancyId filter:
  ```
  Filter("state", IN, [non-terminal state names])
  Query([filter], [], page=0, size=batchSize)  via SYSTEM_CTX
  ```

**Tenant-scoped methods:**
- `findByUuid(UUID, tenancyId)` — `collection.get(uuid.toString(), SYSTEM_CTX)`,
  then verify `ci.tenancyId.equals(tenancyId)` — return `Optional.empty()` on mismatch
- `findByStatus(status, tenancyId)` — query with `Filter("state", EQ, status.name())`
  and `Filter("tenancyId", EQ, tenancyId)`
- `findAll(tenancyId)` — query with `Filter("tenancyId", EQ, tenancyId)`
- `findByNamespaceAndName(ns, name, tenancyId)` — compound filters including tenancyId
- `query(CaseInstanceQuery, tenancyId)` — all filters include tenancyId
- `count(CaseInstanceQuery, tenancyId)` — same

**Startup ID initialization:** On construction, query the `case_instances` collection
for the maximum `id` value:
```
Query([], [SortField("id", DESC)], page=0, size=1) → max id via SYSTEM_CTX
```
Since all data is under `SYSTEM_CTX`, this sees the global maximum across all
tenants. The `AtomicLong idSeq` is initialized to `max + 1` (or 1 if empty).

**`updateStateAndAppendEvent` fixed to (state-first ordering):**
1. Call `recoveryStrategy.onContextChanged(instance, context)` if resolvable
   and context is non-null — stamps the snapshot onto the instance
2. Call `update(instance, tenancyId)` — persists the instance state **first**
3. Call `eventLogRepository.append(eventLog, tenancyId)` — persists the event

**Atomicity gap:** The DataStore SPI does not support multi-document transactions.
State-first ordering is the safest choice: if event append (step 3) fails
after state update succeeds, the case is in the new state but the event log
entry is missing. This is a data-integrity gap but does NOT cause double-execution
on recovery (the case state is authoritative). If state update (step 2) fails,
the event is never appended — no orphaned event. This matches `InMemoryCaseInstanceRepository`'s
ordering and is explicitly preferred over event-first (which risks double-execution).
Recovery strategies must tolerate missing tail events for cases that survived restart.
Tracked as a known limitation in this spec; full two-phase atomicity would require
a DataStore SPI extension outside this scope.

SETTLED: State-first ordering (update instance before append event) in updateStateAndAppendEvent

**`save` fixed to:**
- Call `onContextChanged` before persisting (matching InMemory behavior)
- Insert via `collection.insert(uuid.toString(), record, SYSTEM_CTX)`
- After `collection.insert()` succeeds, set `instance.version = 1` to match
  the initial DataStore `_version`

**`update` fixed to:**
- Update via `collection.update(uuid.toString(), record, expectedVersion, REPLACE, SYSTEM_CTX)`
- Pass `OptionalInt.of((int) instance.getVersion())` to `DataCollection.update()`
- After successful `update()`, increment `instance.version` by 1

**Version synchronization protocol:**
The DataStore `_version` column (managed by `SqliteDocumentDataCollection`) is
the authoritative optimistic lock token. The `instance.version` field tracks it:
1. After `save()`: `instance.version = 1` (DataStore always starts at `_version = 1`)
2. After `findByUuid()`: `fromRecord()` reads `_version` from the returned
   ObjectNode (a system field added by `toObjectNode()`) as `instance.version`
3. After successful `update()`: `instance.version++` (DataStore increments `_version` by 1)

This synchronization is what enables `OptionalInt.of(instance.getVersion())` to
match the DataStore's current `_version` correctly.

#### Fix: CaseInstanceMapper

**Extract PendingActionGateMapper to common-core:**
`PendingActionGateMapper` currently exists as package-private copies in both
`persistence-jpa-common` and `persistence-spring-jpa`. Both copies will be replaced
by a single public `PendingActionGateMapper` in `common-core`. Since `PendingActionGate`
(in `common-core`) already references `PlannedAction` from `worker-api`, `common-core`
already carries the `worker-api` dependency — no new module dependency is introduced.
The JBoss Logger reference in the existing copy is replaced with `java.util.logging.Logger`
to keep `common-core` framework-agnostic.

**New fields in `toRecord`:**
- `tenancyId` — the real tenant ID (required for data-level tenant isolation)
- `pendingActionGate` — serialized to JSON via the extracted `PendingActionGateMapper`
- `propagationContext` — raw JSON from `instance.getRawPropagationContextJson()`
- `id` — the numeric instance ID
- `reachedGoalNames` — JSON array of reached goal name strings
- Full `CaseMetaModel` fields: `metaDsl`, `metaDefinition`, `metaCreatedAt`,
  `metaTenancyId` (note: `metaId` is explicitly **excluded** — it is a JPA
  auto-increment primary key with no meaning in a DataStore context; storing it
  would serialize a meaningless null)

**`version` removed from `toRecord`:**
The existing `node.put("version", instance.getVersion())` is removed. The
DataStore's `_version` system field (managed by `SqliteDocumentDataCollection`)
is the authoritative optimistic lock token. Writing a user-data `"version"` field
to the JSON blob would create a stale shadow: after each update cycle, the blob
contains `"version": N` while the system column holds `_version: N+1`. Since
`fromRecord()` reads `_version`, this doesn't cause incorrect behavior today, but
the stale field is misleading and a maintenance hazard. Removing it eliminates
the ambiguity entirely.

**`fromRecord` updated to:**
- Restore `tenancyId` from the stored field (for cross-tenant queries where
  the tenancyId is not passed as a parameter)
- Restore `pendingActionGate` via `PendingActionGateMapper.fromJson()`
- Restore `propagationContext` as raw JSON
- Restore `id` from the stored value (not from an `AtomicLong`)
- Restore `reachedGoalNames` from JSON array
- **Read `_version` system field** (not any user-data `version` field) and set
  `instance.version` from it — this is the optimistic lock token (see version
  synchronization protocol above)
- Build a fully populated `CaseMetaModel` from stored fields — no registry lookup,
  self-contained; `metaId` is left null (it has no DataStore meaning)

Note: `reachedGoalNames` is also not persisted in the JPA backend — tracked as #1458.
`CaseInstance.deepCopy()` does not copy `reachedGoalNames` — tracked as #1459.

**CaseInstanceSchema** updated to index `id` (for startup max query),
`tenancyId` (for tenant-scoped filters), and any new fields needed for
query operations.

#### Fix: PersistenceDataStoreBeans

- New `@DefaultBean` producer for `DataStoreEventLogRepository`
- `DataStoreEventLogRepository` satisfies both `EventLogRepository` and
  `CrossTenantEventLogRepository` via a single bean
- `DataStoreCaseInstanceRepository` satisfies both `CaseInstanceRepository` and
  `CrossTenantCaseInstanceRepository` via a single bean
- Both producers inject the same `DataStore` instance

### 3.9 — Durable Scheduler Defaults

#### Fix: DbSchedulerLifecycle Datasource

**New config property:**
```properties
casehub.scheduler.dbscheduler.datasource-name=<quarkus-datasource-name>
```

This property uses the existing `casehub.scheduler.dbscheduler.*` prefix,
consistent with the existing `casehub.scheduler.dbscheduler.threads` and
`casehub.scheduler.dbscheduler.polling-interval-ms` properties.

- **If set:** resolve the named Quarkus-managed datasource. The datasource
  must be configured in the application's Quarkus config (connection URL,
  credentials, pool). db-scheduler uses it for all timer persistence.
  `createSchema()` is **not called** — the application is responsible for
  providing the `scheduled_tasks` table via its own migration tooling
  (Flyway, Liquibase, or manual DDL using the correct db-scheduler DDL for
  the target database dialect). This follows the Quartz convention where
  `store-type=jdbc-cmt` requires pre-existing tables.
- **If unset:** fall back to current in-memory H2 behavior — `createDataSource()`
  returns the H2 in-memory datasource and `createSchema()` executes `H2_SCHEMA`
  to create the `scheduled_tasks` table (current behavior, backward compatible).

**Schema management rationale:** The existing `H2_SCHEMA` DDL uses H2-specific
types (`BLOB`). If `createSchema()` were called against a PostgreSQL datasource,
the `BLOB` column type would cause a SQL syntax error at startup (`BYTEA` is
the PostgreSQL equivalent). Skipping auto-schema-creation for named datasources
avoids dialect-specific DDL issues entirely and is consistent with how Quartz
handles `jdbc-cmt` table provisioning.

**Startup logging:**
- Configured datasource: `INFO` — "db-scheduler using datasource '<name>'"
- In-memory fallback: `WARN` — "db-scheduler using in-memory H2 — scheduled
  tasks will not survive a restart. Set casehub.scheduler.dbscheduler.datasource-name
  to enable durable scheduling."

#### Fix: Quartz Clustered Guard

Quartz already survives single-node restart via `store-type=jdbc-cmt`. The
gap being closed here is not Quartz restart-survival (already solved) but
multi-node double-firing due to `clustered=false`.

A startup observer checks the Quartz configuration:
- If `quarkus.quartz.store-type=jdbc-cmt` and `quarkus.quartz.clustered=false`,
  log a `WARN`: "Quartz is configured with JDBC store but clustering is
  disabled — multiple nodes sharing the same database will double-fire
  scheduled tasks. Set quarkus.quartz.clustered=true for multi-node
  deployments."

No default change — this is a warning, not an enforcement. Changing the
default to `true` would break single-node deployments without a shared DB.

The multi-node Quartz clustering concern (what `clustered=true` requires,
whether it should be the default for `jdbc-cmt` deployments) is tracked
separately as #1457.

## Testing

### DataStoreEventLogRepository
- Contract tests mirroring InMemoryEventLogRepository coverage
- append + findById round-trip
- findByCaseAndTypes with multiple event types
- findSchedulingEvents with and without `after` filter
- findByWorkerAndType, findByCaseAndWorkerAndType
- findByCaseWithFilters with event type and stream type filters
- deleteByCaseAndWorkerAndType
- query/count with EventLogQuery pagination
- Ordering: results ordered by timestamp + seq
- **Restart simulation:** create repository, append N events, create a NEW
  repository instance against the same SQLite DataStore (simulating restart),
  verify all N events are found by id and that the counter starts above N
  (no collisions)
- **Multi-tenant cross-tenant test:** append events across tenants A and B,
  verify `findByTypes` returns events from both tenants, `findById(Long)`
  returns events regardless of tenant, tenant-scoped `findById(Long, tenancyId)`
  returns only the matching tenant's event

### DataStoreCaseInstanceRepository
- updateStateAndAppendEvent verifies event is actually appended
  (query EventLogRepository after the call)
- updateStateAndAppendEvent verifies context snapshot is refreshed
- All mapped fields round-trip through save → findByUuid
- pendingActionGate and propagationContext survive persistence
- reachedGoalNames survive persistence
- Full CaseMetaModel fields survive persistence (metaId absent)
- Optimistic locking: stale version update is rejected
- `findNonTerminal` returns active cases, excludes terminal states
- **Multi-tenant isolation test:** save cases for tenants A and B,
  verify `findAll(tenantA)` returns only tenant-A cases, `findByUuid(uuid, tenantB)`
  returns empty for a tenant-A case, `findNonTerminal(batchSize)` returns
  cases from both tenants
- **Restart simulation:** save N cases with varying states across multiple
  tenants, create a NEW repository instance against the same SQLite DataStore
  (simulating restart — resets in-memory counter), verify:
  1. `findNonTerminal(batchSize)` returns the pre-restart non-terminal cases
     across all tenants
  2. `findByUuid()` correctly restores `version` from DataStore `_version`
  3. `update()` with the restored version succeeds (optimistic locking works
     across restart boundary)
  4. `save()` for a new case after restart assigns an `id` above all pre-restart
     ids, regardless of which tenant held the highest pre-restart id

### DbSchedulerLifecycle
- Configured datasource name resolves to the correct datasource
- Missing datasource name falls back to H2
- Startup log messages emitted correctly for each path
- **Schema management:** `createSchema()` is NOT called when a named datasource
  is configured (verified via spy or mock — the H2 DDL must not execute against
  the external datasource)
- **Schema management:** `createSchema()` IS called when no datasource name is
  set (H2 fallback path)

### Quartz Guard
- Warning logged when clustered=false with jdbc-cmt store-type
- No warning when clustered=true or store-type is not jdbc-cmt

## Decisions

| # | Choice | Exploration |
|---|--------|-------------|
| D1 | Self-contained DataStore persistence module with DataStoreEventLogRepository | quick |
| D2 | Config property with H2 fallback for db-scheduler datasource | quick |
| D3 | Store CaseMetaModel fields inline (metaId excluded — no JPA meaning in DataStore context) | quick |
| D4 | Optimistic locking via _version synchronization: fromRecord reads _version; save sets version=1; update increments | quick |
| D5 | State-first ordering in updateStateAndAppendEvent (matches InMemory/JPA); event-append failure leaves missing event but no double-execution | quick |
| D6 | Startup counter initialization from max(id/seq) query to survive restart without ID collisions | quick |
| D7 | Extract PendingActionGateMapper to common-core (common-core already depends on worker-api via PendingActionGate) | quick |
| D8 | Synthetic system tenant (`DataContext("__engine__", "engine")`) for all engine DataStore data — tenant isolation via `tenancyId` data field + filter, not DataContext scoping. Mirrors InMemoryCaseInstanceRepository's single-store-with-Java-filter model. Enables cross-tenant queries and global startup counters without DataStore SPI changes. | quick |
| D9 | Remove `version` from `toRecord()` JSON data — `_version` system field is authoritative; stale user-data shadow eliminated | quick |

## References

- PERS-F3 — DataStoreCaseInstanceRepository discards events and loses fields
- PERS-F15 — db-scheduler is never durable; failure semantics differ per backend
- PERS-F19 — no optimistic locking; updateStateAndAppendEvent persists a subset
- `persistence-datastore/DataStoreCaseInstanceRepository.java` — current implementation
- `persistence-datastore/CaseInstanceMapper.java` — current field mapping
- `scheduler-dbscheduler/DbSchedulerLifecycle.java:259-265` — hard-coded H2
- `engine-support-core/InMemoryCaseInstanceRepository.java` — reference implementation
- `persistence-hibernate/JpaCaseInstanceRepository.java` — JPA reference
- `data-api/DataStore.java` — DataStore SPI
- `data-api/DataCollection.java` — collection API with version-aware update
- `data-api/DataContext.java` — record(tenantId, appId), no wildcard support
- `data-api/memory/InMemoryDataCollection.java` — tenant isolation via key prefix
- `data-sqlite/SqliteDocumentDataCollection.java` — tenant isolation via WHERE clause
- `data-api/FilterOp.java` — includes IN operator for non-terminal state query
- `data-api/SortField.java` — used for startup max(id) queries
- `persistence-hibernate/META-INF/microprofile-config.properties` — Quartz config
- `common-core/CaseInstance.java` — reachedGoalNames, pendingActionGate fields
- `api/CaseStatus.java` — terminal states: COMPLETED, FAULTED, CANCELLED, COMPENSATED
- #1457 — Quartz multi-node clustering (separate from restart-survival)
- #1458 — reachedGoalNames not persisted in JPA backend
- #1459 — CaseInstance.deepCopy() does not copy reachedGoalNames
- #1460 — v2: pendingActionGate JPA persistence and resolution handler obligation

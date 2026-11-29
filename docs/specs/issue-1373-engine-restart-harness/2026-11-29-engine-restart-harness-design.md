# EngineRestartHarness: JPA-backed restart simulation

**Issue:** #1373 · **Parent:** #1371 (Phase 1) · **Date:** 2026-11-29

## Problem

The existing 1,700+ runtime tests use in-memory repositories and never exercise
the restart path. After a JVM restart under JPA, cases must be rehydrated from
persisted state — but no test validates that the persisted state is sufficient.
Cause C from the robustness audit: "there is no single way to load a case" with
at least four code paths restoring different subsets.

## Goal

A test harness that, within a single `@QuarkusTest` lifecycle:

1. Boots with JPA-backed repositories (H2 in-memory database)
2. Starts a case and runs it to a mid-point
3. Simulates a JVM restart: clears all in-memory state while the database persists
4. Resumes the case and asserts it continues correctly

This validates that persisted state is sufficient to continue a case after restart.

## Design

### New SPIs (common-core)

Two new interfaces in `io.casehub.engine.common.spi`:

**`EngineLifecycleSimulator`** — the harness API. Tests inject this and call
`simulateRestart()` between case execution phases.

```java
public interface EngineLifecycleSimulator {
    void simulateRestart();
}
```

**`StartupRecoveryParticipant`** — recovery steps that must re-run after a
restart. Each participant declares its priority (mirroring `@Priority` on
`@Observes StartupEvent`) and the simulator sorts and calls them in order.

```java
public interface StartupRecoveryParticipant {
    int priority();
    void recover();
}
```

### Implementation (runtime-core)

**`DefaultEngineLifecycleSimulator`** — `@ApplicationScoped` bean that
orchestrates the restart simulation:

```java
@ApplicationScoped
public class DefaultEngineLifecycleSimulator implements EngineLifecycleSimulator {

    private final EngineResetService resetService;
    private final List<StartupRecoveryParticipant> participants;

    @Inject
    public DefaultEngineLifecycleSimulator(
            EngineResetService resetService,
            Instance<StartupRecoveryParticipant> participants) {
        this.resetService = resetService;
        this.participants = participants.stream()
            .sorted(Comparator.comparingInt(StartupRecoveryParticipant::priority))
            .toList();
    }

    @Override
    public void simulateRestart() {
        // Phase 1: clear all in-memory state
        resetService.reset();

        // Phase 2: re-run startup recovery in priority order
        for (StartupRecoveryParticipant p : participants) {
            p.recover();
        }
    }
}
```

### Gaps to fill

#### Beans that need `Resettable`

These hold mutable per-case state but do not currently implement `Resettable`:

| Bean | State | Module |
|------|-------|--------|
| `PendingWorkRegistry` | `ConcurrentHashMap<String, List<CompletableFuture<WorkResult>>>` | runtime-core |
| `CaseRecoveryStateRegistry` | `ConcurrentHashMap<UUID, CaseRecoveryState>` | runtime-core |

Both need `implements Resettable` with `reset()` clearing their maps.

#### Observers that need `StartupRecoveryParticipant`

Only observers whose work is about re-initialising runtime state from durable
storage need this interface. Definition registration, codec setup, and YAML
discovery are static and do not re-run on restart.

| Observer | Priority | Needs recovery? | Why |
|----------|----------|-----------------|-----|
| `DefaultCaseDefinitionRegistry` | 10 | No | Definitions are static/CDI — registry is not `Resettable` |
| `WorkerRecoveryCoordinator` | 22 | **Yes** | Recovers orphaned WORKER_SCHEDULED events from DB |
| `PendingWorkRegistryStartup` | 30 | **Yes** | Re-initialises pending work tracking from event log |
| `CaseHubClassRegistrar` | 150 | No | Jandex scan — static |
| `YamlCaseHubDiscovery` | 2600 | No | Classpath YAML — static |
| `AgentTaskBindingResolver` | 2700 | No | Agent bindings — static |
| `RuntimeEventCodecRegistrar` | — | No | Event codecs — static |

Both `WorkerRecoveryCoordinator` and `PendingWorkRegistryStartup` implement
`StartupRecoveryParticipant` and delegate to their existing recovery logic:

```java
// WorkerRecoveryCoordinator
@Override public int priority() { return 22; }
@Override public void recover() { triggerRecovery(); }

// PendingWorkRegistryStartup
@Override public int priority() { return 30; }
@Override public void recover() { onStart(null); }
```

### CaseDefinitionRegistry — intentionally not reset

The `Resettable` javadoc explicitly excludes `CaseDefinitionRegistry`: "definitions
are static and loaded from YAML at startup." In a `@QuarkusTest`, the CDI container
stays alive and CaseHub beans remain discoverable. The registry keeps its definitions
across the simulated restart — matching production semantics where definitions are
re-loaded from the same YAML on every startup.

### Test profile (runtime test sources)

**`JpaRestartTestProfile`** — a `QuarkusTestProfile` that:

1. Configures an H2 in-memory datasource with `DB_CLOSE_DELAY=-1` (stays alive
   across the simulated restart within the same JVM)
2. Enables Hibernate schema auto-generation (`drop-and-create`)
3. Excludes the testing module's `@Alternative @Priority(1)` repository beans
   so JPA repositories win CDI resolution

```java
public class JpaRestartTestProfile implements QuarkusTestProfile {
    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
            "quarkus.datasource.db-kind", "h2",
            "quarkus.datasource.jdbc.url", "jdbc:h2:mem:restart-test;DB_CLOSE_DELAY=-1",
            "quarkus.hibernate-orm.database.generation", "drop-and-create",
            "quarkus.arc.exclude-types",
                "io.casehub.testing.TestCaseInstanceRepository,"
              + "io.casehub.testing.TestCaseMetaModelRepository,"
              + "io.casehub.testing.TestEventLogRepository,"
              + "io.casehub.testing.TestSubCaseGroupRepository"
        );
    }
}
```

This keeps `FailureInjector`, `WorkResultSubmitter`, and other test utilities
available.

### Test structure

A `@QuarkusTest` class with the JPA profile:

```java
@QuarkusTest
@TestProfile(JpaRestartTestProfile.class)
class EngineRestartHarnessTest {

    @Inject CaseHubRuntime runtime;
    @Inject EngineLifecycleSimulator simulator;
    @Inject CaseInstanceRepository repository;

    @Test
    void caseResumesAfterRestart() {
        // 1. Register definition and start a case
        CaseInstance instance = startCaseWithOneWorker();
        UUID caseId = instance.getId();

        // 2. Run to a mid-point (e.g., worker completes)
        completeWorker(instance);
        assertThat(instance.getState()).isEqualTo(CaseStatus.RUNNING);

        // 3. Simulate restart
        simulator.simulateRestart();

        // 4. Resume — case must load from JPA
        CaseInstance reloaded = repository.findByUuid(caseId).orElseThrow();

        // 5. Assert persisted state is sufficient
        assertThat(reloaded.getState()).isEqualTo(CaseStatus.RUNNING);
        // ... assert context, workers, plan items are intact
    }
}
```

### Module changes

**`runtime/pom.xml`** — add test-scoped dependencies:
- `io.casehub:casehub-engine-persistence-hibernate` (test)
- `io.quarkus:quarkus-jdbc-h2` (test)
- `io.quarkus:quarkus-hibernate-orm` (test, if not already transitively available)

**`common-core`** — new SPI files:
- `EngineLifecycleSimulator.java`
- `StartupRecoveryParticipant.java`

**`runtime-core`** — new implementation:
- `DefaultEngineLifecycleSimulator.java`
- `PendingWorkRegistry` gains `implements Resettable`
- `CaseRecoveryStateRegistry` gains `implements Resettable`
- `WorkerRecoveryCoordinator` gains `implements StartupRecoveryParticipant`

**`runtime` (Quarkus module)** — startup observer changes:
- `PendingWorkRegistryStartup` gains `implements StartupRecoveryParticipant`

**`runtime/src/test`** — new test infrastructure:
- `JpaRestartTestProfile.java`
- `EngineRestartHarnessTest.java`

### What this does NOT cover

- **Full rehydration correctness** — that is Phase 3 work. This harness exposes
  the gaps; Phase 3 fixes them. Initial tests may fail and be `@Disabled` with
  a Phase 3 reference.
- **Testcontainers / PostgreSQL** — H2 is sufficient for rehydration testing.
  Dialect-specific tests can be added later.
- **Multi-node restart** — single-node simulation only.
- **Definition reload** — definitions are static and not reset.

## References

- `Resettable.java` — existing SPI for in-memory state clearing
- `EngineResetService.java` — orchestrates `Resettable.reset()` on all beans
- `WorkerRecoveryCoordinator.java` — startup recovery for orphaned workers
- `PendingWorkRegistryStartup.java` — pending work initialisation at startup
- `WorkerExecutionRecoveryService` — existing SPI in common-core for worker recovery
- PLAN.md §Cause C — "There is no single way to load a case"
- PLAN.md §Phase 1, item 1.2 — this issue
- Issue #1371 — parent epic
- Issue #1372 — sibling: detached copies (landed)
- Issue #1374 — sibling: failure injection helpers (landed)

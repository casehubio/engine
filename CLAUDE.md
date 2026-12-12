<!-- GENERATED FILE — do not edit directly.
     Edit claude-md.yaml in this repo + platform.yaml in parent,
     then run: python3 ../parent/docs/claude-md/generate.py
     Source: docs/claude-md/template.md + platform.yaml + claude-md.yaml -->

# CLAUDE.md

**Name:** casehub-engine

## CaseHub Platform Context

**This repo:** Hybrid choreography + blackboard case management, YAML DSL

**CaseHub** is a 31-repo Quarkus/Java platform for accountable multi-agent AI systems.
Four tiers:
- **Foundation:** platform, ledger, work, qhorus, eidos, neocortex, connectors, worker, ras, desiredstate, iot, pages, mosaic
- **Orchestration:** engine
- **Integration:** agency, claudony, workers, openclaw, ops, chat-app, casehub-langchain4j
- **Applications:** aml, clinical, devtown, life, drafthouse, quarkmind, soc, fsitrading, scaffold

This repo sits in the **orchestration** tier.

**Pre-release discipline:**
- Best design is paramount — APIs can change across repos. No backward compatibility constraints.
- Right work in the right repo. Check platform docs first: does this already exist? Is this the right owner?
- Check decisions against the platform for coherence. Don't reinvent what another repo provides.

**Documentation — read via parent, write locally:**

Read all docs — including this repo's — through parent:
- `../parent/docs/INDEX.md` — start here, links to every repo and topic
- `../parent/docs/brief/PLATFORM-BRIEF.md` — full capability catalog
- `../parent/docs/repos/<name>/` — any repo's guides via submodule
- GitHub fallback: `https://raw.githubusercontent.com/casehubio/parent/main/docs/`

Parent aggregates all 31 repos as submodules under `docs/repos/<name>/`.
That includes this repo — don't follow links back into your own repo
through parent; you're already here.

Parent is READ-ONLY. Never commit or write to parent.

Write guide updates to this repo's local copies:
- `docs/guides/consumer-guide.md`
- `docs/guides/contributor-guide.md`

CI syncs local guides into parent's copies automatically.

---

## Project Type

**Type:** java
**Stack:** Java 21 (on Java 26 JVM), Quarkus 3.39.3

---

## Work Tracking

**Issue tracking:** enabled
**Repository:** casehubio/engine

All commits reference an issue — `Refs #N` or `Closes #N`. Before implementation,
check for an active issue. If none, run issue-workflow Phase 1 first.

---

## Routing

| Artifact | Destination | Notes |
|----------|-------------|-------|
| adr | project | `docs/adr/` — promoted at epic close |
| specs | project | `docs/specs/` — promoted at epic close |
| blog | project | `docs/blog/` — promoted at work end |
| plans | workspace | stay permanently |
| design journal | workspace | JOURNAL.md stays permanently |
| DESIGN.md | project | canonical design doc — `docs/DESIGN.md` |
| snapshots | workspace | stay permanently |
| handover | workspace |  |

---

## Documentation Index

| Topic | Document | Section |
|-------|----------|---------|
| Architecture & design decisions | `.notes/ARC42STORIES.md` | §4 Solution Strategy, §10 Decisions |
| Module structure & framework split | `docs/guides/contributor-guide.md` | §Module Structure |
| SPI landscape & placement rules | `docs/guides/contributor-guide.md` | §SPI Architecture |
| Routing pipeline | `docs/guides/contributor-guide.md` | §Routing Architecture |
| Worker execution lifecycle | `docs/guides/contributor-guide.md` | §Worker Execution Lifecycle |
| Planning, compounds, adaptation | `docs/guides/contributor-guide.md` | §Planning Module Architecture |
| CDI & dependency injection | `docs/guides/contributor-guide.md` | §CDI Conventions |
| Test patterns & gotchas | `docs/guides/contributor-guide.md` | §Test Conventions |
| Persistence & tenancy | `docs/guides/contributor-guide.md` | §Tenancy Enforcement |
| Cross-repo dependencies | `docs/guides/contributor-guide.md` | §Dependencies |
| CDI event dispatch patterns | `docs/guides/cdi-event-dispatch-classification.md` | — |
| App-level usage, APIs, quick start | `docs/guides/consumer-guide.md` | — |
| DSL conventions | `docs/guides/yaml-dsl-conventions.md` | — |
| Oversight gate architecture | `docs/guides/contributor-guide.md` | §Oversight Gate Architecture |
| CBR integration | `docs/guides/contributor-guide.md` | §Case-Based Reasoning Integration |
| Expression engine | `docs/guides/contributor-guide.md` | §Expression Engine |
| Queue module | `docs/guides/contributor-guide.md` | §Queue Module Architecture |
| CaseDefinition YAML DSL | `docs/guides/consumer-guide.md` | §CaseDefinition (YAML DSL) |
| SPIs to implement | `docs/guides/consumer-guide.md` | §SPIs to Implement |
| REST API | `docs/guides/consumer-guide.md` | §REST API |
| Configuration reference | `docs/guides/consumer-guide.md` | §Configuration |

---

## Build & Test

```bash
mvn install -DskipTests -q                                    # install all modules
TESTCONTAINERS_RYUK_DISABLED=true mvn clean test               # full test suite
TESTCONTAINERS_RYUK_DISABLED=true mvn clean test -pl planning  # single module
```

**GitHub Packages:** `server-id: github` at `https://maven.pkg.github.com/casehubio/*`

**Publishing:** `maven.deploy.skip=false` is the default — the root parent POM IS published.

**Versions:** Quarkus `3.39.3`, casehub `0.4-SNAPSHOT`. Bump together across all repos.

---

## Generated YAML Records

YAML deserialization records (`io.casehub.api.model.converter.yaml`) are generated at build time by `CasehubRecordCodegen` (codegen module). The generator reads `schema/src/main/resources/schema/CaseDefinition.yaml` + `schema/src/main/resources/schema/yaml-record-mappings.yaml` and emits Java records to `api/target/generated-sources/yaml-records/`.

To add a new YAML record field: add the property to `CaseDefinition.yaml` and/or `yaml-record-mappings.yaml`. Records regenerate on `mvn compile`.

---

## No Migration Tooling

This project has no installed instances to migrate. Schema is managed by Hibernate directly:
```properties
quarkus.hibernate-orm.schema-management.strategy=drop-and-create
```
Exception: `casehub-engine-ledger` ships V2000 at `db/engine-ledger/migration/`.


---

## Bootstrap Registrars

Classpath YAML bootstrap via `casehub-platform-bootstrap` SPI. Registrars in `runtime/src/main/java/.../bootstrap/`:

| Registrar | Section | Priority | Registers via |
|-----------|---------|----------|---------------|
| CaseHubClassRegistrar | — | 150 (StartupEvent) | CaseDefinitionRegistry (Jandex scan, non-CDI only) |
| CaseYamlRegistrar | `cases` | 200 | CaseDefinitionRegistry |


---

## Critical Gotchas

These cause silent failures — read before making changes in the relevant area.

- **Inject repos by SPI interface, not concrete class.** `@Inject CaseInstanceRepository`, never `InMemoryCaseInstanceRepository`. Concrete-class injection creates two separate stores → silent tenant mismatches.
- **Test classes must be `*Test.java`, never `*IT.java`.** Failsafe picks up `*IT` instead of surefire → `Tests run: 0` with no error.
- **`@ObservesAsync` is unreliable in `@QuarkusTest`.** Observer methods are silently never invoked. Inject the listener bean and call the observer method directly.
- **JQ evaluates the working layer only.** All JQ expressions evaluate against `context.layer(ContextLayer.WORKING).asJsonNode()`, NOT the full layer document.
- **casehub-ledger on test classpath causes silent timeouts.** If transitive, add `quarkus-jdbc-h2`, configure H2 datasource, add `NoOpLedgerEntryRepository` (`@Alternative @Priority(1)`), and exclude `CaseLedgerEventCapture` + `WorkerDecisionEventCapture` from CDI.
- **`casehub-engine-common-core` index-dependency.** Any test needing `JQEvaluator` must add `quarkus.index-dependency` for this module — it's a library JAR, not auto-discovered.
- **Workers return `WorkerResult`, not `Map`.** `WorkerScope` is a parameter, not a ThreadLocal — cast to `WorkerRuntime` for engine-specific methods.

---

## IntelliJ MCP Tools

Two servers available: `mcp__intellij__*` and `mcp__intellij-index__*`. Prefer IntelliJ over Bash for all code navigation. Check availability at session start.


---

## Writing Style Guide

Blog and diary entries: load `~/claude-workspace/writing-styles/blog-technical.md` before drafting.

# Blog Index

| File | Date | Title |
|------|------|-------|
| [2026-08-10-mdp03-budget-that-wasnt-a-number.md](2026-08-10-mdp03-budget-that-wasnt-a-number.md) | 2026-08-10 | Multi-dimensional cost budgets, dead-code weights, guard logic gaps, and the hard/advisory constraint distinction |
| [2026-08-18-mdp01-the-store-that-forgot-to-persist.md](2026-08-18-mdp01-the-store-that-forgot-to-persist.md) | 2026-08-18 | SSE execution-state endpoint and the persistence gap behind ExecutionSnapshotStore |
| [2026-11-08-mdp01-the-enum-value-that-was-three-things.md](2026-11-08-mdp01-the-enum-value-that-was-three-things.md) | 2026-11-08 | GRADUATED was three concerns in one enum value — topology structure, transition policy, and coordinator behavior. The fix separates them into orthogonal types. |
| [2026-11-24-mdp01-the-last-fifteen-lines.md](2026-11-24-mdp01-the-last-fifteen-lines.md) | 2026-11-24 | AgentTaskTarget event handler wiring — fifteen-line fix, three silent failures, end-to-end integration test |
| [2026-11-29-mdp02-simulating-what-the-tests-never-saw.md](2026-11-29-mdp02-simulating-what-the-tests-never-saw.md) | 2026-11-29 | Restart harness SPIs, JPA/H2 test profile, and the CDI discovery gap in EngineResetService |
| [2026-11-30-mdp01-the-serialiser-that-cases-deserve.md](2026-11-30-mdp01-the-serialiser-that-cases-deserve.md) | 2026-11-30 | Designing the widened per-case serialiser — one gateway for all mutations, three-tier failure taxonomy, attempt identity, and restart-safe case loading |
| [2026-12-01-mdp01-signals-that-lie.md](2026-12-01-mdp01-signals-that-lie.md) | 2026-12-01 | Untyped signal() silently dropped signals to terminal cases — fixed to throw SignalRejectedException, consistent with the typed path |
| [2026-12-04-mdp01-dead-code-that-killed-the-reactor.md](2026-12-04-mdp01-dead-code-that-killed-the-reactor.md) | 2026-12-04 | Dead findById in QuartzWorkerExecutionManager broke agency tests in the casehub-all reactor |
| [2026-12-07-mdp01-the-transactional-that-wasnt.md](2026-12-07-mdp01-the-transactional-that-wasnt.md) | 2026-12-07 | CDI bean conversion, terminal case guard, quorum gate routing, and tenancy fix in work-adapter |
| [2026-12-07-mdp02-the-data-was-already-there.md](2026-12-07-mdp02-the-data-was-already-there.md) | 2026-12-07 | PatternView API projection — projecting the pattern data the engine already had |
| [2026-12-08-mdp01-the-data-was-already-there.md](2026-12-08-mdp01-the-data-was-already-there.md) | 2026-12-08 | Engine hardening: signal NaN validation, LLM fence stripping, SQLite typed filters, REST endpoint correctness, CDI event adapter classification |
| [2026-12-09-mdp01-the-pattern-that-worked-until-it-didnt.md](2026-12-09-mdp01-the-pattern-that-worked-until-it-didnt.md) | 2026-12-09 | Two fixes sharing the same shape: patterns correct at one layer but broken at the boundary where two concerns meet — pagination over-fetch for ACL filtering, typed exceptions replacing dead string matching |
| [2026-12-13-mdp01-five-flow-defects-one-cache-key.md](2026-12-13-mdp01-five-flow-defects-one-cache-key.md) | 2026-12-13 | Five flow wiring defects traced to a shared cache key, lazy CDI producers, and missing load-time validation |
| [2026-12-13-mdp01-thirteen-symptoms-one-cause.md](2026-12-13-mdp01-thirteen-symptoms-one-cause.md) | 2026-12-13 | Planning robustness: 13 audit findings traced to one structural flaw — no unified transition protocol |
| [2026-12-13-mdp03-eleven-handlers-one-protocol.md](2026-12-13-mdp03-eleven-handlers-one-protocol.md) | 2026-12-13 | Handler migration — eleven handlers consolidated to delegate to PlanItemTransitionService |
| [2026-12-13-mdp04-the-compound-that-couldnt-fail.md](2026-12-13-mdp04-the-compound-that-couldnt-fail.md) | 2026-12-13 | Compound completion counted wrong, cascading was scattered, replanning raced — fixed with COMPLETED-only counting, unified terminateCompound, and ReadWriteLock atomicity |
| [2026-12-13-mdp05-the-store-the-plan-forgot.md](2026-12-13-mdp05-the-store-the-plan-forgot.md) | 2026-12-13 | Compensation sourced from evicted plan model — fix queries PlanItemStore, persists items, reaches RUNNING |
| [2026-12-13-mdp06-the-child-that-finished-first.md](2026-12-13-mdp06-the-child-that-finished-first.md) | 2026-12-13 | Sub-case lifecycle fixes: fault propagation, SUBCASE_STARTED ordering, cache-miss fallback |

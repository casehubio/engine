---
layout: post
title: "The @Transactional That Wasn't"
date: 2026-12-07
entry_type: note
subtype: diary
projects: [casehubio/engine]
tags: [cdi, quarkus, reliability, work-adapter]
series: issue-1396-work-adapter-reliability
---

# The @Transactional That Wasn't

Six classes in the work-adapter module had `@Transactional` on their methods and nobody noticed it did nothing.

The pattern looked reasonable: `EngineAdapterBeans` produced them via `@Produces` methods, CDI injected their dependencies, and the annotations sat on the methods like they owned the place. The problem is that Quarkus Arc intercepts annotations only on CDI-managed beans — not on plain objects returned from producer methods. Every `@Transactional` on `HumanTaskScheduleHandler`, `PlanItemCompletionApplier`, and four others was decoration. The transactional boundary depended entirely on the caller, which sometimes had its own `@Transactional` and sometimes didn't.

The fix was structural: convert all six from `@Produces` POJOs to proper `@ApplicationScoped` beans with `@Inject` constructors. This also eliminated the `Consumer<T>` lambda indirection — where `EngineAdapterBeans` previously wired `eventDispatcher::dispatch` and `planItemStateChangedEvents::fireAsync` as constructor arguments, the beans now inject `EventDispatcher` and `Event<T>` directly.

![CDI conversion and group routing fix](images/cdi-conversion-before-after.svg)

The CDI conversion was the prerequisite for everything else in the reliability issue. Three other fixes landed on top of it.

**Terminal case guard.** `PlanItemCompletionApplier.apply()` had no case-state check. A human task completed after the case was already CANCELLED or FAULTED would write its output mapping into the finished case's context and fire `CONTEXT_CHANGED` on a terminal case. The fix checks `instance.getState().isTerminal()` before any mutation and returns early. The method now returns a `CompletionResult` enum instead of void — `APPLIED`, `NOT_FOUND`, `ALREADY_TERMINAL`, `CASE_TERMINAL`, `VALIDATION_FAILED` — so callers can distinguish outcomes. The recovery service was logging "recovered" even when nothing was actually applied; it now checks the return value.

**Quorum gate routing.** `WorkItemLifecycleAdapter.onWorkItemGroupLifecycle` parsed the caller reference and checked `instanceof PlanItemRef`. If it was a `GateRef` — which it is for quorum action gates — the method returned silently. `ActionGateCompletionApplier.applyGroupCompletion` existed with the right logic but had exactly zero callers. The fix adds the `GateRef` branch before the `PlanItemRef` check.

**Missing tenancy on human task creation.** `HumanTaskScheduleHandler` built its `WorkItemCreateRequest` without `.tenancyId()`. The judgment and gate schedulers both set it. The resulting tenant depended on whatever the creator's default happened to be, which in the in-memory store meant the work item ended up scoped to `DEFAULT_TENANT_ID` regardless of the actual case tenant. The fix is a one-liner — but finding it required tracing through CDI alternative resolution across three modules to understand why the in-memory store's `scanAll()` suddenly returned empty when the field was set correctly.

The bounded retry logic and save-failure compensation from the same issue are deferred to the next session. Those require adding a `dispatchAttempts` field to `PlanItemSaveRequest` and wiring `WorkItemLifecycle` into the handler for compensating cancellation — changes that deserve their own focused context.

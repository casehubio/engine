# CDI Event Dispatch Classification

Event dispatch in the engine uses two mechanisms:

1. **CDI events** (`@Observes` / `@ObservesAsync`) — Java EE event bus
2. **Vert.x event bus** (`EventBus.publish`) — message-passing across virtual threads

The `VertxEventDispatcher` supports `registerDirect()` to bypass the Vert.x hop
for events where both producer and consumer are same-JVM and downstream
serialization already handles concurrency.

## Classification Rule

| Category | Mechanism | When to use |
|----------|-----------|-------------|
| **Direct dispatch** | `registerDirect()` | Latency-sensitive, same-JVM, downstream serializer manages concurrency |
| **Vert.x event bus** | `eventBus.publish()` | Cross-module decoupling, needs virtual thread scheduling, or consumer is not latency-sensitive |
| **CDI async** | `@ObservesAsync` | Caller cannot block (e.g., CREATED event), or multiple independent consumers |

## Direct Dispatch (via DirectDispatchRegistrar)

These events bypass the Vert.x event bus. The `VertxEventDispatcher.dispatch()`
method checks `directHandlers` first and short-circuits.

| Event Type | Handler | Rationale |
|------------|---------|-----------|
| `CaseContextChangedEvent` | `CaseContextChangedEventHandler` | Hot path — evaluation loop, serialized by `CaseEvaluationSerializer` |
| `CaseContextChangedEvent` | `MilestoneLifecycleManager` | Co-located with context evaluation |
| `GoalReachedEvent` | `GoalReachedEventHandler` | Dispatched from within serialized evaluation |
| `MilestoneActivatedEvent` | `MilestoneActivatedEventHandler` | Dispatched from within serialized evaluation |
| `MilestoneCompletedEvent` | `MilestoneCompletedEventHandler` | Dispatched from within serialized evaluation |
| `ActionGateApprovedEvent` | `ActionGateApprovedHandler` | Publisher already on async thread, single consumer |
| `CaseStatusChanged` | `CaseStatusChangedHandler` | Safe for direct dispatch |
| `CaseStatusChanged` | `CbrCacheEvictionHandler` | Cache eviction — no blocking |

## Vert.x Event Bus (remaining in typeToAddress)

These still route through the Vert.x event bus. Each has a `@ConsumeEvent`
consumer running on a virtual thread.

| Event Type | Reason for Vert.x |
|------------|-------------------|
| `WorkerScheduleEvent` | Worker execution may block; needs dedicated virtual thread |
| `WorkflowExecutionCompleted` | Completion processing is independent of evaluation loop |
| `SubCaseScheduleEvent` | Sub-case start is a separate transaction |
| `AgentRoutingEscalationEvent` | Side-effect notification, not latency-sensitive |
| `MilestoneSLAViolatedEvent` | Timer-driven, not on evaluation hot path |
| `ContextSignalEvent` | Signal processing has its own lifecycle |
| `WorkerOutcomeResolvedEvent` | Outcome resolution is independent processing |
| `CompoundActivatedEvent` | Compound plan activation |
| `CompoundCompletedEvent` | Compound plan completion |
| `ActionGateCancelledEvent` | Gate cancellation is a separate transaction |
| `ActionGateWorkerFaultedEvent` | Fault handling is not latency-sensitive |
| `ActionGateRejectedEvent` | Gate rejection processing |
| `ActionGateExpiredEvent` | Timer-driven gate expiry |
| `ExpectationViolationEvent` | Violation handling is side-effect |
| `JudgmentReDispatchEvent` | Judgment re-dispatch needs scheduling |
| `JudgmentFaultEvent` | Fault handling |
| `JudgmentEscalatedEvent` | Escalation handling |
| `CaseCompletedEvent` | Case completion lifecycle (SPI) |
| `CaseFaultedEvent` | Case fault lifecycle (SPI) |
| `WorkerRetriesExhaustedEvent` | Retry exhaustion handling |
| `ScopedWorkerOutputEvent` | Scoped output processing |
| `CoordinationExhaustedEvent` | Governance coordination |

## CDI Async Adapters (@ObservesAsync)

These use CDI's `@ObservesAsync` for the first hop. They do NOT fire onto the
Vert.x event bus (single-hop pattern).

| Adapter | Event Type | Purpose |
|---------|------------|---------|
| `CaseMemoryObserver` | `CaseLifecycleEvent` | Memory recording (side-effect) |
| `SubCaseCompletionListener` | `CaseLifecycleEvent` | Sub-case lifecycle |
| `CaseLedgerEventCaptureAdapter` | `CaseLifecycleEvent` | Audit ledger capture |
| `WorkerDecisionEventCaptureAdapter` | `WorkerDecisionEvent` | Audit ledger capture |
| `CaseLabelEvaluatorAdapter` | `CaseLifecycleEvent` | Queue label evaluation |
| `TrustEventRecorder` | `TrustRelevantAction` | Trust recording |
| `CaseEventPublisher` | `CaseLifecycleEvent` | SSE push notification |
| `CaseEventPublisher` | `CaseContextChangedEvent` | SSE push notification |
| `CaseStreamBroadcaster` | `PlanItemStateChangedEvent` | SSE push notification |
| `CaseStreamBroadcaster` | `CaseContextUpdatedEvent` | SSE push notification |
| `EvolutionStreamBroadcaster` | Various evolution events | SSE push notification |
| `ExecutionStateBroadcaster` | `PlanItemStateChangedEvent` | SSE push notification |
| `ExecutionStateBroadcaster` | `CaseContextUpdatedEvent` | SSE push notification |
| `CaseCompensationServiceImpl` | `PlanItemStateChangedEvent` | Compensation handling |
| `PheromoneWiring` | `PheromoneStateChangedEvent` | Pheromone routing |
| `WorkItemLifecycleCloudEventAdapter` | `CloudEvent` | Cloud event bridge |
| `InboundSignalBridgeAdapter` | `InboundMessage` | Inbound signal bridge |
| `EngineAdapterBeans.onWorkItemLifecycle` | `WorkItemEvent` | **Core path** — routes through `PlanItemCompletionApplier` → `eventDispatcher.dispatch()` |
| `EngineAdapterBeans.onWorkItemGroupLifecycle` | `WorkItemGroupLifecycleEvent` | Group completion → `eventDispatcher.dispatch()` |
| `EngineAdapterBeans.onCaseLifecycle` | `CaseLifecycleEvent` | Compensation + cancellation |

### Must remain async

- `EngineAdapterBeans.onWorkItemLifecycle` — the CREATED event path causes premature
  completion when handled synchronously (confirmed in #1411)
- All SSE broadcasters — non-blocking push to clients

### Vert.x two-hop adapters (CDI async + explicit eventBus.publish)

These adapters use `@ObservesAsync` and then explicitly call `eventBus.publish()`:

| Adapter | Event Type | Vert.x Address | Assessment |
|---------|------------|---------------|------------|
| `WatchdogRecoveryBridge` | `WatchdogAlertEvent` | watchdog recovery | Appropriate — recovery is a separate concern |
| `QhorusMessageSignalBridge` | `MessageReceivedEvent` | message signal | Appropriate — message-to-signal bridge is cross-module |
| `WatchdogAlertObserver` | `WatchdogAlertEvent` | watchdog alerting | Appropriate — alerting is non-critical side-effect |

## Adding New Adapters

When adding a new event adapter:

1. If the handler is on the evaluation hot path and downstream serialization
   manages concurrency → use `registerDirect()` in `DirectDispatchRegistrar`
2. If the caller cannot block or the handler needs its own virtual thread →
   use Vert.x event bus via `typeToAddress` registration
3. If the event has multiple independent consumers → use `@ObservesAsync`
4. Never use `@Observes` (sync) for events that might trigger state transitions
   during case creation — this causes premature completion (#1411)

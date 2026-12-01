# Signal Rejection for Terminal Cases

**Issue:** casehubio/engine#1419
**Branch:** `issue-1419-signal-surface-rejection`
**Scale:** S | **Complexity:** Med

## Problem

`SignalReceivedEventHandler` silently drops signals for terminal cases — it logs "Ignoring signal" and returns null. `CaseHubRuntimeImpl.signal()` is void. The REST endpoint always returns `SignalResultView(caseId, true)`. Callers have no way to know a signal was rejected.

The typed signal path (`CaseHubRuntimeImpl.signal(UUID, SignalType<T>, T)`) already throws `SignalRejectedException` for terminal cases. The untyped path should be consistent.

## Design

### Throw from handler

`SignalReceivedEventHandler.resolveInstanceWithRetry()` throws `SignalRejectedException` when `state.isTerminal()` instead of returning null. The existing log warning is replaced by the exception message.

Non-terminal non-active states (SUSPENDED, COMPENSATING, COMPENSATION_FAULTED) retain the existing silent-drop behavior — these are temporary conditions, not permanent rejection.

### Exception propagation

The `catch (Exception e)` blocks in `onSignalReceived`, `onBulkSignalReceived`, and `onTypedSignalReceived` re-throw `SignalRejectedException` so it escapes to callers. All other exceptions continue to be caught and logged.

### REST mapping

A new `SignalRejectedExceptionMapper` in the `rest` module maps `SignalRejectedException` to 409 Conflict with a `ProblemDetail` body, consistent with the existing exception mapper pattern (`IllegalStateExceptionMapper`, `EntityNotFoundExceptionMapper`, etc.).

### No API interface change

`CaseHubRuntime.signal()` overloads remain void. `SignalResultView` is unchanged — on success, the endpoint returns `SignalResultView(caseId, true)` as before. On rejection, the exception mapper intercepts before the endpoint returns.

## Files Changed

| File | Change |
|------|--------|
| `SignalReceivedEventHandler.java` | Throw `SignalRejectedException` for terminal states; re-throw from catch blocks |
| `SignalRejectedExceptionMapper.java` (new) | 409 Conflict mapper in `rest` module |
| Test for handler rejection | Verify `SignalRejectedException` thrown for COMPLETED/FAULTED/CANCELLED |
| Test for REST mapper | Verify 409 response |

## References

- `runtime/.../handler/SignalReceivedEventHandler.java:136-141` — current silent drop
- `runtime/.../CaseHubRuntimeImpl.java:184-186` — typed signal precedent
- `api/.../model/SignalRejectedException.java` — existing exception class
- `api/.../model/CaseStatus.java:52-53` — terminal status set
- `rest/.../service/DefaultEngineCaseControlApi.java:66-69` — current unconditional `true`
- `rest/.../exception/IllegalStateExceptionMapper.java` — mapper pattern to follow
- casehubio/engine#1387 — parent investigation

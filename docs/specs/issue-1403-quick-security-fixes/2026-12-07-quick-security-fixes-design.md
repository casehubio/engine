# Quick Security Fixes — Design

**Issue:** #1403
**Branch:** issue-1403-quick-security-fixes

## 1. JQ Expression Sandbox

### Problem

`JQEvaluator` loads all jackson-jq builtins — including `env`, `$ENV`, `debug`, and `input`. No timeout or output bounds. A YAML case definition can exfiltrate environment variables (`env.SECRET_KEY`), hang the evaluation thread (recursive generators), or produce unbounded output.

Four additional standalone JQ evaluation sites (`JqTransformer`, `JqCandidateSetStrategy`, `CorrelationObserver`, `YamlCaseDefinitionConverter`) create their own root scopes with the same unrestricted builtins.

### Fix

**Allow-listed builtins.** Replace `BuiltinFunctionLoader.getInstance().loadFunctions()` with selective loading. Create a `SafeJqScope` utility that loads only the standard data-manipulation builtins (arithmetic, string, array, object, path, type, comparison, conditional, reduce, limit, foreach, try-catch, format, `@base64`, `@uri`, `@html`, `@csv`, `@tsv`, `@json`, `@text`). Exclude: `env`, `$ENV`, `debug`, `stderr`, `input`, `inputs`, `builtins`, `halt`, `halt_error`, `modulemeta`.

**Evaluation timeout.** Wrap `query.apply()` with a configurable timeout (default 5 seconds). Use `CompletableFuture.supplyAsync()` with `orTimeout()`. Configurable via `casehub.jq.timeout-ms`.

**Output bounds.** Cap the output collector at 1000 nodes (configurable via `casehub.jq.max-output-nodes`). Throw `JqOutputLimitExceededException` when exceeded.

**Apply to all 5 sites.** The central `JQEvaluator` and all 4 standalone sites must use `SafeJqScope` for their root scope construction.

### Testing

- Test that `env` expression returns error, not environment variables
- Test that a long-running expression times out within configured limit
- Test that an expression producing >1000 nodes is bounded
- Test that all standard data-manipulation builtins still work (existing JQ tests cover this)

## 2. Actor-State Authentication

### Problem

`ActorStateResource` is annotated `@PermitAll`. The `GET /actors/{actorId}/state` endpoint returns work items, trust scores, commitments, and active cases for any actor — without requiring authentication. No tenant scoping at the endpoint level.

### Fix

**Replace `@PermitAll` with `@Authenticated`** on `ActorStateResource`. Any authenticated caller can query actor state.

**Add tenant scoping.** Inject tenant context (via `SecurityIdentity` or `TenantContextManager`). Pass `tenancyId` to `ActorStateAggregator.forActor(actorId, tenancyId)`. Each contributor receives the tenant ID and scopes its queries explicitly rather than relying on implicit propagation.

### Testing

- Test that unauthenticated request returns 401
- Test that authenticated request returns actor state
- Test that actor state from a different tenant is not returned

## 3. Spring YAML ObjectMapper Guard

### Problem

`RuntimeManualConfig.yamlObjectMapper()` produces a YAML-configured `ObjectMapper` with `@Qualifier("yamlMapper")`. Not `@Primary`, but if `JacksonAutoConfiguration` is excluded, it could become the default — causing `ExecutionStateSpringBroadcaster` and other unqualified injection points to silently emit YAML instead of JSON.

### Fix

**ConditionalOnBean guard.** Add `@ConditionalOnBean(name = "jacksonObjectMapper")` to the `yamlObjectMapper()` producer. The YAML mapper bean is only created when Spring Boot's JSON mapper is present — preventing it from ever being the sole `ObjectMapper`.

**Assertion test.** Add a Spring integration test that injects an unqualified `ObjectMapper` and verifies its factory is `JsonFactory`, not `YAMLFactory`.

### Testing

- Test that unqualified `ObjectMapper` injection produces JSON (not YAML)
- Test that `@Qualifier("yamlMapper")` injection produces YAML

## References

- `JQEvaluator.java:56-57` — unrestricted builtin loading
- `JqTransformer.java`, `JqCandidateSetStrategy.java`, `CorrelationObserver.java`, `YamlCaseDefinitionConverter.java` — standalone JQ sites
- `ActorStateResource.java:37` — `@PermitAll` annotation
- `ActorStateAggregator.java` — contributor orchestration without tenant scoping
- `RuntimeManualConfig.java:410-423` — YAML ObjectMapper producer
- `ExecutionStateSpringBroadcaster.java:56` — unqualified ObjectMapper injection

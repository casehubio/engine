# io.casehub.api.spi.ChainedActionRiskClassifier

**Package:** `io.casehub.api.spi`

**Kind:** `class`

Chains all `ActionRiskClassifier` implementations and returns the most restrictive `RiskDecision`.

<p>When the classifier list is empty, returns `Autonomous` immediately.

<p>If any classifier throws, the fail-safe `GateRequired` is returned — the action is gated
for manual review.

<p>"Most restrictive" = fewest `candidateGroups`; tie → shorter `expiresIn`; tie →
iteration order (first wins).

## Fields

### `FAIL_SAFE` (`io.casehub.api.spi.RiskDecision.GateRequired`)

### `LOG` (`Logger`)

### `classifiers` (`java.util.List<io.casehub.api.spi.ActionRiskClassifier>`)

## Constructors

### `public ChainedActionRiskClassifier(java.util.List<io.casehub.api.spi.ActionRiskClassifier> classifiers)`

#### Parameters

- `classifiers` (`java.util.List<io.casehub.api.spi.ActionRiskClassifier>`)

## Methods

### `private static int candidateSetSize(CandidateSetStrategy strategy)`

#### Parameters

- `strategy` (`CandidateSetStrategy`)

### `public io.casehub.api.spi.RiskDecision classify(PlannedAction action, io.casehub.api.spi.ClassificationContext context)`

#### Parameters

- `action` (`PlannedAction`)
- `context` (`io.casehub.api.spi.ClassificationContext`)

### `private static io.casehub.api.spi.RiskDecision.Autonomous higherRisk(io.casehub.api.spi.RiskDecision.Autonomous a, io.casehub.api.spi.RiskDecision.Autonomous b)`

#### Parameters

- `a` (`io.casehub.api.spi.RiskDecision.Autonomous`)
- `b` (`io.casehub.api.spi.RiskDecision.Autonomous`)

### `public static io.casehub.api.spi.RiskDecision mostRestrictive(io.casehub.api.spi.RiskDecision a, io.casehub.api.spi.RiskDecision b)`

#### Parameters

- `a` (`io.casehub.api.spi.RiskDecision`)
- `b` (`io.casehub.api.spi.RiskDecision`)

### `private static io.casehub.api.spi.RiskDecision.GateRequired narrower(io.casehub.api.spi.RiskDecision.GateRequired a, io.casehub.api.spi.RiskDecision.GateRequired b)`

#### Parameters

- `a` (`io.casehub.api.spi.RiskDecision.GateRequired`)
- `b` (`io.casehub.api.spi.RiskDecision.GateRequired`)

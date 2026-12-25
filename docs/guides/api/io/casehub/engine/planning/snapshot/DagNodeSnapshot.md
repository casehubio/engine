# io.casehub.engine.planning.snapshot.DagNodeSnapshot

**Package:** `io.casehub.engine.planning.snapshot`

**Kind:** `record`

## Fields

### `contingency` (`io.casehub.engine.planning.snapshot.DagPlanSnapshot`)

### `dependsOn` (`java.util.Set<java.lang.String>`)

### `executorName` (`java.lang.String`)

### `id` (`java.lang.String`)

### `joinType` (`JoinType`)

### `taskDescription` (`java.lang.String`)

### `taskId` (`java.lang.String`)

## Record Components

### `contingency` (`io.casehub.engine.planning.snapshot.DagPlanSnapshot`)

### `dependsOn` (`java.util.Set<java.lang.String>`)

### `executorName` (`java.lang.String`)

### `id` (`java.lang.String`)

### `joinType` (`JoinType`)

### `taskDescription` (`java.lang.String`)

### `taskId` (`java.lang.String`)

## Constructors

### `public DagNodeSnapshot(java.lang.String id, java.lang.String taskId, java.lang.String taskDescription, java.lang.String executorName, java.util.Set<java.lang.String> dependsOn, JoinType joinType)`

#### Parameters

- `id` (`java.lang.String`)
- `taskId` (`java.lang.String`)
- `taskDescription` (`java.lang.String`)
- `executorName` (`java.lang.String`)
- `dependsOn` (`java.util.Set<java.lang.String>`)
- `joinType` (`JoinType`)

### `public DagNodeSnapshot(java.lang.String id, java.lang.String taskId, java.lang.String taskDescription, java.lang.String executorName, java.util.Set<java.lang.String> dependsOn, JoinType joinType, io.casehub.engine.planning.snapshot.DagPlanSnapshot contingency)`

#### Parameters

- `id` (`java.lang.String`)
- `taskId` (`java.lang.String`)
- `taskDescription` (`java.lang.String`)
- `executorName` (`java.lang.String`)
- `dependsOn` (`java.util.Set<java.lang.String>`)
- `joinType` (`JoinType`)
- `contingency` (`io.casehub.engine.planning.snapshot.DagPlanSnapshot`)

## Methods

### `public io.casehub.engine.planning.snapshot.DagPlanSnapshot contingency()`

### `public java.util.Set<java.lang.String> dependsOn()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public java.lang.String executorName()`

### `public final int hashCode()`

### `public java.lang.String id()`

### `public JoinType joinType()`

### `public java.lang.String taskDescription()`

### `public java.lang.String taskId()`

### `public final java.lang.String toString()`

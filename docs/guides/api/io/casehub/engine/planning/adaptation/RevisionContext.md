# io.casehub.engine.planning.adaptation.RevisionContext

**Package:** `io.casehub.engine.planning.adaptation`

**Kind:** `record`

## Fields

### `adaptationContext` (`io.casehub.engine.planning.adaptation.AdaptationContext`)

### `capabilities` (`java.util.List<Capability>`)

### `cause` (`io.casehub.engine.planning.adaptation.AdaptationCause`)

### `experiences` (`java.util.List<RetrievedExperience>`)

### `memories` (`java.util.List<RetrievedMemory>`)

## Record Components

### `adaptationContext` (`io.casehub.engine.planning.adaptation.AdaptationContext`)

### `capabilities` (`java.util.List<Capability>`)

### `cause` (`io.casehub.engine.planning.adaptation.AdaptationCause`)

### `experiences` (`java.util.List<RetrievedExperience>`)

### `memories` (`java.util.List<RetrievedMemory>`)

## Constructors

### `public RevisionContext(io.casehub.engine.planning.adaptation.AdaptationContext adaptationContext, io.casehub.engine.planning.adaptation.AdaptationCause cause, java.util.List<Capability> capabilities, java.util.List<RetrievedMemory> memories)`

#### Parameters

- `adaptationContext` (`io.casehub.engine.planning.adaptation.AdaptationContext`)
- `cause` (`io.casehub.engine.planning.adaptation.AdaptationCause`)
- `capabilities` (`java.util.List<Capability>`)
- `memories` (`java.util.List<RetrievedMemory>`)

### `public RevisionContext(io.casehub.engine.planning.adaptation.AdaptationContext adaptationContext, io.casehub.engine.planning.adaptation.AdaptationCause cause, java.util.List<Capability> capabilities, java.util.List<RetrievedMemory> memories, java.util.List<RetrievedExperience> experiences)`

#### Parameters

- `adaptationContext` (`io.casehub.engine.planning.adaptation.AdaptationContext`)
- `cause` (`io.casehub.engine.planning.adaptation.AdaptationCause`)
- `capabilities` (`java.util.List<Capability>`)
- `memories` (`java.util.List<RetrievedMemory>`)
- `experiences` (`java.util.List<RetrievedExperience>`)

## Methods

### `public io.casehub.engine.planning.adaptation.AdaptationContext adaptationContext()`

### `public java.util.List<Capability> capabilities()`

### `public io.casehub.engine.planning.adaptation.AdaptationCause cause()`

### `public final boolean equals(java.lang.Object o)`

#### Parameters

- `o` (`java.lang.Object`)

### `public java.util.List<RetrievedExperience> experiences()`

### `public final int hashCode()`

### `public java.util.List<RetrievedMemory> memories()`

### `public final java.lang.String toString()`

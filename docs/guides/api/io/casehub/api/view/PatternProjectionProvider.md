# io.casehub.api.view.PatternProjectionProvider

**Package:** `io.casehub.api.view`

**Kind:** `interface`

Projects the coordination patterns declared by a `CaseDefinition` into `PatternView`s.

<p>Pattern workers are contributed by modules that sit above the engine (for example agency), so
the engine cannot inspect them directly. Such modules implement this SPI; the engine aggregates
every available provider and returns an empty list when none is installed.

## Methods

### `public abstract java.util.List<io.casehub.api.view.PatternView> project(io.casehub.api.model.CaseDefinition definition)`

#### Parameters

- `definition` (`io.casehub.api.model.CaseDefinition`) — the resolved case definition

#### Returns

the pattern views this provider recognises in `definition`; never `null`

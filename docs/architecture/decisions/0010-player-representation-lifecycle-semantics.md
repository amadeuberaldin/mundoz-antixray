# ADR 0010 - Player Representation Lifecycle Semantics

## Checkpoint A1 status

Superseded for the future AntiXray runtime by ADR 0012. The body below is preserved as decision and implementation history, including its former accepted status; it is not an additional current requirement.

See [ADR 0012](0012-v1-derived-stateless-antixray.md). No runtime behavior changes in this checkpoint.

## Status

Accepted

## Context

AntiXray produces player-specific representations without modifying the
authoritative Minecraft world. The V2 application layer can now evaluate one
candidate and return a `ReplacementResult`: either preserve the authoritative
input representation or use one accepted safe replacement.

That desired result does not say what representation the server previously
issued to a player, whether authoritative information was already disclosed,
or whether another Minecraft output operation is necessary. Observation is
also contextual and transient. A later player position, active camera, or
world geometry can produce a different `ObservationDecision` for the same
target.

The active V1 implementation provides useful characterization but no formal
lifecycle. It creates temporary section copies during chunk transmission,
retains no per-player representation state, and sends one-way authoritative
updates near a block broken by the acting player. Movement does not reevaluate
already loaded chunks, and a later chunk transmission independently recomputes
the representation.

Lifecycle semantics must therefore be decided before selecting runtime data
structures, Minecraft output adapters, or dynamic observation triggers.

## Problem

The system must distinguish three facts:

- the representation currently desired by pure application policy;
- the representation most recently issued by the server;
- whether the authoritative information has already been disclosed during the
  current client residency.

These facts are not interchangeable. In particular, a later desired
replacement does not establish that already-disclosed information should be
hidden again.

## Decision

Disclosure is monotonic within one player/chunk representation residency.
Hidden information may become visible, but information disclosed in that
residency must not become hidden solely because a later observation decision
is `NOT_OBSERVED`.

Once authoritative information has been sent, a modified client can retain
it. Re-hiding cannot restore secrecy, adds output traffic and lifecycle state,
and may cause visible popping. A stateless reevaluation that later returns
`REPLACE` expresses only the current desired representation absent lifecycle
history; it does not override monotonic disclosure.

`RevealCoordinationService` remains the stateless source of desired
representation. `ReplacementResult` remains its desired-representation
contract. Neither type acquires residency, player, connection, chunk,
disclosure-history, previous-output, or transport knowledge.

## Detailed Semantics

### Representation residency

A representation residency is the interval during which one player connection
is treated as continuously holding one dimension's tracked client chunk.

The conceptual identity includes:

- the active player connection or session;
- the dimension containing the represented chunk;
- the chunk currently tracked and resident for that client;
- the authoritative information identity at an individual position when
  disclosure history for that position is relevant.

Player identity alone is insufficient because reconnecting creates a new
client session. Coordinates alone are insufficient because dimensions differ
and the authoritative information at a coordinate can change.

### Residency start and end

A residency begins when a chunk is first established for a player connection
in a dimension after it was not resident.

A full resend while that chunk remains tracked is another output operation in
the same residency. It must preserve disclosure already made during that
residency and must not accidentally re-hide it.

A residency ends when:

- the client unloads or stops tracking the chunk;
- the player leaves the dimension;
- the connection ends.

Reload after unload begins a new residency. Entering another dimension begins
new residencies for chunks established there. Reconnect begins a new session
and therefore new residencies.

Server shutdown ends all active residencies operationally, although no
persistent lifecycle state is required by this decision.

### Authoritative block changes

Disclosure attaches to authoritative information, not permanently to a block
coordinate.

- If the same protected block identity remains and only surrounding geometry
  changes, its disclosure history remains meaningful. Geometry may change the
  desired representation, but cannot reverse disclosure in the same residency.
- If a protected block is replaced by another protected identity, the former
  disclosure does not disclose the new information. A new information
  lifecycle begins at that position.
- If a protected block becomes unprotected, is removed, or is replaced by
  ordinary authoritative information, the old protected-information lifecycle
  ends. The authoritative change must be represented normally.
- If a new protected block is later created at a previously disclosed
  coordinate, it begins a new information lifecycle. Coordinate history alone
  must not force its disclosure.

This rule does not require a version counter. A future implementation must
only associate retained disclosure with enough authoritative identity to avoid
applying it to different information.

### Minimum retained knowledge

Correct monotonic disclosure requires future runtime infrastructure to know,
for relevant authoritative information in an active residency, whether that
information has already been disclosed.

Disclosure status is the minimum semantic state. Candidate membership alone
cannot prove disclosure. A last-issued `ReplacementResult` can help suppress
redundant output, but it is neither required for monotonicity nor equivalent to
disclosure: output history can change while disclosure, once made, remains
true.

The desired `ReplacementResult` is always recomputed application output. It is
not lifecycle state.

No concrete collection, key, cache, snapshot, or storage layout is selected by
this ADR.

### First dynamic implementation

A first dynamic implementation may use bounded candidate recomputation and may
accept redundant safe reveal updates, but it may not operate with no disclosure
knowledge if it also performs full resends or any output path capable of
issuing a replacement after disclosure.

Without retained disclosure knowledge, such a path cannot guarantee that a
resend or later reevaluation preserves monotonic disclosure. A genuinely
no-state stepping stone is semantically valid only if its output capability is
strictly reveal-only after initial representation establishment and every
other output path is proven unable to re-hide during the residency. That
restriction must be explicit and tested; simplicity alone does not establish
correctness.

### Initial and later output

Initial chunk representation and later single-block representation updates use
the same desired-representation semantics and `ReplacementResult` contract.
They require separate Minecraft infrastructure delivery mechanisms because
complete section construction and later position-specific updates have
different encoding and validity boundaries.

This ADR does not select either mechanism.

### Cleanup ownership

If lifecycle state exists, Minecraft runtime infrastructure owns its cleanup.
Cleanup must follow:

- chunk unload or tracking end;
- dimension transition;
- disconnect;
- authoritative information replacement or removal;
- server shutdown for any remaining in-memory state.

Domain policy and pure application coordination do not manage Minecraft
lifecycle cleanup.

### Thread ownership

Future lifecycle state mutation must occur on Minecraft's authoritative server
execution context. Observation input, authoritative block identity, chunk
tracking, state mutation, and output ordering must be observed consistently.

This ADR does not introduce locks, concurrent collections, asynchronous work,
or cross-thread scheduling. Any future proposal that leaves server-thread
ownership requires separate evidence and review.

## Invariants

- Authoritative world state is never mutated to implement representation.
- `RevealCoordinationService` remains stateless and produces only desired
  representation.
- `ReplacementResult` never claims that output occurred or changed.
- Disclosure and lifecycle state belong to Minecraft runtime infrastructure,
  not domain policy.
- Uncertainty remains fail-visible.
- Authoritative information disclosed during a residency is not silently
  re-hidden in that residency solely because observation becomes
  `NOT_OBSERVED`.
- A full resend within a continuing residency preserves prior disclosure.
- Disclosure history does not transfer to different authoritative information
  merely because it occupies the same coordinate.
- Cleanup follows the residency boundary.
- Minecraft transport, packet, palette, and serialization concepts do not leak
  into domain or application policy.

## Consequences

### Positive

- Lifecycle behavior cannot be chosen accidentally by a cache or packet
  adapter.
- Already-disclosed information is treated honestly; ineffective re-hiding is
  avoided.
- Initial and later output share one desired-representation meaning.
- Runtime state can be scoped to client chunk residency and authoritative
  information rather than permanent coordinates.
- The pure V2 application boundary remains reusable across runtime triggers.

### Negative

- Dynamic output that can both resend and reveal requires at least disclosure
  knowledge.
- Runtime integration must detect residency cleanup and authoritative identity
  invalidation correctly.
- A continuing residency may show information that is no longer currently
  observable after it was disclosed.
- Avoiding redundant output may require additional last-issued representation
  knowledge beyond the minimum disclosure state.

## Rejected Alternatives

### Active re-hide after observation loss

Rejected because it cannot remove knowledge from a modified client, adds
traffic and state complexity, may cause visual popping, and confuses current
desired representation with prior disclosure.

### Treat every full resend as a new residency

Rejected because a server implementation detail could erase disclosure while
the client continuously retains the same chunk and its prior knowledge.

### Permanent disclosure by player and coordinate

Rejected because sessions, dimensions, chunk unloads, and authoritative block
changes define distinct information lifecycles.

### Candidate membership as sufficient lifecycle state

Rejected because membership says what may need evaluation, not whether
authoritative information was already disclosed.

### Last-issued result as the only semantic state

Rejected as the minimum because it solves redundant-output comparison but does
not independently express monotonic disclosure across multiple output paths.

### Unrestricted no-state dynamic integration

Rejected because recomputation alone cannot prevent a resend or later output
from re-hiding information already disclosed during the residency.

## Runtime Implications

Future runtime design must:

- identify continuing versus new chunk residency;
- preserve disclosure across resends within a residency;
- associate disclosure with current authoritative information;
- clean lifecycle knowledge at the defined boundaries;
- coordinate initial-section and later-update output without changing desired
  application semantics;
- serialize lifecycle mutation and Minecraft output on the authoritative
  server execution context.

These implications do not authorize runtime integration.

## Non-Goals

This ADR does not define:

- Java data structures or keys;
- candidate scan bounds;
- movement, camera, world, chunk, or connection triggers;
- scheduling or performance policy;
- packets, palettes, Mixins, or serialization;
- output acknowledgement or client-render confirmation;
- replacement selection or observation semantics;
- V2 runtime activation;
- cleanup of the older `VisibilityDecision` documentation conflict.

## Implemented Pure Lifecycle Model

The inactive pure lifecycle model uses an opaque
`AuthoritativeInformationSubject` for one authoritative information
occurrence. Subject identity is instance identity. Position and
`BlockIdentity` are deliberately absent because the same block identity can
be removed and recreated at the same coordinate as new authoritative
information. Minecraft infrastructure must decide occurrence continuity,
reuse the subject while information continues, and create a distinct subject
when a new occurrence begins.

One `RepresentationDisclosureLifecycle` instance models exactly one
representation residency. It retains only the set of subjects whose visibility
has been committed. It does not retain position, block identity, observation,
desired or issued results, replacement, player, dimension, or chunk keys.
Runtime infrastructure owns each instance's residency association and
destruction.

Approval is pure with respect to lifecycle state. An undisclosed subject keeps
its desired `ReplacementResult`; a committed subject is approved as
`KEEP_VISIBLE`. `commitVisibility` is a separate, idempotent transition. It
means that, from that point onward, the subject must be treated as disclosed
for the residency whether the immediately following output succeeds or fails.

Future output ordering is:

```text
desired ReplacementResult
-> lifecycle approval
-> commit visibility when authoritative information will be exposed
-> Minecraft output attempt
```

Commitment must succeed before visible output begins. If later output fails,
the retained commitment conservatively keeps future approval visible. This
does not claim successful client receipt or rendering and requires no client
acknowledgement.

Destroying the residency-scoped lifecycle instance discards operational
representation state. Chunk unload, reconnect, or another residency boundary
does not imply that a modified client forgot information learned previously.
Future Minecraft infrastructure remains responsible for residency boundaries,
authoritative-occurrence detection, cleanup, and serialized server-thread
ownership.

## Follow-Up Work

Historical follow-up list, retained as decision history. The dynamic-correction,
first-activation disclosure, and exclusive authority choices are now resolved by
[ADR 0011](0011-dynamic-reveal-and-representation-authority.md), which extends this
ADR without changing its accepted identity or commitment semantics. Runtime
implementation remains separate; the readiness document records current progress.

- Reconcile runtime-readiness roadmap wording now that reveal coordination is
  implemented and lifecycle semantics are accepted.
- Design inactive output boundaries for complete temporary section
  representation and later player-specific block representation.
- Define how a future runtime recognizes continuing chunk residency and
  authoritative-information replacement.
- Design bounded candidate discovery and invalidation for dynamic observation.
- Decide whether the first runtime slice is strictly reveal-only or retains
  disclosure knowledge from its first activation.
- Resolve older `VisibilityDecision` documentation separately; it is not part
  of this lifecycle model.

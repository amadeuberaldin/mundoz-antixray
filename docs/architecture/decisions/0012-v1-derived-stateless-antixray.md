> **Policy amendment:** ADR 0013 supersedes the restriction to ten
> default protected ore identities. The current policy protects nineteen.
> All other accepted decisions in this ADR remain applicable.
> See [ADR 0013](0013-protect-all-ore-resources.md).

> A4.5b.2 supersession note: the original migration/activation status below is historical.
> V1 and version selection are retired in the development artifact. Subsequent approved
> evidence, limits and lifecycle decisions are consolidated in
> [current architecture](../ANTI_XRAY_ARCHITECTURE.md). The original decision text is retained.

# ADR 0012 — V1-Derived Stateless AntiXray

## Status and authority

Accepted for Checkpoint A1. This is the authoritative replacement architecture,
not a description of implemented behavior or permission to activate V2.
V1 remains the sole active representation authority. Existing dormant V2 code
is retained unchanged by this documentation checkpoint.

This decision supersedes AntiXray's geometric-observation requirements in ADR
0003, both ADR 0005 documents, ADR 0007 (internally titled ADR 0006), and ADRs
0008/0009. ADR 0004 and the broader player-observation proposals are not runtime
prerequisites. It replaces ADRs 0010/0011 as the future runtime contract, including
their monotonic disclosure, periodic sampling and historical coverage requirements.
It removes lava from ADR 0002's protected scope while preserving its exclusion of
building and environment blocks. ADR 0001's world-immutability rule is unchanged.
Historical text and implementation details remain available as history, not as
additional activation gates. Necessary delivery guarantees are restated below;
this supersession does not authorize unsafe output or discarded pending work.

## Context and tradeoff

The owner reports successful multiplayer use of V1: effective hidden-ore
obfuscation, satisfactory mining revelation, exposed air/water ores remaining
visible, predominantly exposed coal/copper visible to Xray, and few unnecessarily
visible diamonds. Lava exposing Ancient Debris was the principal reported defect.
These are operational observations, not controlled performance measurements.

V1 uses adjacency, private section copies and a radius-four post-break scan.
It does not require continuous visibility analysis. The new architecture preserves
that gameplay model, corrects its approved defects, and separates responsibilities.
It deliberately does not determine what a particular player can geometrically see.
An ore touching approved air can be represented even behind a wall relative to a
player. Already transmitted information cannot be made secret again.

Simplicity, performance, maintainability and valid gameplay take priority over a
general Observation Engine. No second platform is implemented speculatively.

## Protected targets

Exactly these ten Minecraft targets are protected by default (A3.3b.1):

| Family | Targets |
| --- | --- |
| Iron | IRON_ORE, DEEPSLATE_IRON_ORE |
| Gold | GOLD_ORE, DEEPSLATE_GOLD_ORE |
| Emerald | EMERALD_ORE, DEEPSLATE_EMERALD_ORE |
| Diamond | DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE |
| Nether | NETHER_GOLD_ORE, ANCIENT_DEBRIS |

Coal, copper, lapis, redstone (including their deepslate variants) and quartz
ores are excluded from default protection. Their domain identities and Minecraft
mappings remain available for future individual configuration; configuration is
not implemented in this checkpoint.

Lava, geode blocks/buds/clusters, calcite, smooth basalt, tuff slabs,
trial-chamber structure blocks and ordinary building materials are not protected.
Do not infer additional targets from names, transparency or broad resource tags.

## Exposure contract

A protected ore is exposed if at least one of its six face-adjacent neighbors
qualifies. Diagonals, player distance, camera direction and field of view do not
participate. Use an explicit reviewed Minecraft block classification:

| Actual neighbor | Qualifies |
| --- | --- |
| AIR, CAVE_AIR, VOID_AIR where applicable | Yes |
| WATER block, source or flowing state | Yes |
| GLASS and all 16 stained-glass colors | Yes |
| GLASS_PANE and all 16 stained-glass-pane colors | Yes |
| TINTED_GLASS | Yes |
| LAVA block, source or flowing state | No |
| Waterlogged block not independently in an approved category | No |
| Opaque terrain or any other unapproved block | No |

Waterlogging an approved pane does not disqualify the pane. Waterlogging an
unapproved block does not qualify it. A nonempty FluidState alone proves neither
approved exposure nor an actual WATER block. Source and flowing states must both
be covered by future Minecraft 26.2 BlockState/FluidState API verification and tests.

Lava never vetoes another neighbor. Lava plus air, water or approved glass exposes
the ore; lava alone does not. No generic `!canOcclude()`, non-solid, transparency,
or nonempty-fluid predicate may replace this classification. V1's broad predicate
admits lava through both fluid and non-occluding properties; merely removing its
fluid clause is insufficient. Glass mining, including replacing lava with approved
glass, is intentional gameplay.

Unavailable world data is not an unapproved block and must not be fabricated as
air or solid terrain. VOID_AIR classification does not select a policy for missing
chunks or out-of-world reads. That operational decision remains unresolved.

## Stateless representation

Each initial chunk or later preparation, including a resend in the same tracking
interval, reads current authoritative state, identifies protected ores, evaluates
adjacency, preserves exposed ores and privately replaces hidden ores using a safe
replacement. The authoritative world is never changed. Encoding must produce a
complete valid representation before output; partial or malformed output is invalid.

There is no permanent or recipient-local ore-discovery history, no monotonic
disclosure commitment, and no historical geometry or movement reconstruction.
A later preparation may obfuscate an ore that was previously sent visibly but is
now hidden. Reconnection imports no discovery state. There is no proactive re-hide
packet merely because exposure disappears, and no periodic reevaluation of revealed
ores. This accepts the difference between current representation and client knowledge.

The existing replacement preferences and private writer are reuse candidates, not
proof of behavioral parity: V1's arbitrary palette fallback differs from the current
V2 default policy. Characterize and select replacement behavior in its implementation
checkpoint. This ADR does not invent a replacement-failure or unavailable-data fallback.

## Event-driven revelation

Use completed authoritative mutations as the shared event source where verified.
A mutation at P can directly affect the six adjacent protected targets; P itself
also needs current target-state handling. Ordinary blocks are dependencies, not
observation candidates. No full-section inventory or ore scan belongs in this hook.

The existing LevelChunk section-write interception is the preferred integration
candidate. It observes old/new state around the actual storage operation. Keep it
small: avoid ray tracing, packet fanout or expensive evaluation inside the wrapper.
Favor bounded, coalesced, deferred server-thread processing of current local facts.
Filter irrelevant transitions where safe without losing changed-target handling.
Normal tick servicing of pending event work is allowed; periodic ore/visibility
scanning is not. Do not add a second correction scheduler.

Verify break/place, glass substitution, fluids, explosions, nested neighbor
changes and other mods using ordinary intercepted writes. Direct palette/section
mutation by mods is not automatically covered. Cross-chunk dependencies require
updates to recipients of the target chunk, not just the mutation's chunk or actor.

V1 scans 729 positions after a break. A six-neighbor dependency model is not assumed
to reproduce its incidental repair of previously exposed targets nearby. Required
characterization tests must identify that difference before replacing the old scan.
No periodic fluid scanning or camera processing is required.

Future dynamic revelation has an approved 20-block eligibility radius. Movement
may activate existing mutation-originated pending work, but must never initiate
scans of unchanged terrain. This is scheduling eligibility, not an exposure
predicate or a restriction on initial chunk protection. Valid revelation results
may be shared with all applicable tracking recipients; native Minecraft tracking
remains authoritative for chunk distribution. Proximity scheduling and pending
work are not implemented by the default-policy checkpoint.

Piston-originated mutation exclusion is an owner requirement pending technical
feasibility verification. No interception or exclusion mechanism is approved by
this documentation alone.

Event work records current-state reevaluation/delivery needs, not past discoveries.
Coalescing does not reconstruct a brief exposure that ends before evaluation; this
architecture offers no historical detection guarantee. Temporal behavior and gameplay
latency must be characterized. Pending work must not silently disappear through
budget exhaustion, repeated events, or successful completion of an older attempt.
Its safe cancellation or supersession requires current evidence and correct ownership.

## Delivery safety without discovery history

Track only what is needed to deliver valid current output: exact server/level,
connection, tracked chunk, operation ownership and pending/in-flight work. Reuse
Minecraft tracking and appropriate existing correction mechanisms; a new general
lifecycle framework is not required. Crossing a chunk boundary is not tracking exit.

Affected updates must reach appropriate current tracking recipients, not merely the
actor. Avoid duplicate fanout. Before handoff, validate current authoritative state
and recipient/chunk ownership. Do not replay retained stale packet states. A→air→A
must not authorize an obsolete correction solely because the block type matches:
recompute from current facts or use the minimal operation-validity evidence needed.
This does not require a permanent occurrence ledger or a disclosed-subject set.

Tracking exit, disconnect, dimension departure and ownership replacement invalidate
old delivery work. Late callbacks cannot affect replacement ownership. Async transport
completion must be accounted on the server thread. Success completes only the work
actually covered by that attempt; new work remains pending. Failed or deferred output
must not be reported as delivered. Do not silently lose valid outstanding work.

Keep packet order, valid section/palette data and private world-state isolation.
Do not equate server handoff/write completion with client rendering. Exact retry,
unavailable-data, unload/restoration and failure-containment policies remain decisions
for a subsequent checkpoint; the old terminal VISIBLE_ONLY mechanism is not mandated
merely because it exists. It must not become routine local-reveal delivery by default.

Exactly one implementation controls AntiXray output. Future startup authority selection
and activation require separate approval. No simultaneous V1/V2 hiding, hot switching
or automatic fallback to another hiding authority is authorized here.

## Minimal responsibilities and reuse

| Layer | Responsibility |
| --- | --- |
| Domain | Protected-target classification, six-neighbor exposure policy, replacement decisions; pure concepts |
| Application | Chunk representation decisions, local reveal processing and correction coordination |
| Minecraft infrastructure | Block/fluid adaptation, world access, private serialization, completed mutation interception, tracking and packet delivery |
| Bootstrap | Platform registration, runtime wiring and exclusive implementation authority |

Infrastructure depends on application/domain; domain has no Minecraft dependencies.
Do not force adjacency into geometric observation contexts or add speculative
interfaces, factories, registries or multi-platform implementations.

| Existing component | Disposition for future runtime |
| --- | --- |
| Block identities, replacement result/value types | Reuse unchanged where their meaning matches this contract |
| Default protection classification | Reuse: ten default ore targets; retain excluded ore identities and mappings |
| Replacement policy/resolution | Adapt after V1 parity characterization |
| Section writer/prepared section representation | Reuse valid private serialization; verify integration assumptions |
| Section composer/current-binding preparer | Adapt/simplify: replace geometric and disclosure orchestration |
| Completed mutation interception | Reuse boundary after coverage validation; add local event coordination later |
| Correction claims, receipts, packet delivery and tick driver | Simplify/reuse necessary bounded service, exact completion and stale-callback safeguards |
| Ordinary-update disclosure accounting | Replace disclosure duties with only demonstrated current-output/delivery needs |
| Recipient-local disclosure lifecycle/committed-subject sets | Not required; remove from future runtime, not in A1 |
| Occurrence tracker, protected binder and baseline machinery | Simplify or replace; retain only demonstrated output freshness needs, not discovery continuity |
| Residency ownership | Simplify to tracking and delivery lifetime; no per-ore discovery state |
| Observation traversal, path collection, geometric policies | Not required for AntiXray runtime |
| Failure containment | Adapt to actual delivery risks; no automatic inheritance of disclosure-driven terminal states |

No existing Java component is deleted or changed by this decision. Reuse is not
permission to retain an entire dependency chain whose purpose was discovery history.

## Performance, evidence and unresolved operational decisions

Expected policy work is a section traversal during preparation and at most six
neighbor classifications per target, rather than observer-distance-dependent rays.
Local mutation dependencies are constant-size, but recipient fanout, dirty-position
volume and delivery work are not automatically bounded. Idle players require no
ore scans. Pending work and ownership must have bounded lifetimes and capacity;
coalescing alone does not impose a memory bound.

Measure against both stable `v1.0.0` and the current integration branch: preparation
CPU/allocations, mutation cost, dirty-work growth/coalescing, fanout/packet count,
reveal latency, tick impact and long-session memory. Include multiple players,
redstone, fluids, pistons, explosions, and frequent chunk load/unload. Existing V2
foundations may add overhead under V1; do not label that baseline pure V1. No measured
performance improvement or quantitative latency guarantee is established by A1.

Before activation, explicitly approve and test:

- queue/admission limits and overflow handling without silent work loss;
- unavailable neighbor/target data, chunk unload/restoration and world-edge behavior;
- failed delivery, retry, stalled callbacks and safe work supersession;
- replacement fallback and any unsupported local-correction handling;
- acceptable operating capacity and gameplay latency.

This ADR chooses none of those fallback policies. It does not authorize targeted
fail-visible, blanket whole-chunk disclosure, stale output or silent dropping as an
answer to overload or missing data. Geometric budgets and the 8,192-visit compatibility
ceiling are no longer future requirements; remove their runtime dependencies safely
rather than leaving a hidden collector call in an adapted path.

## Implementation checkpoints and evidence

1. A1 records this contract; runtime stays unchanged.
2. Characterize V1 and implement the pure adjacency/target classification in isolation.
3. Adapt dormant initial/resend representation with safe private serialization.
4. Connect bounded local mutation work to tracking-aware correction delivery, after
   resolving the operational decisions needed for that path.
5. Validate capacity, lifecycle/failure handling, exclusive authority and real-server
   behavior before any separately approved activation or V1 removal.

Required future tests include the exact target list; every approved glass category;
source/flowing water and lava; waterlogged unapproved blocks; lava plus another
qualifying neighbor; all six directions and cross-chunk exposure; current-state
resends without discovery history; unchanged world/valid packets; all mutation sources;
V1 scan repair characterization; multiple recipients; stale work including A→air→A;
tracking exit/disconnect; new work during delivery; failed/stale callbacks; finite
work and queue capacity; no idle scans; V1 pass-through and default V2 dormancy.
Minecraft 26.2 state/fluid and Mixin contracts require verification before runtime
implementation. Real-server tests must include glass-based Nether mining.

## A4.3 operational decisions

The owner approves protected-ore-only admission: after a relevant, non-piston authoritative
storage transition, inspect at most six current face neighbors through non-loading access
and admit only protected ores. Preserve ordinary changed-position updates and native mutation
bookkeeping. No new automatic synchronization of silent writes or delta obfuscation is added.
Direct piston movement/finalization exclusion follows A3.5b; indirect consequences remain
eligible. Pending work exists only for exact loaded, valid chunk ownership, with no age expiry,
ore index, recipient discovery history or historical exposure evidence.

Centralized initial experimental limits are 8192 pending/claimed/retry positions per server,
4096 per level and 512 per chunk; 256 examinations and 64 evaluations per server tick;
256 attempt-status checks per tick; inclusive 20-block 3D eligibility; at most two delivery
attempts and a 40-server-tick attempt timeout. These are approved limits, not measured optima.
Coarse group rejection counts toward examination. Deadline enforcement is independent of
status polling and bounded by admitted/claimed work. Capacity exhaustion rejects new positions
explicitly, preserves older reservations and increments aggregate accounting; it does not
trigger eviction, overflow storage, scans or authoritative chunk refresh.

Known non-protection/enclosure completes a candidate; known exposing evidence permits delivery
to all applicable native tracking recipients. No eligible nearby player retains work.
Insufficient evidence retains work while ownership is valid, with fair bounded servicing.
No recipients before handoff consumes no delivery attempt. Partial handoff or delivery failure
consumes an attempt; one fresh retry is permitted, and a second failure discards that failed
work. Missing callbacks time out the attempt, never the candidate by age. Exact obsolete
ownership discards associated work. Independent claims preserve newer arrivals; late callbacks
cannot affect another claim. This explicitly supersedes older unresolved overload/retry and
lossless-outstanding-work language where it conflicts with these bounded policies.

Initial missing-neighbor preservation and known non-exposing world-height boundary treatment
remain as approved in A2.2c.2; dynamic revelation still requires known exposing evidence.
There is no periodic terrain scanning or historical reconstruction. V1 remains the active
default, V2 remains default-false, and the retained legacy authoritative correction bypass is
an activation blocker rather than the intended final stateless recovery policy.

## A4.4b.1 retirement of historical output responsibilities

Approved: retire ordinary-update disclosure accounting, baseline requirements for initial
output, historical commitments and positional/terminal correction recovery. Correction debt
and VISIBLE_ONLY state must not cause authoritative whole-chunk output. Every normal initial
send/resend uses current stateless adjacency, subject only to approved individual-section
transformation/size fallback. Native ordinary packet identity, arguments, callbacks, ordering
and exception behavior are preserved without replacement interception.

Native Minecraft owns initial chunk transmission failure handling. AntiXray adds no retry,
refresh, failure debt or persistent protection bypass; authoritative serialization and append
failures propagate. A later normal send recalculates current representation, but a subsequent
resend is not guaranteed. A4.3 bounded revelation failure policies remain separate and unchanged.

Current-residency membership may remain temporarily for exact output ownership; historical
bindings and occurrences must not determine bytes or output eligibility. Block/biome snapshots
and exhaustive freshness checks remain through this checkpoint; their deliberate replacement
under a verified synchronous contract belongs to A4.4b.3. Orphaned foundation removal belongs
to A4.4b.2. These decisions supersede earlier transitional correction-bypass requirements and
its activation-blocker status once disconnection is verified; they do not authorize V2 activation.

### A4.4b.2 implementation follow-through

The approved historical foundation removal is complete: native tracking-view membership
and exact operational lifetime replace historical residency checks for initial output.
Occurrence, inventory, binding, disclosure and correction machinery are retired, not
reimplemented. Native storage and packet operations remain authoritative. The shared
serialized payload owns its outcome without replaced-position metadata. Existing block/biome
snapshots and exhaustive freshness checks remain explicitly deferred to A4.4b.3.
Independent observation/shadow components remain outside this removal scope.

### A4.4b.3 accepted synchronous construction boundary

Operational initial output removes authoritative section snapshots and exhaustive content
freshness comparisons. Extraction, stateless preparation, private serialization and append
execute synchronously without yielding or reentrant authoritative mutation. Native block-entity
`getUpdateTag` callbacks occur after extraction and remain untouched; external callbacks
that mutate terrain or pump tasks are outside this supported compatibility contract.
Exact ownership/layout checks, native handoff, private copying for transformation, defensive
serialized bytes and established section fallback/exception behavior remain required.
No hashes, versions, historical caches or replacement synchronization machinery are introduced.

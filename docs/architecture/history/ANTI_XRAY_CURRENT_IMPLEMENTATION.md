> Historical checkpoint evidence through A4.5b.1. Relative source references describe that revision.
> Current architecture: [stateless implementation](../ANTI_XRAY_CURRENT_IMPLEMENTATION.md).

# MundoZ AntiXray Current Implementation

## Checkpoint A4.4b.3 — synchronous output without content snapshots

`MinecraftChunkOutputCoordinator` no longer captures `SectionEvidence`, copies authoritative
sections for freshness, or compares every block and biome before/after preparation and
before handoff. Per section this removes one snapshot copy and record, three passes of
4,096 block comparisons plus 64 biome comparisons, and the per-chunk evidence array.
Minecraft's internal copying/palette work is distinct from those application-level passes.
The preparer's lazy private transformation copy is unchanged. These are source-level
operation reductions, not measured performance improvements.

The supported path is native `PlayerChunkSender.sendChunk` → packet construction →
`extractChunkData` → section preparation/private serialization/append → native handoff.
Section extraction runs synchronously on the server thread without yielding, task pumping,
loading requests or mutation callbacks. Prepared bytes are appended within the same call;
no world evidence crosses an asynchronous or lifetime boundary. Nested chunk-output entry
is rejected and the operation scope is always cleared in `finally`.

Native construction invokes block-entity `getUpdateTag` after section extraction. Those
callbacks are neither intercepted nor suppressed. Arbitrary external callbacks that mutate
authoritative terrain, pump tasks or invalidate this synchronous contract are outside the
guaranteed compatibility boundary. Same-thread execution is not universal mutation safety.
Final structural checks do not purport to detect arbitrary content changes from such callbacks.

Ownership and layout checks remain at scope entry, each section admission and handoff:
exact active server/level, live FULL chunk, section identity/order, player level and connection,
native tracking-view membership (including pending initial transmission), expected sizes,
destination identity and packet backing-array association. Section-reference and size arrays
remain structural metadata. Redundant checks after uninterrupted preparation and during
buffer inspection are removed. Private serialization, defensive bytes, exact-size checks
and authoritative world immutability remain unchanged.

Only existing section transformation failures receive section fallback. Structural violations,
authoritative serialization failures, append failures and native send failures still propagate;
there is no whole-chunk recovery, failure debt or retry. A4.3 admission, servicing, ownership,
limits, claims, retries and deadlines are unchanged. V1 remains unchanged and active by
default; V2 remains default-false; optional shadow diagnostics remain supported.

Four snapshot-only tests are retired; ownership, reentrancy, serialization and native behavior
coverage remains. Structural tests prohibit coordinator section copying/content scans and
characterize native extraction ordering. Independent observation components remain for A4.5.
Earlier checkpoint descriptions below are historical, not current snapshot requirements.


## Checkpoint A4.4b.2 — obsolete runtime foundation removed

Historical residencies, protected inventories, occurrence identities/watches, bindings,
baselines, disclosure commitments, ordinary-update accounting, correction services and
containment are removed, together with their binding-dependent geometric preparation
and delivery chain. Independent observation policies and optional shadow diagnostics remain.
Earlier checkpoint sections below describe migration history, not current dependencies.

Initial V2 output validates exact active server/level lifetime, live FULL chunk and section
identity, player level/connection and native `ChunkTrackingView.contains` membership.
Pending initial transmission is eligible; revelation's pending-send exclusion is not used.
There is no replacement residency registry. Native packet identity, handoff and failure
behavior remain unchanged, with no authoritative whole-chunk recovery or historical bypass.

Mutation processing consumes the matching piston marker before the native storage call
(including no-ops), captures mutable positions, executes storage exactly once and admits
through the existing protected-only non-loading path. Historical observation no longer
preconditions admission. Native errors propagate; admission RuntimeExceptions cannot
replace the result of completed storage. Existing pending work is not cancelled by pistons.

Server/level attachments retain only exact lifetime ownership. A4.3 keeps lazy allocation,
server-wide limits, independent reserved claims, retry/deadline semantics and late-callback
rejection. Fabric chunk unload/FULL-loss events, level removal and shutdown perform existing
operational cleanup. Legacy tracking, ticket-availability and player-removal Mixins are
removed; native tracking is unchanged. The previously disconnected ordinary-update and
baseline Mixin implementations are also removed. No new scheduler or tracking registry exists.

The writer exposes one immutable `MinecraftSerializedSection` payload and its outcome;
obsolete replaced-position metadata/list transformation APIs are removed. Defensive byte
ownership, one serializer, private preparation, exact-size compatibility and section fallback
semantics remain. Operation-local block/biome copies and exhaustive freshness traversals,
section ordering and packet backing-buffer association are deliberately retained for A4.4b.3.
These are remaining initial-output costs, not historical representation dependencies.

V1 remains unchanged and active by default; V2 authority remains default-false. Removed
retained state and source-level work are not measured performance improvements. A4.5 will
audit independent remaining architectural debt; this checkpoint does not remove unrelated
observation components or activate production V2.


## Checkpoint A4.4b.1 — legacy output and correction runtime disconnected

Normal V2 sends/resends always use `MinecraftAdjacencySectionPreparer` through
`MinecraftChunkOutputCoordinator`. Historical correction debt, in-flight correction
claims and VISIBLE_ONLY residency cannot select authoritative whole-chunk output.
The existing section writer fallback remains unchanged; it is not a chunk recovery policy.

`ServerCommonPacketListenerMixin` and `PlayerChunkSenderBaselineMixin` are no longer
registered. Native ordinary updates (including stateless revelation packets) retain their
original packet, callback and handoff behavior without reconstruction, occurrence capture,
binding acquisition or disclosure accounting. Baseline acquisition is not a send prerequisite.
The old component classes remain disconnected pending A4.4b.2 cleanup.

The lifecycle callback no longer creates or services `MinecraftCorrectionTickDriver`.
A4.3 revelation alone is serviced through the existing authority-gated END_SERVER_TICK
boundary; its shared budgets, reservations, independent claims, retries, deadlines and
cleanup are unchanged. The retired terminal adapter has no whole-chunk output entry point.

Initial chunk handoff executes the original native send operation. Construction, authoritative
serialization, append and native transmission exceptions propagate; no failure callback is
added, no historical debt is created, and no AntiXray resend/refresh is scheduled. Native
Minecraft owns connection failure behavior. A later normal send, if one occurs, recalculates
current protection; no subsequent resend is guaranteed.

Exact active server/level ownership, current recipient residency membership, connection,
live FULL chunk and section association remain checked. This residency membership is a
transitional ownership check only, independent of baseline, bindings and terminal state.
Section order, exact destination/backing-buffer identity, size compatibility and complete
private preparation before append are retained. Block/biome snapshots and exhaustive
comparisons remain before/after preparation and at handoff. Historical binding collection
and occurrence/ABA validation are removed: current-state snapshots do not reconstruct ABA.
A4.4b.3 will deliberately replace the remaining snapshot/freshness contract.

Remaining A4.4b.2 work: registered tracking and availability hooks still maintain legacy
residencies/containment; mutation coordination still runs occurrence bookkeeping; server
and level owners still house those components. They no longer authorize authoritative
chunk bypass or drive correction delivery. Independent shadow diagnostics remain supported.
V1 stays unchanged and active by default; V2 remains default-false, with no activation here.

Source-level reductions include baseline scans, binding collection, ordinary-update
reconstruction/accounting, failure-debt callbacks and correction servicing. No measured
performance improvement is claimed. Prior checkpoint descriptions below are historical;
this section supersedes their connected baseline/accounting/correction and bypass status.


## Checkpoint A4.3 — bounded operational stateless revelation

The authority-gated storage wrapper now calls
`MinecraftRepresentationMutationCoordinator.observeOperationalSectionWrite`. It consumes
piston origin before the original storage invocation (including no-ops), preserves one
native operation and the existing mutation/occurrence bookkeeping, and admits only after
healthy observation. Disabled authority returns directly through the existing native path.
Piston and irrelevant transitions are rejected before candidate allocation or ownership
resolution. No older pending work is cancelled by these rejection paths.

`MinecraftMutationRevelationAdmission` groups the six face neighbors by exact target chunk,
reads at most six current authoritative section states through validated non-loading access,
and inserts only currently protected ores. Non-protected candidates have an explicit
NOT_PROTECTED outcome. There is no exposure evaluation, terrain scan, ore index or palette
cache at admission. The original changed position is synchronized by ordinary notified
Minecraft updates; deliberately silent writes are not automatically synchronized.

`MinecraftServerRepresentationRuntime` lazily owns one `MinecraftStatelessRevelationRuntime`
only under V2 authority. Existing END_SERVER_TICK registration services it; no second tick
registration or background scheduler exists. Runtime-local tick identity prevents duplicate
execution. Level/chunk/section rotation and native current tracking/proximity select only
existing mutation work. Initial representation has no proximity restriction. Eligible raw
candidates go directly to `evaluateAndDeliver`, with one fresh exposure evaluation per target
in that operation and shared positional packets for all applicable trackers.

`MinecraftRevelationLimits` centralizes experimental limits: 8192 reserved positions per
server, 4096 per level, 512 per chunk; 256 examinations, 64 evaluation slots and 256 attempt
status checks per server tick; inclusive 20-block 3D radius; two attempts and a 40-tick delivery
deadline. Coarse group visits and rejected candidate checks consume examinations. Evaluation
slots are conservatively charged even if recipients disappear before evaluation. Native
tracking enumeration and packet fanout still scale with tracking-player count; these are
operation bounds, not measured CPU/latency guarantees or a packet-byte budget.

Independent claims reserve capacity alongside newer pending arrivals. Selective settlement
completes known non-protected/enclosed targets and successfully written positive targets;
insufficient evidence remains unresolved. Distant work has no age expiry. Each claim has
bounded per-position failure counts; a failed or partial handoff, or missing callback, permits
one fresh retry, then discards that failed work. No recipients before handoff consumes no
attempt. Retry work is also proximity-gated and remains reserved. Unresolved claimed work
is serviced at most once per tick and rotates with new pending work. Local write success
is not proof of client receipt.

Outstanding delivery jobs reference reserved claims, not a separate overflow queue.
A waiting-attempt rotation supports the independent 256-status-check budget. A deadline-
ordered index expires only due attempts, independently of that rotation. At most 64 attempts
can start per serviced tick, hence ordinarily at most 64 deadlines become due per tick.
After skipped tick observations, overdue cleanup is still bounded by the existing 8192
reservation limit, never an unbounded scan. Cancellation removes both operational indexes;
late callbacks cannot mutate newer claims. No candidate-age timer is used.

Native ServerChunkEvents unload/FULL-loss callbacks remove exact ownership and cancel
attempts; replacement detected during admission/selection also invalidates obsolete work.
Cleanup may inspect at most the level's 4096 reserved claims; it reads no terrain. Level
removal, root failure and shutdown close owned work and release the shared reservations.
No work survives chunk reload. Capacity exhaustion preserves older pending/claimed work,
returns explicit rejection and increments an aggregate counter; admission resumes as capacity
is released. There is no eviction, overflow storage, per-position logging or chunk refresh.

V1 remains unchanged and active by default. V2 remains default-false. Independent shadow
diagnostics are preserved. The A4.1 baseline inventories, bindings, legacy ordinary-update
accounting, freshness traversals and correction-driven authoritative output bypass remain
transitional; stateless delivery never invokes that recovery path.

Operational transport callbacks record counts only; they do not schedule server-side
finalization tasks. The runtime's 256 status-check allowance includes immediate checks
of newly created attempts as well as existing attempts. Deadline checks are separately
bounded as described above. Standalone delivery retains its previous callback-dispatch
contract for existing consumers and tests.

## Checkpoint A4.2 — opt-in bounded mutation admission

`MinecraftRepresentationMutationCoordinator.observeSectionWriteAndAdmit` is an explicit
opt-in entry point supplied with `MinecraftMutationRevelationAdmission`, which owns only a
reference to a caller-supplied bounded `MinecraftPendingRevelationWork`. There is no production
caller, installed pending-work instance, registry, activation setter or capacity default.
`LevelChunkMutationMixin` still consumes the piston marker and invokes the existing
no-admission `observeSectionWrite` entry point; it has not changed.

The opt-in path bypasses capture/coordination/admission under disabled authority. Under V2
it consumes the current matching piston marker before storage, including no-op writes,
then executes the same native operation and existing continuity/ownership bookkeeping once.
Only healthy observed outcomes can reach admission. Native results and exception behavior
are preserved. Admission RuntimeExceptions are returned as FAILED with the original storage
result, never relabeled as a failed authoritative mutation; fatal errors propagate. Partial
admission is not rolled back. Unconfirmed per-position outcomes remain explicit null entries
in a FAILED report, not successful completion. Reports are synchronous operational results,
not retained exposure evidence or automatic retry instructions.

Admission rejects disabled authority, direct piston origin and non-relevant transitions
before candidate allocation or target ownership lookup. `createsExposure` remains the only
relevance classifier. Relevant transitions derive only six packed face-adjacent positions
(five at a known build-height boundary), never P itself. The small array is partitioned by
target chunk without a second grouping index. A live/FULL source check precedes admission;
each horizontal target chunk is resolved once with `getChunkNow`, then existing container
admission revalidates exact live ownership per bounded batch. Source-group ownership uses
the supplied source object. Missing/stale/non-FULL targets, duplicates and capacity rejection
retain the existing outcome semantics. Closed/foreign owners and other admission failures
are explicit FAILED outcomes. No terrain reads, exposure evaluation, recipients or packets
are involved. Previously admitted work is not cancelled by piston or irrelevant transitions.

At most three chunk groups and six candidate admissions occur per transition. Caller limits
may split a group into smaller batches (at most six total). Temporary primitive batch arrays
and existing admission-enum arrays are bounded by those six candidates; no per-candidate
result objects or BlockPos allocations are required. Rejected admission uses shared immutable
results. The opt-in coordinator still captures its existing immutable source position and
uses an invocation-local attempt/result; this is not an allocation-free or measured speed claim.

A4.1 baseline inventories, bindings, freshness checks and exceptional authoritative-output
bypass remain transitional and unchanged. No pending servicing, proximity, evaluation or
delivery integration was added. V1 stays active and unchanged; V2 stays default-false.

## Checkpoint A4.1 — authority-gated stateless initial chunk output

Normal V2 native chunk sends/resends now follow `PlayerChunkSenderMixin` →
`MinecraftChunkOutputCoordinator.writeSection` → `MinecraftAdjacencySectionPreparer.prepare`
→ `MinecraftSectionRepresentationWriter.appendSerialized`. The section redirect, native
packet constructor, exact backing-buffer association and native connection handoff are
reused. V1 remains unchanged and active; default-false V2 bypasses this preparation.
Shadow evaluation and validation are unchanged. Earlier checkpoint descriptions of the
preparer as disconnected describe its status before A4.1.

For OPEN_PROTECTED residency with correction summary NONE, each section is prepared
once from current authoritative adjacency. Legacy geometric composition is not also run.
No disclosure approvals or commitments determine normal initial bytes, even on a resend
with previously disclosed occurrences. Initial output has no proximity or camera input.
The existing ten targets, explicit exposure categories, fourteen replacement states,
non-loading reads, unavailable-neighbor preservation, lazy private transformation and
exact-size writer fallback semantics are unchanged.

Transitional containment is deliberately unchanged: VISIBLE_ONLY residency OR any
non-NONE correction summary selects the existing AUTHORITATIVE composer branch for the
whole chunk. This includes positional debt and in-flight claims, not only whole-chunk
corrections. It affects ordinary native initial sends and resends as well as terminal
correction sends. A successful normal baseline creates no such debt; baseline failure,
availability/ownership containment or retained output failures can establish these states.
An ordinary authoritative send does not clear outstanding correction work. The exceptional
composer still performs legacy exposure accounting. No new bypass condition was added.
This can expose unrelated enclosed ores during recovery and is not the intended steady-state
stateless policy or an approved routine dynamic-revelation mechanism.

Legacy baseline acquisition remains for connected ordinary-update capture/accounting,
occurrence continuity and correction consumers. `MinecraftCorrectionReadiness` still
validates the existing residency/components. The operation-local chunk evidence retains
section snapshots, block/biome comparisons and current-binding checks (including ABA
rejection); only its disclosure-history check is omitted for normal stateless output.
This preserves existing output safety, but retains baseline inventories/bindings, binding
lookup traversal, snapshot copies and repeated freshness traversals. The preparer itself
still copies lazily at most once; the entire output operation is not a one-copy path.

Before representative V1/V2 performance comparison, resolve those transitional consumers
and the need for retained snapshots/occurrence checks, delimit or replace exceptional
whole-chunk authoritative recovery, and complete the intended runtime integrations.
Current operation counts are not performance measurements. Existing cleanup, failure
accounting, terminal correction delivery and pending-work ownership are preserved.
No dynamic admission, servicing, proximity integration or revelation delivery was connected.

## Checkpoint A3.5b — direct piston mutation classification

Two authority-gated Mixins scope only direct native mutation calls: three `setBlock`
plus two `removeBlock` sites in `PistonBaseBlock.triggerEvent`, five `setBlock` sites
in `moveBlocks`, two `setBlock` sites plus `Block.updateOrDestroy` in
`PistonMovingBlockEntity.tick`, and one `setBlock` in `finalTick`. This covers direct
extension, retraction, sticky movement and deferred/forced finalization. Neighbor
notifications, entity movement and entire piston events are not placed under a blanket
exclusion scope. Player destruction of piston parts is not excluded by block identity.

`MinecraftPistonMutationContext` holds only the current call's exact level, captured
integer coordinates, consumed flag and outer context on its thread. Each wrapper
restores its prior context in `finally`, including native failure and no-write paths.
`LevelChunkMutationMixin` consumes only the top matching marker before the original
storage operation, including matching no-op and failing writes. A consumed or mismatched
inner scope never searches outer scopes. Later callback writes cannot reuse a consumed
marker. Normal secondary fluid, block, explosion and mod writes remain eligible.

The consumption boolean is reserved for future revelation admission. There is no
production admission caller in this checkpoint, and the storage hook intentionally
does not use the result to skip its existing coordinator. Ownership, occurrence,
containment, pending work and ordinary packet delivery are unchanged. No context or
historical state is transferred into pending work. Native callers modified by mods to
perform another same-position write before the intended storage write are outside the
verified direct-call ordering contract; arbitrary causal provenance is not inferred.

Under V1, wrappers check existing authority and call native operations directly without
position capture, context allocation or thread-local access; the existing mutation-hook
bypass remains intact. Under V2, each intercepted direct call allocates one temporary
context and performs constant-size coordinate matching at storage writes. Nested scopes
use only the call stack's context chain; outermost exit removes the thread-local value.
These are source-level costs, not measured performance or allocation-free guarantees.
V1 remains active and unchanged, V2 remains default-false, and no revelation scheduling
or delivery integration was added.

## Checkpoint A3.4 — disconnected stateless revelation delivery

`MinecraftStatelessRevelationDelivery.evaluateAndDeliver` accepts a bounded batch
of positions in one exact chunk. Callers can pass eligible candidates directly or
positions from older positive evaluations. It evaluates each distinct candidate once
using `MinecraftLocalRevelationEvaluator`; callers must not perform an identical
immediate pre-evaluation. Only fresh known positives produce positional updates.
No player-specific exposure evaluation or delivery-distance restriction is applied.

Native trackers are obtained once per batch using `getPlayers(chunkPos, false)`;
pending initial transmissions are excluded by native tracking. Exact registered level,
live FULL chunk, player/listener association, connection and native tracking are checked
before handoffs and again before completion. One block-update packet per positive
position is shared across recipients. Native getters, construction and handoff must
not reenter world mutation or pump tasks during the synchronous operation. Concrete
target state is checked before each handoff; arbitrary mod-induced reentrant geometry
changes are not covered by this contract.

Outcomes distinguish pending writes, successful local writes, no recipients, stale
ownership, invalidated candidates and delivery failure. Mixed batches send positives
but report invalidated coverage rather than whole-batch success. Per-target evaluation
entries are diagnostic only, not reusable authorization. A normally returned send is
a handoff, not client receipt; even successful asynchronous local writes cannot prove
client receipt. Partial failures never become success. Callbacks record counts only;
server-thread completion follows sealing of all sends and revalidates ownership.
Duplicate and late callbacks cannot settle canceled attempts. Rejected completion
dispatch is surfaced as failure when the owner next reads the outcome.

An attempt retains temporary ownership and callback accounting, no packet or block
state. Terminal completion/cancellation releases ownership references. Missing callbacks
remain pending until explicit cancellation; no retry, timeout or global attempt store
is introduced. Pending-claim completion, cancellation wiring, no-recipient treatment,
partial-batch recovery and retry decisions remain future integration work.

For B supplied positions and R native trackers, temporary selection/evaluation data
is O(B + R), packets O(B), and callback flags/handoffs O(B*R). The caller supplies the
batch limit; fanout multiplication is checked before output. Native tracker lookup
traverses Minecraft's players and allocates a list. These are operation characteristics,
not measured performance or total servicing bounds. No persistent discovery state,
whole-chunk fallback, scheduler or production caller was added. V1 remains active,
V2 default-false, and existing ordinary-send wrappers remain unchanged.

## Checkpoint A3.3b.3 — disconnected proximity eligibility

`MinecraftProximityRevelationEligibility.select` selects only already-pending
positions. It uses current player position and the candidate block center:
three-dimensional squared distance must be at most 400 (inclusive 20 blocks).
This permits evaluation, never proves ore exposure. Initial section representation
is unchanged and independent of proximity. No candidate is associated with the
activating player, and no player or position history survives a selection call.

The pending container now uses linked primitive chunk/section maps instead of
unordered maps. Their own order supplies rotation; no parallel index or work queue
was added. Each turn visits at most the caller's group budget and the initial chunk
count, once per chunk, considering one rotating section in each accessible chunk.
Unavailable and stale groups consume turns; stale ownership is canceled and missing
or inaccessible data remains pending. Empty work, an outstanding claim or a zero
budget returns before chunk/tracker lookups. Negative budgets reject explicitly.

Native `ChunkMap.getPlayers(chunkPos, false)` is called at most once per visited
accessible chunk. Minecraft's `isChunkTracked` checks the tracking view and excludes
initial transmissions still pending in `PlayerChunkSender`. Exact-level, connected,
non-removed players with matching accepting listeners qualify. A section's block-center
bounds permit coarse rejection; candidates then receive exact squared-distance checks.
The first qualifying player suffices. Player references are local to this turn only.

Every exact candidate check, including rejection, consumes the shared candidate
budget. Examined candidates rotate to the tail without leaving pending storage.
At most the initial section population is examined per visit. Chunk/section rotation
advances even on rejection, so subsequent turns reach other work; newly admitted
groups/positions append behind existing work. This is bounded traversal, not a tick
scheduler or a latency guarantee. A turn may return empty although another section
is eligible and will be considered on a later turn.

At most one section supplies a claim, bounded by both the examination budget and
the existing claim limit. Selected entries are removed only after selection succeeds;
exceptions leave all work pending. A bounded primitive selection buffer is allocated
only on the first positive; partial selection trims it into the exact claim array.
No complete membership snapshot or terrain scan is performed. Existing capacity
reservations, newer arrivals, failure restoration, cleanup and stale completion
contracts are preserved. Direct claims consume the current rotated pending order.

Group and candidate budgets do not bound CPU independently of player count:
native tracker lookup scans Minecraft's player set and allocates its result list.
Coarse and exact checks may each examine every returned tracker. For G visited
groups and C examined candidates, this adds player-dependent work up to O((G+C)P)
for P level players, plus operations on the capacity-bounded storage. Hash resizing
and primitive-array copies are not constant-time work.
No benchmark improvement is claimed, and no speculative player index was introduced.

This component is disconnected from production execution. Movement can affect a
future servicing call only for existing mutation-originated work; it creates no
positions. Current exposure evaluation, native delivery recipients and packet handoff
remain separate future integration. V1, the ten-target rule, initial preparation,
default-false V2 authority, A3.1b guards and independent shadow diagnostics are unchanged.

## Checkpoint A3.3b.2 — disconnected bounded pending revelation work

`MinecraftPendingRevelationWork` owns unresolved candidate evaluations for one exact
`ServerLevel`, on its server thread. It is not instantiated by production code.
It retains packed positions, exact chunk references and temporary claim ownership,
never block states, exposure results, recipients or discovery history. The ten-target
default, exposure/replacement policies, V1, default-false authority and four A3.1b
guards are unchanged.

Sparse storage is a primitive chunk-key map, primitive section-Y maps and primitive
insertion-ordered position sets. There is no second position index. Empty groups
are removed after their pending and claimed work ends. `hasPending(chunkKey,
sectionY)` queries existing storage only; future proximity selection can address
groups without scanning terrain. It is not proof of current chunk accessibility.

All three limits are constructor arguments: retained entries, admission batch size
and maximum claim size. There are no production defaults. Admission validates a
bounded array for one supplied chunk, resolves that exact live FULL chunk once for
the whole batch, and returns one outcome per input: ADDED, DUPLICATE,
CAPACITY_EXHAUSTED, UNAVAILABLE or STALE_OWNER. Malformed batches reject before any
admission. Neither the input array nor per-position objects are retained. Duplicate
pending entries still report DUPLICATE at capacity; rejected entries remain the
caller's responsibility. No eviction, fallback or overload recovery is implemented.

`claim` selects one requested section, moves at most the caller's visit budget and
configured claim limit into one private primitive array, and leaves unfinished work
pending. There is at most one outstanding claim per container. Claimed entries keep
their capacity reservation. A newer arrival at a claimed position is separate work
and needs another entry of capacity. Success settles only the claim; failure restores
its positions and merges newer duplicates, releasing duplicate reservations.
Indexed claim reads do not expose the mutable array. Terminal completion or cleanup
releases the claim's positions and owner; stale/foreign completions cannot settle
another claim. Completion is not proof of packet handoff or client receipt.

Admission and claims require exact level/chunk association and non-loading FULL
accessibility. A validated replacement chunk cancels only the previous owner's
work. Completion detecting replacement is stale; temporary missing/FULL-unavailable
data restores the claim instead of accepting success. `removeChunk(expectedOwner)`
cleans up only that exact owner without world lookup. `close()` is idempotent and
ends all work and future admission. Chunk-unload, level-removal and shutdown hooks
are future integration responsibilities, not registered by this container.

For an admission batch of B entries, B is capped by its supplied limit: one
structural position pass, at most one admission pass, one chunk lookup and one
B-element outcome array. Claim extraction and restoration visit at most K entries,
where K is the configured/caller claim bound; there are no full membership snapshots
or section scans. Capacity counts pending plus claimed entries, including a newer
duplicate of a claimed position. Chunk/section groups are bounded by retained work.
Hash probing, resizing, array clearing and Minecraft internals are not constant-time
primitive operations; these are entry/visit bounds, not measured CPU or byte budgets.
Cleanup releases owned data, and level close clears a capacity-bounded map.

Future integration must impose server-wide admission/work budgets across levels,
service claims, revalidate fresh state through the A3.2 evaluator and validate delivery
ownership separately. This checkpoint adds no evaluator invocation, scheduler,
proximity rule, mutation hook, packet output, piston/explosion specialization or
refresh. Overload policy remains explicit future work; the owner's direction is to
prioritize server performance over perfect dynamic revelation completeness, without
silently selecting a discard policy in this checkpoint.

## Checkpoint A3.3b.1 — default protection selection

The shared V2 default rule protects exactly ten targets: diamond and deepslate
diamond, ancient debris, iron and deepslate iron, gold and deepslate gold,
nether gold, emerald and deepslate emerald. Coal, copper, lapis, redstone
(including deepslate variants) and nether quartz are excluded by default.
All existing identities and mappings remain; individual configuration is future work.

Exposure and replacement policies are unchanged. The disconnected section preparer
and local evaluator inherit the revised selection. Optional shadow evaluation also
uses the revised default classification, so excluded ores are now NOT_PROTECTED
there; V1's active implementation and its target selection are unchanged.
V2 remains default-false and A3.1b authority guards remain intact.

Future dynamic work has an approved 20-block eligibility radius. Movement may
activate existing mutation-originated pending work, never scan unchanged terrain.
Valid revelations may be shared with all applicable tracking recipients; native
tracking still controls chunk distribution. Initial protection and the adjacency
exposure predicate are not distance-limited. Piston-originated mutation exclusion
is an owner requirement awaiting technical feasibility verification. None of
pending work, proximity scheduling, piston exclusion, explosion handling or chunk
refresh is implemented here.

V1 is the practical performance baseline. Owner production testing established no
measurable performance improvement and no observable degradation; these are not
controlled benchmarks. Prefer simplicity and sufficient protection. Comprehensive
comparative performance testing is deferred until V2 is functionally complete.

## Checkpoint A3.2 — disconnected mutation relevance and local revelation

`MinecraftExposureBlockClassifier.createsExposure(oldState, newState)` rejects
canonical no-ops, then same-block property changes, then non-exposing new states,
then already-exposing old states. It reuses the explicit exposure classification.
Rejected neighboring work performs no world reads, candidate-position allocation,
queue admission, recipient lookup or packet construction.

`MinecraftLocalRevelationEvaluator` evaluates only the six face neighbors of an
admitted mutation, never P or diagonals. It reads each available target freshly,
rejects non-protected blocks before adjacency, and reuses the evidence policy.
Only known exposed targets are returned. Enclosed targets, insufficient evidence
and unavailable targets produce no revelation; malformed structures reject.
Known exposure wins over unavailable neighbors. Known world-height boundaries
remain non-exposing, and candidates outside the build height are skipped.
Initial section preparation still preserves ores with insufficient evidence.

P remains synchronized by ordinary notified Minecraft updates; these can disclose
enclosed ores, including placement, identity replacement and property updates.
There is no delta obfuscation, placement provenance or automatic synchronization
of deliberately silent writes. Future hook integration must address notification
limitations separately. Admission describes a past storage transition, not proof
of current exposure: brief exposure ending before evaluation is not reconstructed.
Unavailable evidence can leave a reveal unresolved until a later relevant event or
fresh chunk preparation; no retry or availability-triggered work is introduced.

Package-private `MinecraftAuthoritativeAdjacencyAccess` shares the section reader's
server-thread, source/shape validation and non-loading FULL access. Initial
preparation retains one reader/four lazily resolved cardinal references per call,
no per-position reader allocation, one traversal and at most one private copy.
Local evaluation creates readers only for protected targets, retaining references
only within the synchronous call. Face order remains NORTH, SOUTH, EAST, WEST, UP,
DOWN; prioritizing P would require remapping the existing face contract or an extra
preliminary read. Historical mutation state is never used as exposure evidence.

An admitted mutation evaluates at most six target states and six adjacency facts
per protected target: at most 42 block-state reads. Boundary facts need no read;
early exposure stops evaluation. At most six target chunk lookups and two lazy
cardinal lookups per protected target are possible (18 `getChunkNow` calls as a
conservative bound: one position can border at most two horizontal chunks); there are no loading calls or scans. Results contain at most
six immutable positions, allocated only for positives, with bounded list storage;
no authoritative state is retained. Delivery must revalidate current state and
ownership. These are source-level operation bounds, not measured JVM performance.

V1's radius-four 729-position scan can incidentally repair unrelated exposed ores;
the local evaluator deliberately does not select them. Existing legacy scanners,
occurrence/disclosure machinery, correction and output paths are unchanged. The
four A3.1b guards are unchanged; V1 remains active, authority remains default-false,
and independent shadow diagnostics remain supported. These components have no
production mutation, scheduling or delivery caller.

Bounded pending work, coalescing, chunk ownership/cleanup, native tracking recipients,
batch recipient lookup, ordinary update ordering, delivery failure/retry/overload
and stale completion isolation remain future integration decisions. No discovery
history, monitoring, activation or A3.3 integration is included.

## Checkpoint A3.1b — authority-gated foundation admission

Foundation ownership being `ACTIVE` does not authorize V2 processing. Four native
entry points now query the existing default-false representation authority before
V2-specific work:

- `LevelChunkMutationMixin`: before the capturing supplier and mutation coordinator.
- `ChunkMapTrackingMixin`: before wrapping added/removed consumers.
- `PlayerChunkSenderBaselineMixin`: before baseline/inventory/binding acquisition.
- `ChunkMapAvailabilityMixin`: before old/new FULL status capture and coordination.

Under V1, each boundary directly invokes the original operation once, with its
original arguments, result and exception propagation. Tracking creates no V2
residencies; baseline sends acquire no protected inventories, bindings or occurrence
interests. Mutation processing performs no immutable position capture, live-chunk
lookup or occurrence/containment bookkeeping. The authoritative V2 branches and
coordinator contracts remain unchanged. Descriptions of these operational paths
below apply only after authority admission, or to direct controlled component tests.

Explicit shadow evaluation and shadow validation remain independent startup-fixed
diagnostics under V1; neither requires these four foundation paths. Validation-only
mode does not enable shadow evaluation or foundation admission. Server/level
attachment initialization, unload/player-removal/shutdown cleanup and existing tick
authority checks remain intact, including cleanup of empty ownership.

Residual work includes Mixin dispatch, level/server access, the authority query and
native operation invocation (including its varargs/boxing boundary), plus existing
lifecycle initialization, cleanup and unrelated send wrappers. Eliminated operations
are source-level facts, not measured JVM allocation or performance guarantees.
Runtime authority switching is unsupported: future exclusive startup authority must
be selected before tracking and baseline admission. V1 remains active; the stateless
section preparer remains disconnected from production output. This checkpoint adds
no revelation, output integration or activation controls.

## Checkpoint A1: approved direction versus existing code

[ADR 0012](../decisions/0012-v1-derived-stateless-antixray.md) is the authoritative future architecture. It approves ore-only,
six-neighbor exposure, explicit water/glass categories, lava exclusion, stateless
resends and bounded event-driven revelation. It prohibits discovery commitments
and geometric/periodic observation in the future AntiXray runtime.

This checkpoint changes documentation only:

- **Active V1:** broad non-occluding/nonempty-fluid exposure (including lava),
  broader targets including lava/geodes/tuff slabs, private section output and
  actor-only radius-four post-break revelation remain unchanged.
- **Existing dormant V2:** geometric preparation, disclosure commitments, occurrence
  bindings and their accounting/recovery machinery remain implemented. The authority
  query stays default-false. Existing tests establish those old contracts, not
  compliance with the new architecture.
- **Approved future runtime:** adapt private serialization and necessary delivery
  ownership/claims; remove discovery duties and geometric dependencies. Do not carry
  old lifecycle machinery forward solely to preserve superseded guarantees.

The following sections retain historical implementation detail and incremental
readiness statements. Any references to required periodic observation, monotonic
resends, commitment-before-output or geometric activation gates describe the previous
contract, not additional requirements of ADR 0012. No new exposure policy, mutation
producer, activation or component removal has been implemented by A1.

## Checkpoint A2.2c.2: disconnected stateless section preparation

`MinecraftAdjacencySectionPreparer.prepare(level, chunk, sectionIndex)` implements
ADR 0012 preparation without a player, binding, geometric context or disclosure
lifecycle. It validates the server thread, exact live FULL source, coordinates and
section/build-height association before palette inspection. It reuses protection,
explicit exposure classification and deterministic replacement selection.

The evidence-based adjacency API distinguishes exposing, non-exposing and
unavailable facts. Known exposure wins even after unavailable facts. Only complete
non-exposing evidence permits replacement; insufficient evidence preserves the
affected authoritative ore, not the entire section. Known world-height boundaries
are non-exposing, preserving V1 behavior. Missing or inaccessible horizontal chunks
are unavailable; malformed/foreign chunks and sections are structural errors.
The original boolean adjacency API remains unchanged.

Reads use authoritative sections and non-loading `getChunkNow`, with at most four
lazily resolved cardinal chunk references held only during the synchronous call.
No diagonal lookup, chunk loading, tickets, task pumping or persistent cache is used.
No-target palette checks and no-candidate paths skip the position traversal. A
participating section selects once (at most fourteen availability-predicate checks),
then evaluates at most 4,096 positions and six faces per protected position, stopping
on known exposure. The first enclosed ore triggers the only private section copy;
subsequent replacements write directly to it. With no required replacements there
is no section copy. There are no replacement-position records, inventories or lists.
Minecraft copying, palette checks, count recalculation and serialization are separate
internal work; these operation bounds are not measured performance improvements.

`MinecraftSerializedSection` owns complete bytes and the selected outcome without
replaced-position metadata. The writer has one exact-size serialization implementation.
Fresh serializer-owned arrays transfer internally; public byte access is defensive.
The old `PreparedMinecraftSectionRepresentation` wraps this payload while retaining
its complete replaced-position set and existing outcome contract. Old composer and
writer consumers retain their disclosure-accounting semantics.

Private copy/write/count/serialization runtime failures use authoritative fallback.
Both transformed size growth and shrinkage reject transformation. Source/adjacency
validation and read failures are outside these catches. Authoritative serialization
failures and fatal errors propagate. Preparation never modifies a destination;
append failure propagates without alternate serialization. No palette compaction or
packet-sizing policy changes are introduced. Authoritative blocks and biomes remain
unchanged.

This path has no production-output caller. V1 remains active and the V2 authority
query remains default-false. No mutation producer, discovery history, periodic scan,
monitoring or packet integration is added. Future A3 work still needs bounded,
coalesced mutation dependencies, current tracking recipients, ordinary-update
characterization and delivery safety, including loss of V1's incidental 729-position
repair scan. No such work is implemented here.

## Checkpoint A2.2b: isolated deterministic section replacement

`DefaultReplacementPolicy` owns one immutable, explicit priority: Stone;
Deepslate Y/X/Z; Netherrack; End Stone; Tuff; Basalt Y/X/Z; Blackstone; Granite;
Diorite; Andesite. The ten materials correspond to fourteen concrete
`ReplacementRepresentation` values. Enum declaration order and ordinals do not
select priority. Existing DEEPSLATE and new BASALT identify their default Y states;
X/Z have explicit values. `ReplacementRepresentationMapper` preserves each exact
approved state in both directions, without a general state registry or fluid,
world-generation, dimension, height or player dependency.

`MinecraftSectionReplacementCandidateSource.selectFrom(section)` is an isolated
once-per-section operation returning an optional concrete state. It uses the same
domain selection policy as existing context evaluation, with early termination and
at most fourteen availability-predicate evaluations. This is not a constant-time
primitive-operation or CPU guarantee: each `section.maybeHas` may inspect palette
entries. Selection adds no position scan, palette copy/compaction, temporary candidate
collection, state insertion or serialization. Constant approved state references and
compatibility enumeration order are reused. Small result/optional and predicate
objects are not claimed allocation-free.

`maybeHas` retains its installed semantics: local palettes can contain unused states;
a global palette conservatively returns true even for an absent state. Neither is
proof of an actual position using the chosen material. Default Y is preferred to X,
then Z, but material priority comes first. Thus nondefault Deepslate beats Netherrack,
unlike V1's default-only preferred checks. New materials are appended after V1's
five material priorities. No arbitrary solid-block fallback is added. Empty selection
explicitly means no approved candidate; future private preparation is approved to
retain authoritative output in that case, a fail-open protection limitation. This
checkpoint does not connect that fallback or change writer failure handling.

The new selector has no production-output caller. Existing `candidatesFrom` remains
list-returning compatibility enumeration derived from the single policy order. Its
expanded candidates and orientation-preserving mappings affect dormant current-binding
preparation and optional shadow evaluation; shadow diagnostics may differ. Their
geometric/lifecycle dependencies are not incorporated into the future stateless
selector, nor is the selector wired into that composer. Existing fixed-buffer and
private-writer safeguards remain unchanged. Active V1 and default-false V2 authority
are unchanged. No adjacency preparation, packet delivery or dynamic revelation is
integrated.

## Checkpoint A2.1: isolated ore adjacency policy

A3.3b.1 supersedes this historical target count. At A2.1,
`DefaultBlockProtectionRule` protected the original 19 ADR 0012 ores, excluding
lava. Existing `BlockIdentity`, Minecraft identity mapping and protection contracts
are reused; mapping lava still does not imply protection. Generation/player placement
is not an input to classification.

`AdjacencyExposurePolicy.shouldObfuscate` consumes a protection decision and a
predicate supplying current qualifying-neighbor facts for NORTH, SOUTH, EAST, WEST,
UP and DOWN. It evaluates zero neighbors for nonprotected targets and at most six
for protected targets, stopping on the first qualifying face. It retains no history,
allocates no per-evaluation collections, and neither selects replacements nor
constitutes runtime output authorization. False facts must mean known nonqualifying
neighbors; missing-data policy is unresolved, not encoded as false or synthetic air.

`MinecraftExposureBlockClassifier` uses an immutable explicit allowlist of 39 block
identities: three air variants, WATER, ordinary glass/panes, tinted glass, and all
16 stained glass and 16 stained pane colors. Minecraft 26.2 exposes stained variants
through `Blocks.STAINED_GLASS` / `STAINED_GLASS_PANE` ColorCollection accessors.
Liquid source/flowing/falling states retain WATER or LAVA block identity. All WATER
levels qualify, all LAVA levels do not. Waterlogged blocks qualify only by independently
approved block identity. No collision, light transmission or generic fluid predicate
is used. Installed fluid conversion APIs and actual-state tests verify this distinction.

Neither adjacency class is connected to production output. A2.2c.2 now reuses
them in disconnected stateless preparation. A2.1 introduced no packet, mutation,
scheduler, replacement-selection or V1 code changes. The shared protection-rule
change does affect existing V2 inventory/preparation consumers and optional shadow
protection decisions: lava is now NOT_PROTECTED there. Shadow mismatch diagnostics
can consequently differ; shadow cannot change V1 output. Existing geometric shadow
results are not an adjacency comparison and have not been rewired to this policy.

V1 section-output/decode characterization preserves air/water/glass behavior and
confirms the intentional new exclusions of lava, representative non-approved
non-occluding blocks and waterlogged non-approved blocks. V1 itself retains its
legacy predicate and broader targets. This is not full gameplay equivalence or a
characterization of the 729-position reveal scan.

## Implementation record

## Overview

This document describes the current v1 implementation.

The purpose is to preserve knowledge before the v2 migration.

---

# Current Flow

## Chunk Transmission

Flow:

Player joins chunk
        |
PlayerChunkSender
        |
AntiXrayContext
        |
ClientboundLevelChunkPacketData
        |
AntiXrayObfuscator
        |
Modified chunk data sent to client

---

# Current Responsibilities

## AntiXrayBlocks

Responsible for:

- protected block detection;
- hidden resource classification;
- replacement validation.

---

## AntiXrayObfuscator

Responsible for:

- reading chunk sections;
- creating temporary copies;
- replacing hidden blocks;
- serializing modified sections.

---

## AntiXrayRevealer

Responsible for:

- detecting newly exposed resources;
- sending block updates.

---

## Current Limitations

Known limitations:

- structure-like blocks previously caused visual issues;
- logic is coupled with Minecraft classes;
- difficult to test without a running server;
- Minecraft version updates require manual validation.

---

# Known Production Behavior

The current implementation provides:

- xray protection;
- no world modification.

Historical production use suggested smoother rapid terrain loading with V1,
but reduced client chunk processing has not been demonstrated. The established
representation findings and suspended real-client investigation are recorded
in `ANTI_XRAY_REAL_CLIENT_PERFORMANCE_EXPERIMENT.md`.

---

# V2 Infrastructure Without Output Authority

`MinecraftAuthoritativeOccurrenceTracker` models lazy, reference-counted
authoritative occurrence continuity at absolute Minecraft positions. It is
externally owned and retains only mapped identity, an opaque tracker-local
token, watch validity, and interest count. A valid watch without a current
protected occurrence is distinct from invalid continuity knowledge.

The production mutation source is live authoritative FULL
`LevelChunk.setBlockState`. Observation must occur immediately after its
internal `LevelChunkSection.setBlockState` invocation returns and before
removal, placement, or neighbor callbacks. A method-return hook is unsafe
because those callbacks can perform nested mutations before the outer method
returns.

`MinecraftServerLevelAuthoritativeMutationObserver` is the service behind
`LevelChunkMutationMixin` and its mutation coordinator. One externally owned
instance binds one `ServerLevel` to one occurrence tracker, filters canonical same-state writes by reference,
avoids mapping unwatched positions, and maps proven concrete transitions into
tracker facts. Failure at a watched position invalidates chunk continuity and
never rolls back the already-completed Minecraft mutation. The service has a
server-thread precondition and no authority over representation output.

`MinecraftRepresentationMutationCoordinator` coordinates
the observer with exact attachment/root/level ownership. Unchanged, unwatched,
and successful transitions preserve ownership. Continuity loss poisons all
continuing residencies in the exact chunk; trustworthy local containment does
not fail the root. Failed containment or unusable ownership revokes broader
ownership through the existing failure policy. Fatal Errors propagate.

Player/chunk membership and authoritative FULL availability are independent.
`MinecraftRepresentationAvailabilityCoordinator.onFullStatusTransition`
classifies loss with Minecraft's mapped `FullChunkStatus.isOrAfter(FULL)`
predicate. A crossing from at least FULL to below FULL invalidates the exact
level/chunk and permanently makes continuing protected residencies VISIBLE_ONLY.
Ticking-only changes do nothing. Reclaim/promotion never restores protection;
only genuine membership exit and entry may establish a fresh residency/baseline.
No numeric or object-identity chunk epoch is required.

`ChunkMapAvailabilityMixin` is now its sole production caller. It uses existing
ownership, acquires no interests, and performs no world lookup or output.
Empty healthy ownership is harmless. Failed containment uses existing
attachment-first broader revocation; FAILED/STOPPING ownership never reopens.
The Mixin wraps both exact `ChunkHolder.setTicketLevel` invocations inside
`ChunkMap.updateChunkScheduling`, requiring and allowing exactly two matches.
It captures effective FULL status before vanilla, invokes the setter once,
captures the completed status, and synchronously delegates before subsequent
holder lifecycle work. Setter exceptions propagate without reporting completion.
This active integration only revokes capability; it changes neither membership
nor client output. Authoritative block-mutation wiring is described below.

`LevelChunkMutationMixin` wraps the one exact four-argument section setter
inside the three-argument `LevelChunk.setBlockState`, with `require = 1, allow = 1`.
The coordinator snapshots the absolute position and exact candidate level before
the original operation, invokes it once, and coordinates its exact returned old
state before outer callbacks can cause nested mutations. One non-loading
admission rule protects both completed transitions and mutation uncertainty:
exact ServerLevel, server thread, containing chunk coordinates,
`getChunkNow(...) == candidate`, and current mapped FULL accessibility.
Detached/generation/ineligible candidates never enter live occurrence history or
poison another current chunk. FULL loss independently protects retained continuity.

A section RuntimeException can follow physical storage mutation. Only eligible
uncertain writes use existing chunk-local continuity containment and broader
failure policy; the original exception remains primary. Fatal Errors escape.
No write is retried or rolled back. The Mixin has no policy or output authority.
Direct `LevelChunkSection` mutation by third-party code remains outside this
initial hook guarantee. See `ANTI_XRAY_RUNTIME_INTEGRATION_READINESS.md` for the
installed transformation audit and exact exception/admission contract.

`MinecraftResidencySubjectBinder` provides the adjacent inactive
residency-local binding state. It translates complete section-local candidate
inventories to absolute positions, owns one tracker interest per encountered
position, and binds each current occurrence token to an opaque residency-local
subject. Batch failures expose no partial association and roll back new
interests. Candidate disappearance retains ownership until idempotent residency
cleanup. The binder has no disclosure or output authority. Production residency
ownership constructs and closes it; the pre-send baseline coordinator now binds
complete authoritative inventories for existing residencies.

`isCurrentBinding(BoundCandidate)` validates a snapshot against the current
occurrence token and this binder's residency-local subject. Immutable stale
snapshots and historical disclosures may remain, but cannot authorize present
output. Future output must check healthy ownership and freshness immediately
before approval/use. A changed occurrence needs a fresh subject without a
residency restart; unchanged mapped identity retains its token and disclosure.
Unwatched mutations intentionally retain no occurrence history or player state;
later interest establishes its baseline from then-current authoritative state.

`MinecraftServerRepresentationRuntime` and its per-level runtime now provide
ownership for those pieces without any V2 output caller. Ownership is scoped
by exact `MinecraftServer`, `ServerLevel`, and `ServerPlayer` object identity, then by
`ChunkPos`. Each tracking residency starts `OPEN_PROTECTED` with one binder and
one separate disclosure lifecycle. Invalidation permanently changes a
continuing residency to `VISIBLE_ONLY`, releasing its binder interests and
discarding protected disclosure state without claiming that output occurred.
A binder cleanup failure instead produces explicit `CLEANUP_FAILED` residency
state, permanently fails the level, and retains non-usable diagnostics without
retrying uncertain releases or presenting the residency as successfully cleaned.

`ChunkMapTrackingMixin` now calls the tracking adapter at the exact
`ChunkTrackingView.difference` invocation in `ChunkMap.applyChunkTrackingView`.
Entry creates residency before the original added consumer; exit ends residency
before the original removed consumer. The exact `ChunkMap.level`, enclosing
player argument, and callback chunk position are passed unchanged. Readiness,
requeue, and full resend within continuing membership do not create residency.
Cleanup is child-first and server-thread-owned. A storage-only
`MinecraftServer` accessor Mixin now gives every exact server
instance one attachment holder. The holder begins `INACTIVE` with no root and
permits operational root lookup only in `ACTIVE`; retained roots in `STARTING`,
`STOPPING`, or `FAILED` are diagnostic only, and `STOPPED` removes the live
reference. A Fabric lifecycle coordinator now constructs this root at
`SERVER_STARTING`, registers exact levels on LOAD, validates ownership before
marking the attachment `ACTIVE`, and performs child-first cleanup from
`SERVER_STOPPING` through terminal `SERVER_STOPPED` detachment. Attachment
`ACTIVE` means only that ownership infrastructure is structurally available.
Under V2 authority, production tracking membership creates and ends V2 representation
residencies. Mutation observation and pre-send baseline acquisition are authority-gated;
the tracker stays lazy without a global ledger. These
residencies still have no active V2 section serialization or block-update output. The ordinary-update hook described below is dormant under V1.
V1 remains the sole client-visible authority. `ServerLevelPlayerRemovalMixin`
now wraps the exact `ServerPlayer.remove(RemovalReason)` operation inside
`ServerLevel.removePlayerImmediately(ServerPlayer, RemovalReason)`. Vanilla
removal and its normal tracking teardown run first; infrastructure then closes
remaining residencies for that exact old level/player pair. Empty ownership is
harmless, including after server-wide STOPPING cleanup. Failed cleanup retains
non-operational diagnostics without retrying binder release. No UUID or current
player-level lookup participates, so respawn replacements and destination-level
residencies remain distinct. Disconnect, respawn, and dimension-exit leftovers
cannot remain operational merely because normal chunk teardown was incomplete.

If an original Minecraft tracking consumer throws `RuntimeException` after the
adapter returned normally, the adapter revokes the entire trustworthy server
representation ownership scope. Attachment operational access is revoked before
root failure. Earlier callbacks may already have completed while vanilla's
tracking-view assignment has not, so residency transitions are never rolled
back. The original Minecraft exception is rethrown unchanged; a reporting or
cleanup exception is suppressed beneath it when safe. Adapter contract failures
remain outside the consumer catch, and fatal errors are not contained.


## Production Pre-Send Baselines

`PlayerChunkSenderBaselineMixin` wraps the single `sendChunk` invocation in
`PlayerChunkSender.sendNextChunks(ServerPlayer)` with `require = 1`, `allow = 1`.
It forwards the enclosing player and exact invocation level/chunk to
`MinecraftResidencyBaselineCoordinator.ensureBaseline(ServerLevel, ServerPlayer,
LevelChunk)`, then invokes vanilla once with its original connection/level/chunk.
The coordinator resolves only the existing exact residency through its shared
admission path. Missing ownership is an ownership failure, never new membership.

Baseline completion remains client-invisible historical coverage. It grants no
output or disclosure authority, and later consumers must still validate current
bindings. Normal results, including NOT_READY and terminal containment, continue
vanilla delivery; escaping contract failures and fatal Errors remain unchanged.
Delayed readiness and resends retain the same residency. Successful repeated
baseline calls do not reacquire interests or reset subjects/disclosure; FULL
restoration never reopens a continuing VISIBLE_ONLY residency.

V1's existing context begins inside `sendChunk`, after the baseline opportunity,
and clears at its existing normal return. V1 obfuscation and reveal remain the
sole client-visible representation path. No packet rewriting, disclosure commit,
observation, replacement selection, or authority switch is added. Inactive
current-binding representation preparation now exists as a disconnected component
described below; baseline completion alone does not authorize V2 hiding.


## Inactive Current-Binding Preparation

`MinecraftCurrentBindingRepresentationPreparer.prepare(ServerLevel, ServerPlayer,
MinecraftRepresentationResidency, LevelChunk, BoundCandidate)` accepts an already-
established residency binding and returns an ephemeral `Optional<PreparedRepresentation>`.
The nested, privately constructed result exposes only `representationState`, the
exact concrete state resolved from the lifecycle-approved representation, and
`exposesAuthoritativeState`, whether that state is reference-identical to the exact
authoritative state covered by this invocation's final freshness proof. Minecraft's
canonical state identity includes all block properties, not only protected identity.
Classification and result construction occur only after all final revalidation;
even empty concrete resolution still passes through those checks. No extra world
read is made for classification. An already committed subject's authoritative
representation and a replacement resolving to that exact state both report exposure.
The result is operation-local evidence, not output authorization, durable freshness,
delivery evidence, or disclosure commitment. A synchronous delivery consumer must
recompute preparation for each attempt; queued/asynchronous reuse is forbidden.
The result does not replace BoundCandidate or delivery-time ownership, listener,
and connection-admission checks.
Empty means ordinary stale/unavailable work; structural failures are not hidden.

The preparer checks exact ownership, complete baseline, live non-loading FULL
eligibility, section/position association, authoritative state, and binding
continuity. It composes the existing ADR 0008/0009 observation collector/evaluation,
section terrain candidates, reveal/replacement coordination, disclosure approval,
and concrete resolver, then revalidates before returning. Same-identity property
changes preserve occurrence continuity but visible preparation uses current state.
A legitimate observed identity transition rejects old work without poisoning
healthy continuity. An authoritative identity mismatch becomes a continuity failure
only after the binder still claims the supplied occurrence is current.

Approval respects existing monotonic visibility but never calls `commitVisibility`.
No binding lookup, rebinding, baseline acquisition, interests, writer invocation,
section copy/mutation, serialization, packets, or correction obligations are added.
Its public position API is consumed by disconnected position delivery. A package-private
`prepareSectionRepresentation` seam preserves the same approved replacement decision
for the disconnected section composer below. Both APIs share preparation and perform
no commitment or output; there is no production entry-point or Mixin connection.
V1 remains sole client-visible authority. See the readiness document for failure
scopes and the synchronous, non-reentrant contract.

## Inactive Current-Binding Position Delivery

`MinecraftCurrentBindingRepresentationDelivery.deliver(ServerLevel, ServerPlayer,
MinecraftRepresentationResidency, LevelChunk, BoundCandidate)` recomputes preparation
synchronously on every attempt and consumes its ephemeral evidence immediately.
After server-thread and exact player/listener admission, it prepares the supplied
binding, retains the exact residency disclosure lifecycle, and rechecks admission.
It privately constructs the inert single-block packet from the binding's immutable
position and `representationState`. Only `exposesAuthoritativeState` controls
`commitVisibility(subject)`, before the captured exact recipient listener's `send`.
Delivery neither compares states nor rereads the world after preparation.

Hidden replacements receive no new commitment. Authoritative exposure is committed
before send entry; commitment survives transport uncertainty, enqueue-then-throw,
and subsequent failure without rollback. `true` means only that the synchronous
handoff call returned normally, not transmission, receipt, application, rendering,
or acknowledgment. Ordinary disconnected/not-accepting admission and empty preparation
return `false`; structural failures and handoff exceptions propagate unchanged.
No prepared result is retained or reused asynchronously.

The component has zero production callers. V1 remains sole production representation
authority. Ordinary-update activation, correction servicing, terminal correction,
binding work discovery, production chunk-output integration, exclusive authority, and
activation remain deferred. Disconnected section-wide accounting is implemented below.
Position delivery itself does not invoke the section writer or serialize sections.


## Dormant Disclosure-Safe Section Composition

`MinecraftSectionRepresentationComposer.composeAndAppend(level, player, residency,
chunk, sectionIndex, mode, destination)` composes a complete section in one uninterrupted
server-thread operation. Its production caller is the dormant chunk-output coordinator
described below. V1 remains the sole client-visible authority; the section writer
contract is unchanged.

The composer captures a private section copy and uses
`MinecraftProtectedSectionCandidateInventory` to inventory every protected position.
For OPEN_PROTECTED, each position must map to an existing exact current binding,
occurrence and recipient-local subject. Missing/stale coverage rejects output; the
composer never acquires or repairs bindings. EVALUATED requires a completed baseline
and uses the preparer's shared package-private section-decision seam. AUTHORITATIVE
skips observation/replacement and intentionally asks the writer for authoritative bytes.
Authoritative accounting of existing bindings does not require a hiding baseline.

The existing writer prepares complete bytes before the destination is touched.
Its actual outcome and actual replaced positions determine exposure: transformed
output exposes protected candidates outside that set; authoritative output, including
rejected-transform fallback, exposes the complete protected inventory. Individual
position exposure flags are not used for whole-section accounting.

Before commitment the composer revalidates exact ownership, protected components,
bindings/occurrences, live non-loading FULL chunk, section association, serialized-size
contract and all captured concrete block states. Later reads validate captured evidence;
they never replace it with a different policy decision or a new subject. All exposed
subjects are committed before the single append. Earlier commitments survive a later
commitment failure; the destination is still untouched. Append failure retains all
commitments and is never retried with fallback bytes.

An already terminal VISIBLE_ONLY residency may use explicit AUTHORITATIVE mode with
healthy ownership and current FULL availability. ADR 0011 permits this without
reconstructing discarded subjects because the residency cannot hide again. A transition
to terminal during an open-residency attempt rejects that attempt. The composer neither
causes terminal transition as fallback nor clears/claims/completes correction debt.

All collaborators must remain synchronous, read-only and non-reentrant. No staged
output permission escapes the call. A present outcome means only append returned,
not packet delivery, client receipt or correction completion. Section serialization
retains Minecraft 26.2's two counts and state/biome palettes; transformed acceptance
retains the existing exact authoritative-size requirement for fixed chunk buffers.
Separate block-entity data, ordinary updates, correction scheduling, whole-chunk
recovery and production activation are outside this component.

## Inactive Authoritative Single-Position Update Capture

`MinecraftAuthoritativeBlockUpdateCaptureCoordinator.capture(ServerLevel, LevelChunk,
BlockPos)` is recipient-independent. Its consumers are the disconnected positional
correction adapter and the dormant ordinary-update coordinator described below.
Its privately constructed `AuthoritativeBlockUpdateCapture` exposes only an immutable
absolute position, the exact canonical concrete BlockState (including properties),
and an optional authoritative occurrence token. Exact originating level-runtime and
candidate identities remain private. Concrete state plus the stable existing token
establish capture-time provenance for protected information.

Protected capture requires an already-existing trustworthy CURRENT occurrence watch.
`MinecraftServerLevelRepresentationRuntime.queryExistingOccurrence(BlockPos)` exposes
only existing snapshot evidence, never tracker mutation APIs. Empty means no watch;
protected information then returns explicit UNWATCHED_PROTECTED without acquisition.
Only unprotected/air captures are tokenless; an existing watch must agree with that
absence of protected occurrence. Invalidated continuity and stable tracker/world
disagreement remain structural failures using existing containment and escalation.

Capture is operation-local evidence, not durable freshness or authorization. Future
packet construction must consume the captured position/state directly within an
audited uninterrupted synchronous capture -> packet construction -> recipient
accounting -> handoff operation. Capture constructs no packet and retains no result.
The disconnected recipient accountant below consumes capture evidence. Capture itself
performs no binding, baseline or interest acquisition, disclosure commitment, policy
evaluation, world mutation/loading, or output. V1 remains the sole production
representation authority.


## Inactive Recipient-Local Authoritative Exposure Accounting

`MinecraftAuthoritativeExposureAccountant.accountAuthoritativeExposure(capture,
player, expectedResidency, Optional<BoundCandidate>)` accounts an already-selected
authoritative exposure for one exact existing recipient residency. Its consumers are
the disconnected positional correction adapter and dormant ordinary-update coordinator; accounting itself performs no output. Capture exposes only package-scoped
origin access and a non-loading candidate-association check to this adjacent consumer;
its public position/state/token payload is unchanged.

Healthy exact origin/attachment/root/level/observer ownership and exact player/residency
membership are required. For protected capture in OPEN_PROTECTED, existing binder
continuity, exact local subject ownership, current binding, captured position,
protected identity, and token identity must agree. Ownership/components/currentness
are checked again before `commitVisibility(subject)`, the sole normal irreversible
accounting effect. Already-visible commitment is idempotent and never rolled back
because later output fails. Baseline completeness, observation, replacement selection,
preparation, and `approve` are unnecessary for conservative authoritative commitment.

Tokenless unprotected/air capture returns UNPROTECTED_NO_COMMITMENT without touching
an old subject or acquiring one. Exact continuing VISIBLE_ONLY returns TERMINAL_VISIBLE_ONLY
without accessing disposed protected components. That result only classifies terminal
capability; it does not authorize a correction, report delivery, or satisfy an obligation.
Independent correction scope and a manual fake service are implemented below; real
whole-chunk recovery remains unimplemented. Protected capture can be unavailable after
terminal watch disposal; positional terminal reads use the separate path below.

CLOSED/ended residency and stale/missing binding reject ordinarily. Current-binding
contradiction with trustworthy same-operation capture or invalidated continuity uses
existing chunk containment. Missing owned watches and unusable/replaced ownership
use existing broader failure. Structural failures throw; unexpected exceptions and
fatal Errors propagate. No baseline-specific containment is reused.

Capture and accounting must remain one uninterrupted synchronous server-thread operation.
No capture-state reconstruction or world block reread occurs. Results are operation-local
accounting facts, never retained output authority or evidence of receipt. A delayed
capture, including across a same-identity property change, remains unsupported.
Prepared-position delivery retains its separate exposure-classification contract.
V1 remains the sole client-visible authority; packets, writers, Mixins, preparation,
legacy behavior, and production output paths are unchanged.


## Disconnected Residency-Owned Correction Obligations

`MinecraftRepresentationResidency` exposes immutable correction-scope snapshots separately from
protected components: `NONE`, `POSITIONS`, `WHOLE_CHUNK`, or `ENDED`. Positions are
copied absolute coordinates; no world state, capture, binding, subject or output
permission is retained. Exact-owner, server-thread level-runtime operations latch
positions or promote to whole-chunk refresh. The dormant ordinary-update coordinator
uses positional latching on failure; the dormant chunk-output coordinator uses
whole-chunk latching on construction/handoff failure.

Pending positional latching is an idempotent union. Whole-chunk scope dominates positions
and never demotes to positional work. Existing terminal containment promotes scope before discarding
protected components, including when binder cleanup fails. This records outstanding
work; it does not claim correction delivery or authorize failed-owner recovery.

Genuine exit/shutdown ends correction ownership even when `CLEANUP_FAILED`
diagnostics survive. Reentry starts independently at `NONE`. Existing failed-binder
diagnostics and cleanup failure escalation remain unchanged.

## Disconnected Correction Attempt and Service Core

Correction state now separates pending scope from one immutable claimed scope and
an opaque active attempt. Outstanding work is their union. Exact-owner operations
on the level runtime claim bounded positional subsets or one whole-chunk scope;
only the exact active attempt can report success or failure. Re-latching a claimed
position adds new pending work, so old success cannot erase it. Failure restores the
claim; duplicate/stale completion changes nothing. A whole-chunk attempt is all-or-nothing:
any subsequent requirement during it preserves pending whole-chunk work. Success
never restores protected capability. Exit ends both pending and claimed ownership.
No numeric epoch or retained protected/world evidence is introduced.

`MinecraftCorrectionService.step(now, budget)` is manually invoked and has no
production caller. Ordered membership traversal stays inside the existing per-level
owner. Bounded deadline preference alternates with mandatory fair turns; player and
residency rotation keep unavailable work from blocking all ready work. Independent
whole-chunk allowance avoids requiring a whole chunk to fit a positional batch.
Readiness uses exact ownership/recipient association and non-loading `getChunkNow`
live-FULL checks; it creates no membership, binding, baseline or occurrence state.

Timing, urgency, lookahead, fairness and count budgets are explicitly supplied
experimental policy inputs, not public AntiXray configuration or validated production
values. Earliest timing survives deduplication and retry. Untimed existing debt has
unknown original age and becomes due when first examined. Reports cover examined
work and capacity limits, not a proof that all level debt met its deadlines; reporting
never triggers containment or changes hiding gates.

The service retains its injected semantic handoff and fake test implementation. Immediate completion is staged
until handoff invocation returns normally; delayed completion must return to the server
thread. Neither fake success nor disclosure commitment establishes actual delivery.
The service itself contains no packet, writer or send operation and has no tick/event
hook, Mixin or activation. The optional disconnected positional adapter below supplies
local-write correlation. V1 remains the sole client-visible authority. Whole-chunk
output, event coverage, production scheduling, measured latency/capacity and pending-work
hiding restrictions remain future work. See [runtime readiness](ANTI_XRAY_RUNTIME_INTEGRATION_READINESS.md#disconnected-correction-attempt-and-service-core)
for progress, fairness and failure details.


## Disconnected Authoritative Positional Correction

`MinecraftAuthoritativePositionCorrectionDelivery` implements the existing handoff
contract, but has no production caller or registration. It accepts only claimed
`POSITIONS`. Before each output it validates the exact current residency and opaque
attempt, operational ownership, listener association and a non-loading live FULL chunk.
The binding lookup returns only an existing owned snapshot; it does not acquire or repair.

For `OPEN_PROTECTED`, fresh update capture and recipient exposure accounting compose
within one uninterrupted server-thread operation. Current protected bindings commit
visibility before output; tokenless air/unprotected state needs no subject. No baseline,
observation, replacement or preparation policy is evaluated. Missing/stale bindings and
unwatched protected positions defer, retaining debt. The existing preparer/delivery is unchanged.

For continuing `VISIBLE_ONLY`, a separate fresh authoritative read validates chunk,
height, section and concrete state without consulting disposed protected components or
occurrence watches. Capability remains terminal. An old positional claim can complete
while the terminal whole-chunk requirement stays pending.

Explicit position/state block-update packets use listener `send(packet, ChannelFutureListener)`.
A package-scoped receipt aggregates all required local write outcomes. Networking callbacks
only record outcomes and dispatch completion to the server; no captured state, binding,
subject, occurrence token or chunk is retained by the receipt. Immediate success cannot
apply before the handoff returns normally. Partial failure restores the complete claim;
new pending work and urgency survive. Disclosure commitment is never rolled back.

Success means local write completion, not client receipt/application. A missing callback
or rejected server dispatch cannot fabricate success; unresolved debt remains owned.
WHOLE_CHUNK output, block-entity synchronization, new binding acquisition and transport
stall policy are explicitly unsupported. A normal chunk resend is not an authoritative
fallback because current chunk serialization traverses the V1 representation hook.
No production scheduling, hiding-gate change, activation or latency constant is introduced.
V1 remains the sole client-visible authority.


## Dormant V2 Authoritative Ordinary-Update Accounting (V2.0 Blocker 2)

`ServerCommonPacketListenerMixin` wraps the `Connection.send(Packet,
ChannelFutureListener, boolean)` invocation inside Minecraft 26.2
`ServerCommonPacketListenerImpl.send(Packet, ChannelFutureListener)`.
`MinecraftRepresentationRuntimeAccess.mundozAntiXray$isV2RepresentationAuthority()` defaults to false, with no production override or activation
configuration. ACTIVE foundation ownership is not representation authority. Under
V1 the wrapper forwards the identical packet, completion listener and flush argument
exactly once, without packet inspection, attachment lookup, accounting or world reads.
V1 remains the sole client-visible authority; existing production Mixins are unchanged.

When explicitly exercised with V2 authority in tests,
`MinecraftOrdinaryBlockUpdateCoordinator` and `MinecraftBlockUpdatePacketAdapter`
handle single-block and section-block packets at this one recipient boundary.
Incoming packets provide coordinates only. The coordinator requires the server
thread, exact existing recipient/residency ownership, FULL availability and current
section association. It captures fresh authoritative states and occurrence tokens,
reuses current bindings, and acquires a complete protected-section inventory only on
a genuine binding miss. It neither creates residencies nor treats a partial position
list as complete inventory. A-air-A produces a new occurrence and subject.

The adapter privately constructs fresh vanilla packets. Section construction copies
only listed states and checks them against capture evidence. The coordinator validates
the complete batch before committing each exposed protected subject through the
existing exposure accountant, then hands off once. No observation or replacement
policy runs: V2.0 ordinary updates intentionally disclose authoritative states,
including previously hidden protected positions. Disclosure is recipient-local,
monotonic and never rolled back after write failure. Existing VISIBLE_ONLY residencies
use fresh authoritative output without recreating disposed subjects; unavailable FULL
or ended residency never permits stale packet fallback.

Flat block-only clientbound bundles are rebuilt and accounted as one batch. Flat
non-block bundles pass unchanged. Mixed block/non-block, nested, unknown or oversized
bundles are rejected before handoff. This is deliberate failure containment, not a
general packet framework; future activation must respect this supported coverage.

Under V2, a completion wrapper forwards the original completion exactly once with the
same future (including when failure accounting throws), preserving the supplied flush
argument. Failed preparation/handoff or reported failed writes retain positional
correction obligations for still-current original residencies. Off-thread failure
callbacks dispatch only recipient/residency/position metadata to the server thread;
no state, capture, subject or binding evidence survives into that callback. Shutdown
queue rejection propagates while still forwarding the original completion; stopped-server
lifecycle owns cleanup. Until dispatch runs, the failure task retains the obligation
intent even if another correction completes in the meantime. Transport stalls without
a completion callback remain a deferred timeout concern. Late
failure after exit/reentry cannot charge a replacement residency. Successful writes
neither clear nor relatch correction work, including an in-flight correction attempt.
There is no recursive send, correction-service scheduling, timeout or success report
for rejected output. Missing ownership is never repaired on this path.

Normal bound updates perform no complete-section scan or acquisition. Existing
continuity validation depends on watched-position count: K updated positions can cost
O(K * W), not O(K). Genuine acquisition misses may scan 4096 positions and copy binder
state. Focused tests assert normal-path acquisition/capture counts and one acquisition
for multiple misses in one section. This hot-path cost needs real-server measurement
before broad rollout; no optimized index is introduced here.

Focused tests cover packet codec round trips, recipient isolation, freshness and
A-air-A, binding acquisition, terminal/FULL/exit cases, full-batch rejection,
commit-before-handoff, synchronous/asynchronous failures, callback/flush behavior,
world immutability and V1 inactivity. `ordinaryUpdateMixinAudit` verifies the installed
transformation, executes the transformed wrapper, and rejects missing/duplicate target
invocations. Compiled-reference audits enforce the dormant authority default and the
single production wrapper caller, while prohibiting scheduler and policy integration.

This completes the minimum authoritative ordinary-update accounting slice, not V2
activation. Gameplay observation/neighbor exposure, active section output, exclusive
startup authority selection and real-server validation remain separate V2.0 work.
The section composer now has the dormant chunk-output coordinator as its production consumer. Hidden-preserving recipient
ordinary deltas are explicitly deferred to V2.01, as are targeted binding acquisition,
continuity indexes and precise correction-coverage optimization unless later evidence
establishes a correctness need. Whole-chunk recovery and general correction scheduling
are not added by this mission.


## Connected but Dormant Production Chunk Output

`MinecraftChunkOutputCoordinator` connects the existing section composer to the real
Minecraft 26.2 construction path. This is not activation: the existing
`mundozAntiXray$isV2RepresentationAuthority()` query still defaults to false, has no
production override/setter/configuration, and is shared with ordinary-update accounting.
V1 remains the sole active client-visible authority.

`PlayerChunkSenderMixin` wraps the exact static `sendChunk(connection, level, chunk)`
method. Under V1 it invokes the original operation, including the existing legacy
HEAD/RETURN context hooks, unchanged. Under V2 it establishes an exception-safe,
non-reentrant server-thread scope containing exact connection/player, level, candidate,
existing residency and expected section layout. The legacy context hooks are suppressed
only for V2. No residency or baseline is acquired by the new coordinator. Existing
pre-send baseline acquisition and Fabric attachment wrapper ordering remain intact.

The existing redirect in `ClientboundLevelChunkPacketDataMixin.extractChunkData`
selects exactly one path: V1's obfuscator, or V2's composer. V2 requires its active
scope, matching enclosing chunk and destination, exact next section, healthy ownership
and FULL availability. The composer retains its current evidence, complete private
preparation, actual-output exposure accounting and commit-before-append contracts.
Terminal VISIBLE_ONLY or existing correction work selects AUTHORITATIVE mode;
otherwise the dormant path selects EVALUATED mode. The initial capability and mode
are pinned for the complete packet. Terminal transition or newly pending correction
invalidates an evaluated attempt; it cannot switch later sections to another mode.
Before construction, the scope copies section state and retains existing current binding
identities. It checks section evidence before composition and checks all section states,
biomes and binding/occurrence identities again immediately before handoff. Post-append
lifecycle approvals are compared at handoff to detect intervening disclosure; the
replacement value used by that probe is never an output decision. This catches A-air-A
and earlier-section drift even when layout/capability remains unchanged. No policy is
recomputed and no evidence enters a network callback. This selection is not the future
system-wide hiding-admission guarantee: sampled observation coverage, service bounds
and all other ADR 0011 activation gates still need operational implementation and validation.

Vanilla allocates the same authoritative-size array and runs the same complete section
loop and final buffer-fill check. The original chunk/light packet constructor builds
heightmaps, block-entity data and light data. There is no second constructor, new
serializer, palette mutation on the real world, or extra vanilla write after V2 append.
The sender's existing packet-send invocation is wrapped to require every section and
the exact composed backing array before one handoff. V2 uses the same listener's
callback overload with failure-only notification; the common send path still owns
flush computation and exception wrapping. The ordinary-update hook passes this chunk
packet through unchanged. V1 retains its original single-argument send operation.

Empty composition, missing/stale binding, wrong section/order, loss of ownership/FULL,
and incomplete/foreign packet handoff reject output. No unaccounted raw authoritative
fallback is appended. Construction/handoff failure preserves all prior disclosure
commitments and retains whole-chunk correction for the exact still-current residency.
Exceptions propagate: vanilla removed selected chunks from pendingChunks before
construction, so swallowing an error would incorrectly lose delivery work. Failed
asynchronous writes dispatch only server/runtime/player/residency metadata to the
server thread. Exit/reentry cannot transfer an old failure to a new residency; stopped
server dispatch rejection propagates without off-thread ownership mutation.
Successful output neither clears nor relatches existing correction work. This mission
adds no correction claim/completion, scheduler, recovery delivery or transport timeout.

The scope is removed in finally. Nested/reentrant V2 sends are rejected. Like the
composer, the entire construction operation must remain synchronous and non-reentrant:
collaborators may not mutate the world, pump tasks, yield or invoke arbitrary callbacks
between capture and consumption. No prepared authorization survives the operation.

Focused tests and the installed `chunkOutputMixinAudit` cover the constructor/section
loop, Fabric wrapper chain, V1 path, complete buffer/packet decode, metadata and world
preservation, disclosure/resends, failure obligations and scope cleanup. The audit
rejects missing/duplicate section-write and handoff sites. Compiled-reference checks
allow only the two approved Mixins to call the bridge and prohibit packet construction,
policy duplication, ownership acquisition, direct Connection sends and service scheduling.

The integration retains existing composer cost: private copies, section-wide scans,
per-candidate observations and watched-position continuity checks. Layout/size checks
also run at section boundaries. Operation-wide freshness adds one retained section copy
per section, complete binding lookups and pre-composition/final state comparison passes;
this does not remove the preparer's watched-position-dependent continuity cost. These allocations
and reads require measurement before activation. No O(K) claim or measured production
budget is made.

Remaining activation blockers include exclusive startup authority (including legacy
reveal participation), operational dynamic correction/visible-only recovery, a validated
bounded service and admission contract, and controlled real-server validation. Historical
baseline completion does not refresh later missing/stale bindings. Resends with such
bindings currently reject and retain work; AUTHORITATIVE mode on OPEN_PROTECTED still
requires current bindings. A later activation prerequisite must establish supported
fresh-inventory/terminal-output handling or explicit output termination. This bridge
never fabricates continuity or reopens terminal ownership to resolve that limitation.
V2 is not ready for production activation. Hidden-preserving ordinary updates and
optimized indexes remain deferred to V2.01; this mission adds neither.


## Dormant operational authoritative correction delivery

`MinecraftAuthoritativeCorrectionDelivery` now composes the existing correction
service handoff with positional delivery and complete authoritative chunk recovery.
It is now owned by the dormant server-tick correction driver described below.
The production V2 authority query still returns false;
V1 remains the sole active representation authority.

Supported positional claims reuse fresh authoritative capture, exact recipient-local
accounting and commitment before send. Unsupported positional preparation retains
its claim and promotes recovery to WHOLE_CHUNK. No partial inventory or new binding
is invented. Preparation rejection may follow partial positional output; those
commitments remain irreversible and the cancelled receipt cannot clear the claim.

Whole-chunk recovery deliberately uses terminal VISIBLE_ONLY containment. An OPEN
residency first publishes terminal whole-chunk debt and returns without output; a
later service turn claims that scope. This conservative path sacrifices further
hiding for the residency instead of reconstructing protected evidence. It does not
invalidate other recipients' valid occurrence knowledge. FULL-loss terminal state
is never reopened, and unavailable data is checked without loading chunks.

The chunk coordinator uses the existing vanilla `ClientboundLevelChunkWithLightPacket`
constructor and intercepted section loop inside its existing recipient scope. It
adds no serializer. Complete section bytes, supported block-entity data, heightmaps
and lighting use the vanilla packet structure. The scope validates the exact active
correction attempt as well as existing cross-section freshness before handoff.
There is no V1 or raw-byte fallback after failed V2 composition.

A one-write receipt seals only after construction and handoff return normally.
Write callbacks return exact-attempt completion to the server thread. Failure retains
work; success clears only the claimed attempt. New obligations remain pending.
Callbacks after exit cannot affect a later residency. Normal chunk sends continue
using failure-only accounting and do not clear correction obligations.

Remaining activation work: dynamic observation/event coverage, validated admission/capacity
and finite service/recovery bounds, transport
stall/nonprogress containment, exclusive startup authority including legacy reveal
participation, and real-server validation. No timeout, tick registration, observation
scheduler or activation mechanism is introduced here. A transport callback that never
arrives still leaves its claim outstanding. Normal OPEN chunk resends with changed
bindings still reject; their retained recovery debt can now be serviced manually
through terminal recovery. Correction servicing is now wired to the dormant tick driver;
dynamic observation producers remain absent.

Hidden-preserving ordinary updates, optimized correction-time binding acquisition,
precise indexes, specialized block-entity deltas and advanced retry/backoff remain
deferred. This implementation is not activation readiness.


## Dormant server-tick correction driver (Checkpoint 2A)

`MinecraftServerRepresentationLifecycleCoordinator.register()` registers exactly one
`ServerTickEvents.END_SERVER_TICK` callback; repeated registration is idempotent.
The callback checks the existing representation-authority query before reading the
runtime attachment or creating any driver. The production query remains default-false:
V1 is still the sole active authority, with no correction work or new output under V1.

Each exact server has one lifecycle-owned `MinecraftCorrectionTickDriver`. It retains
one correction-service/authoritative-delivery pair per exact active level runtime.
A separate level rotation selects at most two distinct levels per server tick. It
never replaces the service's existing player/residency selection or claim accounting.
The vanilla tick identifier only rejects duplicate callbacks (including integer wrap);
a separate monotonic long counter supplies service time. No world day-time clock is used.
Level unload removes its cached service; stopping/stopped callbacks close and remove
the server driver. Unexpected root replacement rejects rather than transferring state.
Selected runtimes are revalidated immediately before service. Membership references
are snapshotted, and no live collection iterator survives packet handoff.

Experimental limits per selected level turn:

| Limit | Value |
| --- | ---: |
| Player turns | 4 |
| Residencies examined | 16 |
| Readiness checks | 4 |
| Positions claimed | 32 |
| Positions per attempt | 16 |
| Whole-chunk attempts | 1 |
| Attempts started | 2 |
| Maximum in flight per level | 8 |
| Deadline lookahead | 4 |
| Consecutive deadline-preferred selections | 1 |

The urgency proposal is the existing deadline, otherwise current driver time plus
20 ticks. Existing untimed debt remains immediately due under residency semantics;
this proposal cannot invent its age or grant it a new grace period. These numbers
are experimental operation-count limits, not measured performance or latency promises.
Membership reconciliation still visits registered levels, and continuity checks and
whole-chunk preparation have data-dependent costs. There is no global admission bound.

Only exceptions from a handoff with still-healthy exact ownership are classified as
recoverable. The service first restores the failed claim; the driver reports the
failure and continues another level turn. There is no same-tick retry. Structural
ownership/service failures and fatal Errors propagate. Successful and asynchronous
completion remain owned by the existing exact-attempt service receipt and server-thread
write accounting. New debt and stale callbacks retain the previous safety contracts.

No observation traversal, mutation invalidation, movement/camera tracking, new binding
enumeration, visibility policy, packet serializer or authority selector is introduced.
Pre-existing correction work can now progress through controlled V2 tick tests without
another player event. In normal production the callback remains dormant.

Activation still requires dynamic coverage (Checkpoint 2B), validated bounded admission
and recovery capacity, stalled-transport/nonprogress containment, exclusive startup
authority including legacy reveal participation, and real-client/server validation.
An accepted write whose callback never arrives can still occupy an in-flight slot
indefinitely. This checkpoint does not solve that Checkpoint 3 blocker and does not
establish activation readiness.


## Bounded protected-candidate traversal (Checkpoint 2B.1)

Observation traversal is available for explicit internal callers but has no tick,
Mixin or output consumer. V1 remains the sole active authority and the existing
V2 authority definition is unchanged and false. Checkpoint 2A correction servicing
is unchanged; these APIs do not share its player or residency rotation.

`MinecraftResidencySubjectBinder.visitExistingBindings(budget)` rotates existing
binding entries in insertion order using the existing map, now a `LinkedHashMap`.
It examines at most `min(budget, entry count)` entries, including stale entries.
New bindings join the tail; rebinding an existing position preserves its place.
The existing complete-inventory transaction retains its prior copy-and-publish
behavior, preserving traversal order on successful publication and leaving it
unchanged on failure. Traversal itself never inventories a section, acquires an
occurrence, copies the full map, or runs a collection-wide continuity check.
Binder close removes its entries and releases watches through the existing path.

`RepresentationDisclosureLifecycle.isVisibilityCommitted(subject)` reads the
existing identity-based set. It neither commits nor duplicates disclosure state.
Disclosed bindings/watches remain owned for continuity and resend accounting.

`MinecraftServerLevelRepresentationRuntime.visitObservationMemberships(budget)`
uses an independent ordered map of exact residency-to-recipient references.
Each examined membership counts, including missing-baseline, disconnected,
dimension-departed, terminal or correction-pending members. New residencies join
the tail; exact exit, player cleanup and level/server cleanup remove references.
No live iterator survives a call. Continuing members cannot be overtaken by
repeated arrivals, although growing membership increases the rotation period.
There is no workload-independent latency guarantee.

`visitObservationCandidates(member, budget)` filters a bounded binder visit using
exact residency membership, OPEN_PROTECTED capability, baseline, binder health,
absence of correction debt, current occurrence/binding identity and recipient-local
disclosure. Its examined count includes every stale or disclosed entry filtered out.
An ineligible membership examines zero bindings. Zero budgets do not advance;
negative budgets reject. Result lists are immutable bounded copies, not complete
inventories and never authorization snapshots. `isCurrentObservationCandidate`
rechecks the same eligibility and current subject before consumption. Future callers
must still prove attachment ownership and live authoritative FULL/section availability
when evaluating or producing output; traversal reads no world/chunk data and does not
replace those contracts. Existing FULL-loss containment makes traversal ineligible.

Per-turn work is proportional to the supplied visit counts, with expected constant
hash lookups and ordered-map moves per entry. It does not depend on unvisited map
size through scans or copies. Additional retained memory is one membership reference
entry per existing residency and ordered links on existing bindings; no spatial
index or per-ordinary-block state exists. Lifecycle cleanup and complete inventory
acquisition retain their existing collection-sized work outside traversal turns.

This slice performs no rays, distance scheduling, camera/movement tracking, mutation
invalidation, gap policy, correction production, packet send, or production callback
registration. Remaining Checkpoint 2B work includes bounded current-state observation
coverage and dynamic observation-to-correction integration under revised ADR 0011.
Admission/capacity, transport-stall containment, exclusive startup authority and
real-server validation remain activation prerequisites. Traversal is not activation
readiness and does not weaken ADR 0010/0011.

### Checkpoint 2B.2 — bounded observation-path collection

`MinecraftObservationPathCollector.collect(level, player, target, visitBudget)` now
returns either `CompleteCollection` or `IncompleteCollection`. The complete result
alone exposes immutable observation contexts. Incomplete results contain only actual
visits consumed, the next sample's required reservation, and a sufficient budget for
restarting the entire collection with the same origin/target. They contain no partial
facts, world snapshots or continuation. `requireComplete()` throws on incompleteness;
it cannot turn budget exhaustion into world UNKNOWN or NOT_OBSERVED.

Each of the existing at-most-four samples (center, then applicable X/Y/Z face samples)
requires its own conservative constant-time reservation before vanilla traversal.
All samples share one caller budget; unused reservation after an early UNKNOWN exit
is available to later samples. Every voxel callback counts, including target cells
excluded from classification and unreadable terminating cells. Traversal never stops
merely on an occluder: subsequent UNKNOWN still prevents a hidden decision. World
reads remain non-loading. Allocations scale with actual admitted visits, not world
or section size. The numeric reservation and installed-bytecode audit are described
in runtime readiness.

The existing list-returning overload is a narrow compatibility adapter with an
8,192-visit ceiling. Oversized collection throws `IncompleteCollectionException`;
existing preparation failure containment or shadow failure handling applies, not a
synthetic observation. Explicit callers can reserve `restartVisitBudget()` and retry
from fresh world data. That number is sufficient even if earlier UNKNOWN exits no
longer occur; changed observer/target inputs require a new reservation. No automatic
retry or cross-tick snapshot is introduced.

The policy, target sampling, origin inclusion and target exclusion are unchanged.
Open paths at 70 blocks, beyond 80 blocks and behind the observer remain observable;
yaw, pitch, FOV and distance do not decide visibility. The compatibility budget is
not a reveal radius or validated production capacity value. V1 remains the sole
active authority. This adds no scheduling, movement/mutation hooks, correction
production, packet output or activation. Dynamic sampled observation integration
remains absent. Revised ADR 0011 accepts
that exposure entirely missed between evaluations may not be detected; historical
reconstruction is not required. Detected positives and commitments remain irreversible.

### Sampled observation contract revision (documentation only)

Revised [ADR 0011](../decisions/0011-dynamic-reveal-and-representation-authority.md)
selects bounded periodic evaluation of current world state for active recipient-local
residencies, with optional mutation-driven prioritization. No historical geometry
journal, movement ledger or world reconstruction is required. Entirely unsampled
transient exposures may be missed; every detected positive, committed disclosure and
pending correction retains its irreversible lifecycle meaning. Genuine world UNKNOWN
still fails visible under the existing policy; budget-incomplete evaluation is neither
UNKNOWN nor NOT_OBSERVED. No fixed visibility radius, FOV or direction rule is added.

This changes the contract, not the implementation. Current observation traversal
still excludes correction-pending memberships; future integration must allow coverage
of other eligible subjects during pending/in-flight correction. Tracking exit, not a
chunk-boundary crossing or resend, ends residency ownership. Existing occurrence
tracking, recipient-local disclosure and failure containment remain unchanged.

Before activation, persistent-visibility detection and correction delivery need
validated bounded latency under admitted CPU/memory workloads. Quantitative bounds
await capacity testing. Incomplete/oversized paths, including the compatibility
ceiling's current throwing behavior, require an explicit operational policy; targeted
fail-visible fallback for exhaustion is not approved by this revision. Correction
recovery, memory admission, transport stalls, exclusive authority and real-server
validation remain prerequisites. No runtime scheduling or V2 activation occurred;
V1 remains the sole active authority.

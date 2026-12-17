> Historical checkpoint evidence through A4.5b.1. Relative source references describe that revision.
> Current architecture: [stateless implementation](../ANTI_XRAY_CURRENT_IMPLEMENTATION.md).

# MundoZ AntiXray Runtime Integration Readiness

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


## Checkpoint A4.3 — operational path connected, activation still blocked

Mutation admission, protected-candidate filtering, shared pending reservations, current
tracking/proximity eligibility, fresh evaluation/positional delivery and lifecycle cleanup
are now connected under existing V2 authority. Production authority is still default-false;
V1 remains active. No operational pending runtime is allocated for dormant V2, and no
activation setter or external configuration was introduced.

Approved experimental limits are centralized in MinecraftRevelationLimits. Server-wide
8192 capacity, 256 examinations, 64 evaluation slots and 256 status checks are shared across
all levels; the 4096 level and 512 chunk limits include claims and retries. Group rejection
counts as examination. Pending candidates do not expire by age. Failed/partial deliveries
receive at most one fresh retry; callback absence expires at 40 ticks. Deadline processing
uses only due entries and is bounded by 64 starts per tick, with the 8192 reservation bound
covering skipped tick observations. Native player enumeration/fanout is not constant-time.

Completion distinguishes conclusive non-protection/enclosure, known exposure with completed
local writes, insufficient evidence, absent recipients, obsolete ownership and failed output.
Mixed batches settle individual candidates; unresolved candidates and newer arrivals remain
independent. No-recipient handoff avoidance does not consume a retry. Old attempts are
cancelled before retry/cleanup, so late callbacks cannot settle newer work. Aggregate counters
record capacity rejection and failed/timed-out attempts without per-ore logging. No recovery
scan, automatic chunk transmission or persistent retry/discovery database is present.

A4.4 must still address the legacy dependencies deliberately: baseline inventory/binding and
occurrence acquisition used by ordinary-update accounting and corrections; output readiness,
section snapshots and repeated freshness/ABA checks; and VISIBLE_ONLY or any non-NONE
correction summary selecting authoritative whole-chunk output. Those sends can disclose
unrelated hidden ores, including on ordinary initial sends/resends, and remain an activation
blocker. Stateless revelation adds no dependency on disclosure history or legacy terminal
correction delivery. Controlled multiplayer/Xray and eventual comparative performance testing
remain necessary before production activation; the numeric limits are not measured optima.

Operational transport callbacks record counts only; they do not schedule server-side
finalization tasks. The runtime's 256 status-check allowance includes immediate checks
of newly created attempts as well as existing attempts. Deadline checks are separately
bounded as described above. Standalone delivery retains its previous callback-dispatch
contract for existing consumers and tests.

## Checkpoint A4.2 — admission integrated only through an explicit opt-in boundary

The coordinator now offers `observeSectionWriteAndAdmit` with an explicitly supplied
`MinecraftMutationRevelationAdmission` and bounded pending-work instance. The production
Mixin remains on its original no-admission entry point. Therefore neither dormant V2 nor
a future authority change alone installs an operational producer without a consumer.

The opt-in boundary consumes piston origin before the native storage invocation, preserves
one original operation and existing bookkeeping, and only then attempts six-face pending
admission for newly exposing transitions. No-op/piston/irrelevant transitions cannot remove
older work. Exact source and target ownership use non-loading resolution and the container's
live-owner validation. Capacity exhaustion is reported without eviction or authoritative
refresh. Admission failure after completed storage returns FAILED, potentially with confirmed
partial admissions and unconfirmed remaining outcomes; it does not throw a new native-write
failure. Native exceptions and fatal errors retain their existing propagation contracts.

A4.3 must supply explicit level-owned capacity/admission/claim limits, bounded servicing,
chunk replacement/unload and level/server cleanup, and an explicit rejection/failure policy.
It must deliberately wire the opt-in entry point instead of the current Mixin consumption
plus no-admission call: consuming the marker twice would lose direct-piston exclusion.
No registry, setter, production limits, retry or overload recovery is selected here. Outcomes
remain caller responsibilities; neither admission nor packet construction proves revelation
or client receipt. Deferred evaluation must read fresh authoritative state, then use the
separate proximity/native-recipient/delivery contracts. Ordinary update notification limits
and silent writes remain unchanged.

Source bounds are six candidates, at most three chunk groups and at most six bounded batches;
native live-owner lookups remain per batch, with one additional resolution per horizontal
chunk and one source freshness lookup. These are operation counts, not performance results.
Existing authority guards and independent shadow diagnostics remain intact. A4.1 legacy
bookkeeping overhead and authoritative bypass limitations are neither extended nor resolved.

## Checkpoint A4.1 — stateless initial output connected, authority still dormant

The existing authority-gated native chunk output now uses current adjacency preparation
for normal OPEN_PROTECTED/NONE sends and resends. There is no geometric preparation or
discovery-history approval in that branch. The existing writer appends its immutable
payload; exact source/section/connection ownership, section ordering, fixed size, buffer
identity, freshness validation and failure accounting remain enforced. V1 output and
shadow diagnostics are unchanged. V2 still defaults false and has no activation setter.

Temporary compatibility exceptions remain exactly as before: VISIBLE_ONLY or any pending/
in-flight correction summary selects whole-chunk authoritative composition, including on
ordinary native sends/resends. Positional debt is sufficient. Successful baseline acquisition
does not create debt, but setup/availability containment and failed delivery can. These
sends do not automatically discharge claims. No additional authoritative condition was
introduced; unrelated hidden ores can still be exposed by this exceptional legacy recovery.
This limitation must be resolved before activation and must not become routine revelation.

Baseline inventories, bindings and occurrence interests remain for the still-connected
ordinary-update capture/accountant, legacy corrections and ownership readiness. Normal
initial output does not consult disclosure history, but retains operation-local section
snapshots and current-binding freshness/ABA checks. Consequently baseline acquisition,
full-section binding lookup, snapshot copying and repeated validation remain overhead
beyond the lazy preparer. Their replacement/removal requires deliberate preservation of
still-connected delivery contracts; this checkpoint does not retire them wholesale.
Representative V1/V2 performance comparison must wait until those dependencies and the
intended runtime integrations are resolved, rather than benchmarking this transitional
path as the final architecture.

Dynamic revelation admission, pending servicing, proximity integration, delivery integration,
capacity/overload policy and activation remain separate approvals. No scheduling, new policy,
protected refresh or additional authoritative fallback was introduced.

## Checkpoint A3.5b — piston exclusion boundary established

Direct native piston movement/finalization calls now carry an authority-gated,
single-consumption level/position marker. The storage hook consumes it before writing,
even for no-ops, but always preserves the legacy mutation coordinator. Future revelation
admission must use that boolean only to decline new admission for the direct write;
it must not cancel older pending work, suppress packet delivery or skip ownership and
occurrence bookkeeping. No production revelation admission is connected yet.

Coverage includes `PistonBaseBlock.triggerEvent`/`moveBlocks` and
`PistonMovingBlockEntity.tick`/`finalTick`, including finalization destruction.
Nested scopes restore in `finally`; consumed inner markers never expose outer markers.
Indirect callbacks, scheduled fluids, explosions and independent mod writes are not
excluded merely because a piston caused them. Arbitrary mods replacing native ordering
or bypassing these call sites are not covered by the verified target contract.

The exclusion mechanism is dormant under V1 authority. Activation remains a separate
approval: V2 defaults false, no runtime switching is introduced, and pending-work
servicing, notification semantics, lifecycle integration and delivery completion/retry
policies remain outstanding. Historical ADRs are retained; this checkpoint implements
the subsequently approved direct-write boundary, not general piston provenance.

## Checkpoint A3.4 — delivery available, orchestration still absent

Disconnected `MinecraftStatelessRevelationDelivery` combines fresh evaluation and
positional handoff in one uninterrupted server-thread call. Future orchestration
should pass eligible positions directly to avoid duplicate exposure evaluation.
Older positives are re-evaluated; component boundaries alone do not require a second
check. Applicable native tracking recipients, including distant trackers, share the
same positive packet. Initial transmission pending, stale level/chunk ownership and
invalid connections prevent delivery. No discovery commitments are imported.

Local write completion is explicitly distinct from client receipt. Partial failures,
invalidated targets, no recipients and stale ownership cannot report whole-batch
success. Attempts expose per-target evaluation coverage and aggregate write counts,
not per-recipient discovery state. They do not complete pending claims automatically.
Future integration must decide mixed/no-recipient completion, retry versus restoration,
outstanding-attempt admission, cancellation on lifecycle exit and missing callbacks.
There is no persistent retry subsystem or timeout policy. All retries would require
fresh evaluation rather than packet replay.

The synchronous path assumes native handoff does not reenter geometry mutation or
pump tasks; callback completion does not re-evaluate exposure. Existing legacy ordinary
packet wrappers remain connected and must be deliberately reconciled before activation.
The new component neither connects those wrappers nor bypasses them. Bounded batches
limit target preparation, not native player lookup or fanout independently of tracker
count. Global processing/transport bounds and failure recovery remain unresolved.

V1 remains the sole active authority, V2 remains default-false, and this component has
no production caller. Pending servicing, mutation admission, lifecycle wiring and
activation are separate future checkpoints. No new scheduler, whole-chunk recovery,
monitoring, proximity recipient filter or runtime configuration was introduced.

## Checkpoint A3.3b.3 — proximity selection, no runtime servicing

Disconnected eligibility now selects existing pending positions within inclusive
20-block three-dimensional distance from a current applicable native tracker to
the block center. Initial chunk protection remains distance-independent. Eligibility
does not evaluate exposure and does not bind a candidate to its activating player.
Future revelation may be shared with all applicable tracking recipients.

Pending chunk/section maps now carry their own fair rotation. Caller-supplied group
and candidate budgets include rejected work; distant candidates remain pending.
One rotating section per visited chunk and at most one claim per turn keep selection
bounded without snapshots or another queue. Native tracker lookup occurs at most
once per visited chunk; it scans Minecraft's player set and allocates a list, so
budgets are not CPU guarantees independent of player count. No separate player index,
movement history, recipient discovery state or production budget defaults were added.

Existing capacity, ownership, restoration and cleanup contracts remain intact.
Lifecycle wiring, aggregate servicing budgets, mutation admission, actual exposure
evaluation and delivery are still absent. Movement interception, tick registration,
overload recovery, piston exclusion, explosion scheduling and protected refresh are
outside this checkpoint. V1 remains active, V2 default-false, and no production caller
invokes the pending container or eligibility component. No additional scheduler was added.

## Checkpoint A3.3b.2 — pending-work container, no runtime integration

`MinecraftPendingRevelationWork` now provides bounded sparse packed-position
storage grouped by exact chunk owner and section within one level. Admission is
chunk-batched with one non-loading ownership lookup. Caller-supplied capacity,
batch and claim limits have no production defaults. Pending and claimed entries
both consume capacity. Explicit exhaustion never evicts existing work.

One claim can be outstanding per container. Success preserves newer arrivals;
failure restores reserved work and merges duplicates. Exact-owner removal,
replacement and idempotent closure isolate stale work and release claims. Missing
or inaccessible FULL data prevents claims and restores outstanding work at
completion; actual unload cleanup must call exact-owner removal. Spatial storage
queries require no terrain reads. These are operation bounds, not performance
measurements or a server-wide budget.

No production caller, lifecycle registration, scheduler or packet delivery was
added. Future integration must wire chunk unload, level removal and shutdown,
bound aggregate admission/processing, enforce proximity eligibility, evaluate fresh
authoritative state and select native tracking recipients. Successful container
completion does not prove delivery; ordinary update ordering, failed delivery,
retry and stalled-claim responsibility remain unresolved. Rejected admissions stay
explicitly caller-owned. Future overload policy should prioritize server performance
over perfect revelation completeness; this checkpoint chooses no recovery/drop policy.
Piston feasibility, explosion handling and protected refresh remain outside scope.

The ten-target default, existing policies and independent shadow diagnostics remain
unchanged. V1 stays active, V2 default-false and A3.1b guards intact. Old correction
and disclosure machinery is neither reused nor modified by this container.

## Checkpoint A3.3b.1 — default protection selection

The ten-target default in ADR 0012 is implemented and tested independently of
runtime activation. Excluded ore identities and mappings remain for future
configuration. Optional shadow evaluation inherits the new default; V1 remains
unchanged and active, V2 default-false, and A3.1b guards remain intact.

The approved 20-block dynamic eligibility radius is future scheduling work.
Movement may activate only existing mutation-originated pending work, never scans
of unchanged terrain. Valid results may reach all applicable native tracking
recipients. Initial chunk protection and exposure classification are unaffected.
Piston-originated mutation exclusion still requires technical feasibility review.
That policy checkpoint implemented none of these mechanisms; A3.3b.2 above adds
only disconnected pending storage. Proximity scheduling, explosion handling and
refresh remain unimplemented.

Favor simplicity against the practical V1 baseline. Comprehensive comparative
performance testing remains deferred until V2 is functionally complete; no
measured performance improvement is claimed by this policy checkpoint.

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

## Current readiness — Checkpoint A1

[ADR 0012](../decisions/0012-v1-derived-stateless-antixray.md) supersedes the previous observation/disclosure activation contract.
V1 is the sole active authority. The approved stateless adjacency architecture now has isolated preparation
components, but is not connected to production output or activation-ready. Existing dormant output, correction
and geometric components require reassessment; passing their old tests is not proof
of the new gameplay contract.

The finite implementation order is:

1. Record the approved contract (A1, documentation only).
2. Characterize V1 and implement isolated ore/adjacency classification, including
   source/flowing water and lava, all approved glass and waterlogged exclusions.
3. Adapt private initial/resend output to current-state decisions without discovery
   commitments or residual geometric collector calls.
4. Connect bounded local mutation work to tracking-aware correction delivery; prove
   the smaller dependency model against V1's 729-position incidental repair behavior.
5. Resolve and validate capacity, unavailable-data and delivery-failure policies;
   establish exclusive authority and obtain approval for controlled server testing.

Reuse the existing correction driver only as appropriate to pending event delivery.
Do not build a second scheduler or retain geometric observation traversal, path
budgets, the 8,192-visit ceiling, discovery sets or disclosure-driven terminal states
as new-runtime requirements. Occurrence and residency machinery must justify itself
through current delivery safety, not historical ore knowledge.

Activation still requires valid private serialization, exact current output ownership,
tracking cleanup, stale-callback isolation, bounded work, correct multiplayer revelation
and real-server validation. Queue/admission limits, overflow, unavailable data outside the preparation policy
below, recovery beyond the approved preparation fallbacks, retry/stalled writes
and unsupported corrections remain explicit owner decisions. No general fallback policy
or quantitative performance guarantee is selected here. Test against stable V1 and this integration branch separately.

## Checkpoint A2.2c.2 readiness: isolated stateless preparation

The stateless adjacency preparer is implemented but disconnected from chunk output.
It uses one lazy private copy and one application-level position traversal when
needed, with no per-position replacement list. Current authoritative exposure is
independent of recipients and historical discovery. The new evidence API preserves
an ore on unavailable adjacency, preserves known exposure despite missing facts,
and treats known world-height boundaries as non-exposing. Missing neighboring data
is not fabricated as air or solid terrain; malformed inputs reject explicitly.

A shared immutable serialized payload supports exact-size private preparation and
append. Existing geometric prepared results retain their complete metadata contract.
Transformation failures retain the writer's authoritative fallback; structural/read
failures, authoritative serialization failure, fatal errors and append failure do
not become silently successful output. No packet-sizing or palette-compaction change
is included. Operation-count tests do not establish production performance.

V1 is still the sole active authority; V2 remains default-false. Production integration,
A3 event-driven revelation and ordinary-update interaction, bounded admission and
failed-delivery policies, exclusive activation, and controlled multiplayer/Xray
validation remain outstanding. There is no new scheduler or monitoring. Future
integration must preserve native chunk tracking, non-loading world access and
fresh delivery ownership without restoring ore-discovery history.

## Checkpoint A2.2b status

The isolated section replacement selector is implemented with one explicit domain
priority: Stone; Deepslate Y/X/Z; Netherrack; End Stone; Tuff; Basalt Y/X/Z;
Blackstone; Granite; Diorite; Andesite. Its fourteen concrete choices preserve exact
states through existing mappers. Material priority precedes orientation priority;
nondefault Deepslate now wins over lower-priority materials. Existing dormant/shadow
compatibility consumers also receive the expanded choices. V1 output is unchanged.

The new `selectFrom` operation stops at the first `maybeHas` match and performs at
most fourteen availability-predicate evaluations, not fourteen primitive operations.
It creates no candidate collection or full-section scan. Local unused entries and
conservative global-palette matches remain valid inputs to this availability contract;
no occurrence proof or palette compaction is implied. There is no arbitrary solid
fallback and no runtime dependency on generation tags or ore provenance.

Empty selection is explicit. Future private preparation is approved to use authoritative
output when no approved candidate exists; this is a fail-open protection limitation,
not a hidden-state guarantee. Runtime fallback integration and existing writer failure
policies are unchanged. The new operation has zero production-output callers. Next
integration must invoke it once per stateless section preparation and retain valid
fixed-buffer output; no changed palette-size behavior is authorized by this checkpoint.
A2.2c.2 below the current-readiness summary supplies isolated adjacency preparation
and its unavailable-neighbor policy. V2 remains default-false; production output,
event-driven revelation and activation remain future checkpoints.

## Checkpoint A2.1 status

The isolated ore-only protection rule, stateless six-face eligibility policy and
explicit Minecraft neighbor classifier are implemented. The new adjacency classes
have no runtime callers. V1 remains active and the V2 authority query is default-false.
Existing optional shadow/default-protection consumers now exclude lava; this changes
classification/diagnostics, not V1 output. The older geometric consumers have not been
converted into a new adjacency runtime by this checkpoint.

Subsequent A2.2b/A2.2c.2 sections record replacement selection and private preparation,
including cross-chunk reads and unavailable-neighbor/world-boundary decisions.
Mutation-driven delivery and V1's incidental radius-four repair behavior still need
their dedicated integration checkpoint. No overload or failed-send fallback is approved
by these isolated policies. There is no measured performance
claim or activation readiness.

## Historical implementation and investigation record

The remainder preserves earlier audits and implemented-component details. Statements
below prescribing observation/disclosure semantics, terminal recovery or activation
order are historical and superseded by ADR 0012; code descriptions remain evidence
about the existing implementation. None authorizes activation or requires retaining
that architecture. Current world/packet safety and unresolved decisions are specified
by ADR 0012 rather than inherited wholesale from the old roadmap.

## Purpose

This document audits the active v1 runtime and maps the inactive v2 slices to
their eventual runtime boundaries. It defines readiness work only. The active
runtime, packets, palettes, chunks, mixins, and gameplay remain unchanged.

## Former Contract and Dependency Order

[ADR 0011](../decisions/0011-dynamic-reveal-and-representation-authority.md) extends
ADR 0010 and is authoritative for dynamic correction, disclosure accounting,
terminal VISIBLE_ONLY recovery, exclusive server-session authority, and activation.
V1 remains the sole client-visible authority; this document activates nothing.

The current order is: architecture contract -> authoritative baseline acquisition
-> inactive current-binding preparation -> disclosure-safe position delivery
-> ordinary authoritative-update accounting -> dynamic observation/recovery
-> inactive chunk-output integration -> separately approved exclusive V2 activation.
Baseline and preparation may precede reveal because they have no client-visible
output. Hiding activation may not precede proven reveal/update correctness.

The historical roadmap and guarded activation proposal below are explicitly
superseded as activation instructions. Their investigation details remain useful.
Concrete finite correction-service latency and workload capacity must be selected
and validated before activation; no architectural tick constant is prescribed.

The disconnected section-output composition is now implemented independently of
production activation. It closes the internal decision-to-section accounting gap;
it does not satisfy the remaining gameplay, output-hook, authority or activation
requirements. It also supplies explicit authoritative section output for later
whole-chunk recovery without implementing that recovery.

## System Boundaries

The authoritative world is the Minecraft server state. AntiXray may read that
state, but it must never modify it.

Observation analysis derives facts about an observer and a target. Observation
policy turns those facts into an `ObservationDecision`. AntiXray policies then
decide whether protected information should be replaced or revealed.

Player representation is temporary, observer-specific information. Minecraft
packet and chunk encoding serializes that representation. Encoding is an
infrastructure responsibility and must not leak into application or domain
code.

## Active v1 Obfuscation Flow

1. `PlayerChunkSenderMixin` injects at the head of `sendChunk` and stores the
   player, level, and chunk in `AntiXrayContext`.
2. Minecraft constructs `ClientboundLevelChunkPacketData` and calls
   `LevelChunkSection.write` from `extractChunkData`.
3. `ClientboundLevelChunkPacketDataMixin` redirects that write to
   `AntiXrayObfuscator.writeSection`.
4. The obfuscator writes the original section immediately when transmission
   context is absent or the section contains no v1 protected block.
5. `findSafeReplacement` checks the current section for stone, deepslate,
   netherrack, end stone, and tuff in that priority order. It then permits an
   arbitrary first solid fallback after excluding protected blocks, air,
   bedrock, barrier, obsidian, and crying obsidian.
6. The obfuscator copies the section. It rejects an unassociated section and
   writes the original section when its index cannot be found in the active
   chunk.
7. For each protected block, v1 evaluates exposure through the six adjacent
   world positions. Air, non-occluding blocks, and fluids count as transparent.
8. v1 also applies a player-distance branch to structure-like blocks.
9. Hidden blocks are changed only in the copied section. The authoritative
   chunk is not changed.
10. If no representation changed, the original section is written. Otherwise,
    copied-section counts are recalculated and the copy is serialized.
11. `PlayerChunkSenderMixin` clears the thread-local context on normal method
    return.

The current context cleanup is injected at `RETURN`, not a Java `finally`
boundary. Exceptional exits therefore require explicit consideration before a
future runtime migration, but this readiness mission does not alter the mixin.

## Active v1 Reveal Flow

1. `MundoZAntiXrayMod` registers `AntiXrayRevealer` during initialization.
2. `PlayerBlockBreakEvents.AFTER` triggers after a block break.
3. Non-server worlds and non-server players are ignored.
4. The revealer scans the inclusive radius-four cube around the changed block,
   reading 729 authoritative block states.
5. `AntiXrayBlocks` identifies v1 protected candidates.
6. Exposure is evaluated through the same six-neighbor transparency rule used
   by obfuscation.
7. For an exposed candidate, a `ClientboundBlockUpdatePacket` containing the
   authoritative state and position is sent through that player's connection.

The update changes one player's client representation. It does not modify the
world. The active reveal trigger, radius, adjacency rule, and packet delivery
are gameplay and runtime behavior outside this mission.

## Existing v2 Slices

### Protection

`BlockIdentityMapper`, `ProtectionEvaluationService`, and the protection domain
form a tested input and decision boundary. The v2 protected set intentionally
excludes geode blocks and `TUFF_SLAB`, while the active v1 path still includes
them. Replacing the classifier would therefore change behavior and requires
human approval.

### Replacement

`MinecraftReplacementService` connects Minecraft input mapping, protection,
replacement selection, and Minecraft output mapping. It is inactive and
fail-visible. Its missing runtime input is the list of accepted terrain states
available in the section being represented.

The v2 policy accepts only the five documented terrain representations. It does
not preserve v1's arbitrary solid fallback. This is safer because absence of an
accepted representation keeps the original block visible.

### Prepared section output

The inactive `MinecraftSectionRepresentationWriter` separates complete section
preparation from destination append. Preparation selects transformed output or
fresh authoritative fallback and exposes the actual concrete replacement
positions before output begins. Positions outside that set are authoritative;
an authoritative outcome exposes the whole section. Future runtime lifecycle
coordination must commit affected residency-local subjects before append. The
writer owns neither those subjects nor residency state, and append performs no
fallback selection. No production caller exists.

### Representation lifecycle

`AuthoritativeInformationSubject` and
`RepresentationDisclosureLifecycle` provide a Minecraft-independent
boundary between desired and lifecycle-approved `ReplacementResult` values.
One lifecycle instance represents one client chunk residency and retains only
opaque subjects whose authoritative visibility has been committed. Position
plus block identity is not treated as an occurrence identity.

Approval does not mutate lifecycle state. Runtime code must commit visibility
before beginning output that exposes authoritative information. A later output
failure leaves that subject conservatively committed and therefore
`KEEP_VISIBLE` for the residency. Production residencies now own this model,
but no V2 output path calls it. Future output infrastructure must coordinate
authoritative occurrence continuity and lifecycle mutation with output on the
server execution context.

### Lazy authoritative occurrence tracking

`MinecraftAuthoritativeOccurrenceTracker` is a Minecraft infrastructure state
machine owned once per exact `ServerLevel` runtime; the tracker does not discover
or retain a level itself. Calls have an authoritative server-thread precondition.
Production mutation observation and pre-send baseline interest acquisition are
wired; neither grants output authority.

Tracking is lazy and reference counted by immutable absolute `BlockPos` keys.
A current watch may contain a mapped protected `BlockIdentity` and an opaque
tracker-local occurrence token, or it may remain current with neither while no
supported protected occurrence occupies the position. A token exists if and
only if a mapped protected identity is current. An uninterrupted transition
between states mapping to the same protected identity preserves that token;
departure removes it, and a later protected identity receives a new token.

Normal last-interest release removes a watch. Chunk replacement instead leaves
active watches observably invalidated and exposes no stale occurrence facts.
The production observation boundary is the internal section write in
`LevelChunk.setBlockState(BlockPos, BlockState, int)`, as detailed below.
The pre-send coordinator establishes authoritative baselines at acquisition. Direct mutation through
`LevelChunkSection.setBlockState` remains outside that initial guarantee.

### Reveal

`MinecraftRevealCandidateScanner` preserves the radius-four read boundary and
maps supported candidates without modifying the world. `DefaultRevealPolicy`
combines an already-produced protection decision and observation decision.

RevealCoordinationService and the observation collector/evaluation services are
implemented. Conditional shadow evaluation remains non-authoritative. Missing are
production current-binding coordination, bounded dynamic correction, disclosure
accounting, and delivery. ADR 0011 supplies their contract, not their implementation.
Radius-four post-break scanning alone cannot establish V2 correctness coverage.

### Observation

`ObservationContext`, `ObservationDecision`, `ObservationPolicy`, and
`ObservationEvaluationService` now form a tested inactive domain flow. Ordered
path behavior explicitly distinguishes pass-through, occluding, and unknown
facts. The first occluder is observable, information behind it is not, and
unknown facts fail visible.

`MinecraftObservationPathClassifier` translates concrete Minecraft block
states into approved path behavior. Explicit collection coverage includes all
waxed and weathering copper grates and copper bars without widening the
fallback for unrelated blocks. The classifier does not read the world,
construct a path, select sample points, or connect decisions to the runtime.

`MinecraftObservationTargetSampler` and `MinecraftObservationPathCollector`
provide the inactive read-only collection boundary. They use the active camera
eye, deterministic center and observer-facing face samples, Minecraft voxel-
grid traversal, already-loaded chunks, and target-cell exclusion.

`ObservationPathEvaluationService` aggregates the existing single-path
decisions without changing `DefaultObservationPolicy`. Any observed or unknown
sample keeps the target observed; every sample must be not observed before the
aggregate is not observed.

Accepted ADR 0003 explicitly rejects treating physical contact as equivalent
to observation. Consequently, the v1 adjacency check cannot silently become
the v2 observation implementation.

## Exact Future Integration Points

For chunk obfuscation, the existing redirect around
`LevelChunkSection.write` is the current representation-encoding boundary. A
future v2 section representation builder could be called before encoding, but
changing that redirect or the written section requires packet and palette
review.

For reveal, the existing post-break event is the current candidate trigger.
Future infrastructure may reuse that event only after an application use case
can obtain an approved observation decision and emit a player-specific update.

`AntiXrayContext` is the current bridge from player/chunk transmission to
section serialization. A future infrastructure context must preserve nesting,
cleanup, player association, and fail-visible behavior before it can replace
the legacy context.

## Required Inputs and Missing Components

### Replacement terrain candidates

MinecraftSectionReplacementCandidateSource implements the section-local source
for stone, deepslate, netherrack, end stone, and tuff. Production representation
coordination must supply these accepted terrain inputs to the existing policies.

This source is read-only. It must not inspect or modify encoded palette data,
copy the section, sample neighboring chunks, invent arbitrary fallbacks, or
change replacement priority.

### Reveal observation decisions

The pure observation policies, Minecraft path collector, target sampler, and
multi-path evaluation are implemented under accepted observation ADRs. Conditional
shadow callers discard their results. The missing capability is authoritative
runtime reevaluation and correction, governed by ADR 0011. Adjacency must not be
substituted for observation. Pending required disclosure survives later occluded
samples and cannot depend on another mutation.

### Representation output

Chunk representation construction and block-update delivery are distinct
Minecraft infrastructure boundaries. The application layer should return
decisions or representation changes without knowing `FriendlyByteBuf`, chunk
palettes, or packet classes. Concrete output ports or adapters should be added
only when a reviewed runtime caller demonstrates their exact contract.

## Safety Contracts

- Missing transmission context writes the original section.
- Unsupported Minecraft input preserves the original state.
- `NOT_PROTECTED` preserves the original state.
- Missing accepted replacement candidates preserve the original state.
- Invalid or unavailable observation information must not cause obfuscation.
- Domain and application code never depend on Minecraft serialization.
- Candidate collection is read-only.
- Representation construction never modifies authoritative world state.
- Recoverable transformed-section preparation/encoding failure selects complete
  authoritative staging when possible, never partially transformed output.
- Observation uncertainty requires conservative visible correction under ADR 0011;
  unavailable authoritative data retains the obligation without loading chunks.
- Authoritative fallback must commit exposed current subjects or use trustworthy
  terminal containment; it cannot later create undisclosed replacement capability.
- Failed authoritative serialization or destination output propagates/aborts rather
  than inventing valid fallback bytes; previous disclosure commitments remain.

## Readiness Gaps

- runtime caller and performance validation for observation path collection;
- production use of current-binding preparation and immediate binding freshness/rebinding;
- production orchestration of implemented reveal policies and disclosure lifecycle;
- production position-delivery and authoritative-update accounting integration;
- bounded dynamic correction, including terminal VISIBLE_ONLY recovery;
- lifecycle integration above the implemented inactive section writer;
- complete packet/runtime validation beyond existing section and compression fixtures;
- comparative v1/v2 behavior fixtures;
- reviewed lifecycle replacement for `AntiXrayContext`;
- reviewed bootstrap wiring for v2 services;
- explicit approval for the v1-to-v2 protected-set behavior change;
- explicit approval for any mixin or runtime-path modification.

## Historical Commit-by-Commit Migration Roadmap — Superseded

The following is preserved history, not the current work order. In particular,
steps 9–10 must not be followed to activate hiding before reveal correctness.
Completed pure coordination, observation, and section preparation are described
above. ADR 0011 and the current dependency order replace this activation guidance.

Each item below is a separate mission unless human review approves a narrower
grouping. Every commit must compile, pass its focused tests, pass the complete
test suite and clean build, and leave a valid fail-visible representation.

### 1. Decide the minimum observation contract - complete

Document and accept the facts required for AntiXray observation, including
occlusion, transparent blocks, fluids, observer position, unavailable data,
and the relationship between chunk obfuscation and reveal. This is a human-led
architecture decision because the accepted ADR rejects v1 adjacency semantics
without defining an executable replacement.

### 2. Implement observation facts and policy - complete

Complete or replace the currently hard-coded `ObservationEvaluationService`
using pure domain concepts and an accepted `ObservationPolicy`. Add exhaustive
pure tests for observed, not-observed, and unavailable-fact behavior. Do not
connect it to Minecraft runtime code.

### 3. Add read-only Minecraft observation analysis - complete

Minecraft classification, target sampling, ordered path collection, and
multi-sample evaluation are complete as an inactive slice. Runtime callers,
performance validation, and representation integration remain separate
missions.

### 4. Complete inactive reveal coordination

Connect supported reveal candidates, protection evaluation, supplied
observation decisions, and `DefaultRevealPolicy` in an application use case.
Return representation decisions without depending on Fabric events or
Minecraft packets.

### 5. Define and implement inactive representation outputs

Introduce only the concrete boundaries required by reviewed callers: one for a
temporary section representation and one for player-specific reveal updates.
Use in-memory fakes to prove application behavior before implementing packet
adapters.

### 6. Characterize section encoding

Build fixtures that serialize unchanged and copied `LevelChunkSection`
instances. Verify block counts, palette validity, serialized size, and complete
byte output. Capture the current v1 fallback and failure paths without changing
the redirect or serializer.

### 7. Build an inactive v2 section representation adapter

Apply approved protection, observation, and replacement decisions to a copied
section. Never mutate the authoritative section. Compare its representation
against characterized v1 cases and require original-section fallback for every
incomplete or invalid evaluation.

### 8. Approve behavior differences

Review the intentionally smaller v2 protection set, removal of arbitrary solid
replacement fallback, and observation-based visibility. Record which changes
are accepted for runtime activation. Do not hide these differences behind a
refactoring commit.

### 9. Integrate chunk representation under explicit runtime approval

Historical ordering superseded: inactive integration may precede activation,
but client-visible hiding must wait for ADR 0011's reveal/update guarantees.

Replace one reviewed delegation boundary while retaining the original-section
fallback. Do not change the mixin injection point and representation encoding
in the same commit. Validate on representative Overworld, Nether, and End
sections before expanding the runtime path.

### 10. Integrate reveal separately

Historical ordering superseded: separate implementation is still appropriate;
reveal correctness must precede hiding activation, not follow it.

After chunk representation is stable, connect the approved observation source
and reveal use case to player-specific updates. Preserve the radius and trigger
unless a separate gameplay decision approves changes.

### 11. Remove legacy code in a dedicated cleanup mission

Remove `AntiXrayObfuscator`, `AntiXrayRevealer`, `AntiXrayBlocks`, or
`AntiXrayContext` only after their replacements are active, tested, and
reviewed. Do not combine removal with runtime activation.

## Historical First Runtime Integration Proposal — Superseded

This proposal's exclusion of reveal migration and unconditional fallback wording
are historical, not activation permission. ADR 0011 requires dynamic correction,
ordinary-update accounting, disclosure-safe fallback, and exclusive authority before
any hiding. Retained V1 code may support another startup selection, never automatic
same-session rollback to V1 hiding after V2 failure.

### Mission Name

Guarded Chunk Representation Integration

### Objective

Connect a previously completed and byte-characterized v2 section
representation adapter to the existing chunk transmission boundary while
preserving an unconditional original-section fallback. This is the smallest
runtime step that exercises protection, observation, and replacement without
also migrating reveal.

### Prerequisites

- accepted observation semantics and failure behavior;
- implemented observation facts, policy, and Minecraft fact adapter;
- inactive section representation adapter;
- byte-level section encoding characterization;
- approved v1-to-v2 protection and replacement behavior differences;
- explicit human approval to modify the active runtime path.

### Scope

- use the existing chunk transmission context and current serialization
  interception point unless separately reviewed;
- delegate one section at a time to the v2 representation adapter;
- write either one complete valid v2 copy or the complete original section;
- retain the legacy path until comparative runtime validation succeeds;
- add Overworld, Nether, End, unsupported-block, missing-context, and failure
  tests.

### Out of Scope

- reveal migration;
- new observation semantics;
- mixin injection-point changes;
- palette format changes;
- packet format changes;
- protection-target or replacement-priority changes;
- legacy removal.

### Completion Criteria

- authoritative sections remain unchanged;
- every failure writes the original section;
- encoded output is structurally valid and fully consumed by the client;
- reviewed v2 decisions match the accepted behavior matrix;
- the legacy implementation remains available for rollback;
- focused, complete, clean-build, and server-level validation pass.

This mission must not begin automatically from readiness work. Its prerequisites
include decisions and active-runtime changes that require explicit human
approval under `AGENTS.md`.

## Current Runtime Foundation

The following sections describe implemented components and current production
connections, independently of the superseded historical proposals above.

### Inactive residency-local subject binding

`MinecraftResidencySubjectBinder` is an inactive state machine for one
already-established player/chunk representation residency. It owns at most one
occurrence-tracker interest per encountered absolute position and associates
the current tracker-local occurrence token with one residency-local
`AuthoritativeInformationSubject`.

Binding consumes one complete protected-section candidate inventory and is
all-or-nothing. New tracker acquisitions are batch-local until every candidate
is verified; failure releases those acquisitions without changing previously
committed bindings. Repeated binding reuses the existing interest and subject
when the occurrence token is unchanged. A new token receives a new subject
without release and reacquisition.

Candidates absent from later inventories remain owned until binder cleanup so
mutation history is preserved across disappearance and reappearance. Tracker
invalidation or a missing owned watch makes binding unusable. Coordinated
chunk poisoning permanently removes protected-output capability from affected
continuing residencies; it does not restart membership or repair bindings. The
binder performs no disclosure approval or commitment and does not authorize output.

### Authoritative mutation observation

`MinecraftServerLevelAuthoritativeMutationObserver` accepts only a concrete
authoritative transition already proven by the Minecraft section write. The
production hook point is inside `LevelChunk.setBlockState`, immediately after its
`LevelChunkSection.setBlockState` call returns. Observing at method return is
unsafe because removal, placement, and neighbor callbacks can recursively
mutate blocks before that return.

Each observer is externally owned and binds exactly one `ServerLevel` object
to one tracker namespace. It uses canonical `BlockState` reference identity to
filter same-state writes, queries the tracker before mapping, and ignores
unwatched positions without acquiring an interest. A watched CURRENT position
maps the exact previous and requested states through `BlockIdentityMapper` and
delegates occurrence classification to the tracker.

The Minecraft write has already happened when observation begins. Mapping or
notification failure therefore invalidates affected chunk continuity; it
never attempts world rollback. Infrastructure coordination now contains
continuity loss through chunk poisoning. Observer calls have an authoritative
server-thread precondition, and closing the observer does not release interests
owned by residency binders.

`LevelChunkMutationMixin` now supplies this input through the coordinator below,
without output authority. Direct section or paletted-container
mutation by third-party code remains outside the initial guarantee and must be
treated as a compatibility failure or explicit invalidation if detected.

### Infrastructure mutation coordination and binding freshness

`MinecraftRepresentationMutationCoordinator.onAuthoritativeBlockTransition`
accepts the exact `ServerLevel`, exact authoritative `LevelChunk`, position,
and old/new states after a successful storage transition. It snapshots the
position, checks server-thread and ownership health, and delegates to the existing
observer. The caller must first prove live authoritative chunk eligibility;
`chunk.getLevel() == level` alone is insufficient. This operation performs no
loading lookup, world reread, mutation, interest acquisition, or eager rebinding.

| Observer outcome | Coordination |
| --- | --- |
| NO_STATE_CHANGE | No ownership change |
| UNWATCHED | No token, history, residency, or poisoning |
| OBSERVED | Preserve healthy ownership and updated tracker facts |
| INVALIDATED_AFTER_FAILURE / ALREADY_INVALIDATED / CHUNK_INVALIDATED | Invalidate and permanently poison the exact chunk's continuing residencies |
| OBSERVER_UNUSABLE | Revoke attachment/root ownership through existing failure policy |

Recoverable observer exceptions attempt the same chunk containment. Only when
local containment cannot be trusted (including binder cleanup failure), or
ownership is inconsistent/unusable, does coordination escalate to broader
failure. Successful chunk containment preserves other chunks and root health.
Failed/STOPPING/STOPPED ownership is never reopened; INACTIVE remains inactive.
Fatal Errors escape without conversion to results or suppressed diagnostics.
No operation rolls back the completed world transition.

`MinecraftResidencySubjectBinder.isCurrentBinding(BoundCandidate)` is a query,
not output approval. It compares the currently owned subject and occurrence
token with the tracker, requires CURRENT continuity, and checks mapped identity.
Closed/failed binders, missing watches, invalidated continuity, and old tokens
reject the snapshot. Query failures propagate to the caller. Future output must
check operational ownership and freshness on the server thread immediately
before use; a cached successful query is insufficient across mutations.

BoundCandidate remains immutable. Old subjects may remain in disclosure history,
but historical presence cannot authorize current output. O1 → O2 invalidates
old snapshots and rebinding creates S2 without restarting residency. Two players
share the occurrence token but retain separate subjects/disclosure. Same mapped
protected identity (redstone LIT/lava LEVEL) preserves token, freshness, and
subject; A → air → A creates a new token even when mapped identity matches.
There is no observer-to-binder broadcast or snapshot reverse index.

Lazy unwatched retention remains intentional: no interest means no occurrence
history. Later acquisition establishes its baseline from the then-current
authoritative inventory. The production caller is now the section-write boundary
below. No global mutation ledger is created.

### Infrastructure FULL availability-loss coordination

Tracking membership does not guarantee continuously available authoritative FULL
storage. For example, non-loading spectators can retain the same tracking view
after the last loading ticket disappears. Membership and availability therefore
remain independent lifecycles.

`MinecraftRepresentationAvailabilityCoordinator.onFullStatusTransition` accepts
the exact ServerLevel, chunk coordinates, and already-established old/new
FullChunkStatus values. It requires the server thread even for non-loss calls.
Only `oldStatus.isOrAfter(FULL) && !newStatus.isOrAfter(FULL)` triggers containment;
ticking-only changes, repetitions, and promotions return NO_AVAILABILITY_LOSS
without touching attachment ownership.

For loss, existing exact ownership invokes `invalidateAndPoisonChunk`, then
verifies health. Continuing OPEN_PROTECTED residencies become terminal
VISIBLE_ONLY; binder/disclosure capability is discarded while membership and
residency identity remain. Repeated loss is harmless and reclaim never repairs
protection, regardless of whether the same LevelChunk returns. Only genuine
tracking exit/entry may create a new residency and baseline. No chunk epoch,
object-identity epoch, reconstruction, or coupling to mutation coordination is
introduced.

Successful containment returns CHUNK_POISONED, including an empty healthy chunk:
this result creates no residency, watch, or token. INACTIVE ownership stays
inactive; FAILED/STOPPING/STOPPED ownership is never reconstructed. Untrustworthy
containment revokes operational attachment access and fails trustworthy broader
ownership through the existing policy, retaining cleanup diagnostics. Fatal
Errors escape. No chunk/world lookup, loading, packet, or output operation occurs.

The production caller is now `ChunkMapAvailabilityMixin`. Its single
MixinExtras `@WrapOperation` covers both `ChunkHolder.setTicketLevel(I)V`
invocations in `ChunkMap.updateChunkScheduling` with descriptor
`(JILnet/minecraft/server/level/ChunkHolder;I)Lnet/minecraft/server/level/ChunkHolder;`.
`require = 2, allow = 2` enforce exact cardinality without debug injection counting.
There is no ordinal filter, duplicated loss predicate, or ticket-level constant.

The wrapper captures `holder.getFullStatus()`, invokes vanilla exactly once,
captures the new effective status, then synchronously calls the coordinator
with the owning exact ServerLevel and holder ChunkPos. No chunk lookup occurs.
The installed setter is only a field assignment: if it throws, the wrapper
does not report completion or catch the exception. After a successful assignment,
recoverably contained coordinator failure permits vanilla continuation; escaping
contract failures and fatal Errors propagate without Mixin-specific recovery.

The server-thread loading-distance path calls updateChunkScheduling before
highest-allowed-status and future processing. Coordination therefore precedes
Fabric FULL demotion callbacks, pending unload, and physical unload. Reclaim's
second setter site delegates the same way and cannot reopen poisoned residencies.
No membership calls, epoch, mutation-coordinator calls, or output are introduced.

`./gradlew availabilityMixinAudit` transforms the exact installed Minecraft
26.2 with Fabric Loader 0.19.3, Fabric API 0.149.2+26.2, MixinExtras 0.5.4, and
Fabric Sponge Mixin 0.17.3+mixin.0.8.7. It verifies both wrapped sites and ordered
delegation, existing V1/server-storage/tracking/player-removal Mixins, and
hard failures for isolated zero-, one-, and three-target drift fixtures.
It starts no world or network listener and does not claim gameplay validation.

Authoritative mutation production integration is described below. FULL loss
independently protects retained continuity when writes are not eligible for
observation. Baseline acquisition validates current eligibility; future output must validate
authoritative eligibility and binding freshness. V1 remains the sole
client-visible authority.

### Server and residency ownership

`MinecraftServerRepresentationRuntime` is an ordinarily constructible,
root for one exact `MinecraftServer`. It owns an identity map from
exact `ServerLevel` instances to level runtimes. Each level runtime owns one
occurrence tracker, its bound mutation observer, and identity-keyed
`ServerPlayer` ownership. A player/chunk residency uses ordinary `ChunkPos`
value identity only inside that exact server/level/player scope.

A new residency is `OPEN_PROTECTED` and owns exactly one
`MinecraftResidencySubjectBinder` plus one separate
`RepresentationDisclosureLifecycle`. Production tracking integration begins it
at the tracking-view entry difference before vanilla marks the chunk pending,
and ends it at the exit difference before vanilla drops the chunk. Lookup never
creates a missing residency, and a real exit followed by re-entry creates fresh
protected state.

Chunk invalidation changes every affected continuing residency to
`VISIBLE_ONLY`. It first prevents protected access, closes binders, releases
their tracker interests, and discards disclosure lifecycles. Visible-only is a
permanent authorization fact for that actual residency; only tracking exit and
a later entry can create another protected residency. It does not claim or
perform authoritative output.

Level failure similarly removes protected capability and retains visible-only
tombstones for later exact exits. Binder cleanup failure is distinct:
`CLEANUP_FAILED` retains a non-usable diagnostic reference and the single cleanup
attempt count. Exact exit still removes the tracking residency from normal
lookup, while the level retains the failure diagnostic. Failed-level and root
shutdown never retry an uncertain binder release and retain failed-child
diagnostics. Root and level shutdown are child-first:
residencies and binders, then mutation observer, then level/root ownership.
Public lifecycle mutations require `MinecraftServer.isSameThread()`.

### Inactive MinecraftServer runtime attachment

A storage-only `MinecraftServerMixin` implements
`MinecraftRepresentationRuntimeAccess`. Each exact server instance owns one
private final `MinecraftRepresentationRuntimeAttachment`; the Mixin injects no
Minecraft method hooks and performs no lifecycle work. A fresh holder is
`INACTIVE` with no root, so loading the Mixin does not activate V2.

The holder has one-way `INACTIVE`, `STARTING`, `ACTIVE`, `STOPPING`, `FAILED`,
and `STOPPED` states. An attached root is validated by exact server identity.
Only `ACTIVE` snapshots expose an operational root. Other live-root states are
diagnostic only, and `STOPPED` removes the live root without closing it. Root
cleanup is driven by `MinecraftServerRepresentationLifecycleCoordinator`.

The coordinator attaches one root at `SERVER_STARTING`, registers exact
`ServerLevel` references from Fabric LOAD callbacks, and compares an
identity-preserving registered-level snapshot with `MinecraftServer.getAllLevels()`
before the `STARTING` to `ACTIVE` gate. Missing or duplicate ownership fails the
attachment permanently without replacing its diagnostic root. ACTIVE dynamic
LOAD and UNLOAD use the same root ownership; shutdown UNLOAD never repeats
root-level cleanup.

`SERVER_STOPPING` moves healthy ownership to `STOPPING` before invoking
child-first root cleanup. Failed ownership is never reactivated, and remaining
registered levels prove whether safe cleanup is still outstanding. The live
diagnostic root remains attached until `SERVER_STOPPED`, which logs terminal
failures and transitions to `STOPPED`, removing that live reference.

Attachment `ACTIVE` means only that representation ownership infrastructure is
structurally available. Under V2 authority, the tracking hook creates and ends
production residencies, and the mutation hook supplies eligible writes.
Under V2 authority, pre-send baseline acquisition owns production watch acquisition. There is
still no V2 serialization, block-update output, or client-visible V2 behavior.
V1 remains the sole client-visible authority.

## Production Tracking Membership

`ChunkMapTrackingMixin` is the sole production caller of
`MinecraftRepresentationTrackingAdapter` membership callbacks. Its one MixinExtras `@WrapOperation`
targets the static `ChunkTrackingView.difference(ChunkTrackingView,
ChunkTrackingView, Consumer, Consumer)` invocation inside
`ChunkMap.applyChunkTrackingView(ServerPlayer, ChunkTrackingView)`. It uses the
exact descriptor, `require = 1`, and `allow = 1`, without ordinal, local capture,
synthetic method selectors, or `expect`. The installed MixinExtras 0.5.4 uses
Mixin's minimum/maximum injection checks; `expect` instead depends on debug
injector validation and is not used as a production guarantee.

The wrapper calls the supplied `Operation` once with the original views and
two wrapped original consumers. Each callback passes the exact `ChunkMap.level`,
exact enclosing `ServerPlayer`, and exact supplied `ChunkPos` to the adapter
before invoking the corresponding original consumer once. Vanilla difference
processing retains its own callback sequence, including interleaved additions
and removals. Every normal adapter result continues vanilla tracking.

The adapter retains no state and never invokes Minecraft consumers. There is
no tracking hook in `PlayerChunkSender`, readiness/requeue paths, or
`updateChunkTracking`. A later ready chunk or a full resend during continuing
membership therefore preserves its existing residency and disclosure lifecycle.
Defensive exact-player removal cleanup is described below.

Its lifecycle-only result is `ACCEPTED`, `INACTIVE`, or `OWNERSHIP_REVOKED`.
None authorizes output. Only attachment `INACTIVE` means deliberately inactive;
`STARTING` tracking is an ordering failure. `STOPPING`, `FAILED`, and `STOPPED`
never admit entries. ACTIVE operations independently validate the exact root,
registered level runtime, player/level relationship, and resulting health.
An ACTIVE missing residency or duplicate entry is a failure, not an idempotent
success or an opportunity to construct replacement history.

Lifecycle uncertainty revokes the attachment first, then fails its existing
trustworthy root only if that root is still ACTIVE. The package-private failure
transition is shared with the lifecycle coordinator. Root failure propagates
to its levels through existing APIs; existing FAILED/CLOSED states and failed
cleanup diagnostics are preserved. Attachment ACTIVE alone does not establish
root or level health. No root/residency APIs or attachment mutation visibility
are expanded.

Removal during STOPPING/FAILED uses retained ownership for teardown only:
lookup the supplied exact old level and exact player/chunk, end it once if
present, and tolerate absence after prior cleanup. It may clean the supplied
old level after the player has moved; it never follows the player to another
level. FAILED ownership remains failed, and cleanup failure during STOPPING
escalates to FAILED. STOPPED has no live root and performs no work.

The adapter never manufactures VISIBLE_ONLY residency history for a missing
lookup. Existing root/level failure may make real continuing residencies
VISIBLE_ONLY, or retain CLEANUP_FAILED diagnostics, through their established
state machines. Those residencies cannot recover protected state.

Both operations derive the server from the supplied level and require its
server thread before attachment or ownership-map access. Null inputs, missing
server/accessor/attachment, and wrong-thread execution propagate as contract
failures; a broken accessor supplying another server's root also propagates
without mutating that foreign ownership. There is no scheduling, locking, or
asynchronous recovery. Recoverable ownership failures return OWNERSHIP_REVOKED
after capability revocation.

### Original Minecraft consumer failure

`Consumer.accept` declares no checked exceptions. Only the original consumer
call is caught for `RuntimeException`, after the adapter membership operation
has returned normally. Adapter contract exceptions are never reported as
consumer failures and prevent that original consumer from running.

`onMinecraftTrackingConsumerFailure(ServerLevel, RuntimeException)` reports
uncertain vanilla membership to the adapter. The failure concerns the entire
trustworthy server ownership scope, so it requires neither transition kind nor
player/chunk lookup. It uses the supplied level's server, diagnostic attachment
snapshot, and existing shared `MinecraftRepresentationRuntimeFailure` policy.
Operational attachment access is revoked before an existing trustworthy ACTIVE
root is failed. FAILED/CLOSED diagnostics are retained, and no ownership is
replaced or reactivated.

A successful residency entry can precede a failed vanilla addition. A completed
residency exit can precede a failed vanilla removal. Earlier callbacks in the
same difference may also have completed; vanilla assigns its tracking view only
after the whole difference returns. Capability is therefore permanently revoked
rather than rolling back any residency or reconstructing vanilla membership.
Retained diagnostic residencies cannot remain trustworthy protected state.

The original Minecraft exception is rethrown unchanged and the consumer is
never retried. Runtime exceptions during reporting/cleanup are diagnostic only,
suppressed under the original exception when safe, with self-suppression
avoided. No Error or Throwable catch contains fatal failures.

### Transformation validation

Run `./gradlew trackingMixinAudit` after the tests/build. The focused audit uses
Fabric Loader's actual Knot/Mixin/MixinExtras transformer with the installed
Minecraft 26.2 jar and the production common Mixin configuration. It loads the
transformed ChunkMap, MinecraftServer, PlayerChunkSender, and chunk packet-data
classes without starting a world or network listener, then checks exported
bytecode for one wrapper call, one supplied Operation call, the retained exact
static difference invocation, the server attachment, and both existing V1 hooks.

Fresh JVMs also transform isolated Minecraft jar copies whose exact difference
invocation is absent or duplicated. They must fail the production injector's
`require = 1` and `allow = 1` checks with debug injector counting disabled.
Only build-directory fixtures are altered; dependency jars and production
selectors are unchanged. Logs and exported classes remain under
`build/tracking-mixin-audit`. This proves transformation and bytecode wiring;
it is not an end-to-end gameplay or packet-delivery test.

Production membership now creates and ends residencies, with the defensive
removal safety net below. Those residencies still have no V2 output caller.
Mutation observation is now wired; V2 serialization and V2 block updates remain
unwired.
V1 remains the sole client-visible authority.

## Defensive Exact-Player Removal

`ServerLevelPlayerRemovalMixin` is the sole production caller of the tracking
adapter's `removePlayerWithCleanup`. It wraps the single invocation of
`ServerPlayer.remove(Entity.RemovalReason)` inside the exact descriptor of
`ServerLevel.removePlayerImmediately(ServerPlayer, Entity.RemovalReason)`.
The semantic `@WrapOperation` uses `require = 1` and `allow = 1`; no synthetic
method selector, ordinal, or local capture participates. The Mixin forwards the
exact old `ServerLevel`, exact removal receiver, and one original operation.
Infrastructure owns finally-style ordering and cleanup/failure policy.

Installed Minecraft 26.2 calls `ServerPlayer.remove` and then returns from this
boundary. Normal entity tracking teardown calls `ServerChunkCache.removeEntity`
and the ChunkMap tracking-view transition to EMPTY where applicable. Its
removed consumers therefore get their normal opportunity to end residencies
before defensive cleanup. The safety net never retries vanilla removal and is
not another membership source.

`onPlayerRemoved` resolves the exact server attachment and diagnostic root,
then uses the existing exact level runtime's `closeAllForPlayerIncarnation`.
It deliberately does not validate the player's current level or use UUID,
connection, profile, dimension-key, or player-list lookup. ACTIVE cleanup checks
resulting root, level, and attachment health. Missing individual residencies
are expected; missing ACTIVE level ownership is an invariant failure.

FAILED ownership remains available for teardown only. A failed root or level
cannot regain operational access, and cleanup failures use the existing shared
failure transition. Detached failed children have already closed their residency
maps; their retained diagnostics are neither traversed nor retried. Root-wide
player cleanup is unnecessary here and would broaden the old-level boundary.
STOPPING may already have closed and detached all levels, which is harmless.
STOPPED has no live root. Repetition over empty ownership creates nothing and
never retries an uncertain binder release; CLEANUP_FAILED diagnostics retain
their original single attempt.

Ordinary teleport calls old-level removal before `setServerLevel` and
`addDuringTeleport`. Respawn removes the old player before constructing its
replacement. Tests also keep destination residency present for the same player
object while cleaning the old level, and keep a same-UUID replacement alive
while removing the old object. Disconnect, respawn, and dimension-exit
leftovers cannot remain operational solely because normal chunk teardown was
incomplete. No additional Fabric player lifecycle callbacks are registered.

The original operation executes exactly once. Cleanup executes in `finally`
after both normal and exceptional exits. A vanilla RuntimeException is rethrown
unchanged when cleanup succeeds; a recoverable cleanup RuntimeException is
suppressed beneath it with self-suppression avoided. Without a vanilla
RuntimeException, cleanup contract failures propagate. Vanilla Error is not
caught or converted; ordinary finally propagation applies, without a special
original-error preservation policy. As in Commit 2, a fatal Error from cleanup is not contained
or suppressed and can supersede an in-flight exception. This is teardown, not
rollback or evidence that vanilla removal completed.

Focused validation is `./gradlew playerRemovalMixinAudit`, using the installed
Minecraft jar and actual Fabric/MixinExtras transformation. It checks the one
wrapper, one infrastructure delegation, and retained original invocation.
JUnit also checks the installed removal/teleport/respawn bytecode and focused
cleanup behavior. This does not claim end-to-end gameplay validation. The
Commit 2 missing/duplicate fixture matrix is unchanged and need not be rerun
for this separate hook.

Authoritative mutation observation is now production-wired as described below.
Production baseline inventory binding is connected at pre-send. Current-binding
preparation and disclosure-before-output coordination remain prerequisites to
any V2 serialization/output phase, including immediate binding freshness validation. These remaining integrations require separate approval;
V1 remains the sole client-visible authority.

## Production Authoritative Block Mutation

`LevelChunkMutationMixin` adds exactly one mutation input. Its MixinExtras
`@WrapOperation` targets `LevelChunk.setBlockState` with descriptor
`(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Lnet/minecraft/world/level/block/state/BlockState;`.
The exact wrapped invocation is
`LevelChunkSection.setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/world/level/block/state/BlockState;`.
Installed Minecraft 26.2 has one such invocation. `require = 1, allow = 1`
enforce its cardinality without ordinal filtering or debug injection counting.

The Mixin forwards the exact enclosing chunk, absolute position, requested
state, and a supplier containing only the original receiver/arguments.
`MinecraftRepresentationMutationCoordinator.observeSectionWrite` captures an
immutable absolute `BlockPos` and the candidate's exact level before invoking
that supplier once. It uses the exact returned old state, never a world reread
or outer-method result. After successful return it validates live eligibility
and synchronously delegates to `onAuthoritativeBlockTransition`. The existing
observer owns canonical same-state/no-op classification and lazy watch lookup.
Only then does the wrapper return to vanilla heightmap/removal/placement work.
An outer old → sponge transition therefore precedes the callback-driven nested
sponge → wet sponge transition. There is no batching, deferral, or suppression.

One shared admission primitive serves both completed writes and uncertain
attempts. The captured level must be a `ServerLevel`; its server must be on its
authoritative thread before any lookup. The candidate must still belong to that
exact level, have valid chunk coordinates containing the immutable absolute
position, and be identical to
`level.getChunkSource().getChunkNow(chunkX, chunkZ)`. Finally,
`candidate.getFullStatus().isOrAfter(FullChunkStatus.FULL)` must hold. This uses
no loading lookup, dimension resolution, player scan, or ticket constants.
Off-thread calls are contract failures, not ordinary ineligibility.

Detached, generation-only, replaced, unavailable, inaccessible, or otherwise
ineligible candidates produce no live occurrence transition or poisoning, even
when their section attempt throws. They cannot poison another current chunk
at those coordinates. Writable `ImposterProtoChunk` delegates to its wrapped
candidate, which faces the identical check; non-writable wrappers never reach
the section boundary. No wrapper-class policy enters the occurrence domain.
FULL availability loss remains the independent authority for continuity
revocation; this hook never calls its coordinator, changes membership, creates
an epoch, or reopens VISIBLE_ONLY residencies.

The installed section path is not exception-atomic: `PalettedContainer` writes
through `BitStorage.getAndSet` before `Palette.valueFor` resolves the old state,
and section block/fluid bookkeeping occurs afterward. A recoverable exception
may therefore follow physical mutation without a completed section return.
The coordinator reports no fabricated transition. Only an eligible exact live
FULL candidate enters existing chunk invalidation/poisoning, with existing
broader ownership failure if containment is untrustworthy. No ownership is
replaced. The original vanilla RuntimeException remains primary; recoverable
containment/contract diagnostics are attached or reported through existing
failure policy, with self-suppression avoided. Admission failure cannot prove
a scope to poison: it propagates after successful vanilla return, or is
suppressed beneath an existing vanilla exception. Fatal Errors escape.
Minecraft writes are never retried or rolled back.

After successful vanilla return, recoverably contained observation failure
permits remaining vanilla behavior. Existing coordinator outcomes and contract
failures remain unchanged. The Mixin owns no recovery, classification,
occurrence, binding, disclosure, or poisoning policy.

`./gradlew mutationMixinAudit` uses installed Minecraft 26.2, Fabric Loader
0.19.3, Fabric API 0.149.2+26.2, MixinExtras 0.5.4, and Fabric Sponge Mixin
0.17.3+mixin.0.8.7. It checks the retained original bridge, argument forwarding,
wrapper-before-callback ordering, and all existing availability/tracking/removal,
server attachment, and V1 serialization Mixins. It also executes the transformed
wrapper with controlled inputs and real representation ownership. Isolated
missing/duplicate target jars must fail hard. No world or network listener is
started; these checks do not claim end-to-end gameplay validation.

Production membership still acquires no candidate interests, so unwatched
mutations remain UNWATCHED and create no global ledger. Fresh membership/binding
must establish a baseline from then-current eligible authoritative state.
Pre-send baseline acquisition now establishes residency subjects. Before any
V2 output integration, current-binding preparation and output coordination must
validate healthy ownership, current live eligibility, and immediate binding
freshness, apply disclosure lifecycle approval, and commit visibility before
output. This mutation integration authorizes no output path; V1 remains the
sole client-visible authority.

## Complete Residency Baselines Without Output Authority

`MinecraftResidencyBaselineCoordinator.ensureBaseline(ServerLevel, ServerPlayer,
MinecraftRepresentationResidency, LevelChunk)` establishes historical baseline
coverage for an **already-existing** exact residency. The three-argument overload
`ensureBaseline(ServerLevel, ServerPlayer, LevelChunk)` resolves that existing
residency inside the same guarded admission/acquisition path; the four-argument
API additionally requires expected-residency identity. The sole production caller
is the pre-send wrapper described below. V1 remains the sole client-visible authority.

Admission obtains the server from the supplied level and requires its server
thread before ownership lookup. It resolves the existing attachment, operational
root, exact active level runtime and healthy mutation observer; validates the
exact player/level/server relationship; and requires exact residency identity.
The residency must be OPEN_PROTECTED with its usable binder. The candidate must
have the residency's coordinates and exact level identity, satisfy non-loading
`getChunkNow(x, z) == candidate`, and be at least `FullChunkStatus.FULL`.
Foreign ownership and missing/inconsistent expected residency are contract or
ownership failures, not readiness misses. A detached, replaced, or not-yet-FULL
candidate before acquisition returns NOT_READY without scans, interests,
poisoning, or new ownership; a later call may retry.

The complete chunk/level vertical layout is checked before inventory: aligned
build bounds, section count and array length, non-null slots, absolute section
Y and Minecraft index round-trips, build-height inclusion, and exact section
slot association. Every section is inventoried using the existing 4,096-position
read, including apparently empty sections. Immutable protected candidates pass
through the existing absolute-position preflight, occurrence acquisition, local
subject binding, and binder-owned positions. Zero-candidate sections succeed;
a wholly unprotected chunk may publish completeness without acquiring interests.
Malformed layout is never repaired by mutating Minecraft.

`MinecraftRepresentationResidency.baselineComplete()` starts false. OPEN_PROTECTED
alone does not establish coverage. Earlier successful section batches may be
visible internally during the synchronous attempt, but completeness stays false.
After all sections succeed, the coordinator independently rechecks operational
ownership, current exact residency and protected components, live FULL candidate,
vertical layout/section association, owned watch continuity, and every resulting
binding snapshot. It checks ownership again after freshness queries, then delegates
to the level owner's guarded publication operation. The owner verifies current
residency and component identity; the residency exposes no public setter. A stale
ProtectedState wrapper cannot publish. A transient residency-owned attempt guard
prevents nested baseline acquisition, including through another coordinator
instance; it is cleared at attempt completion or protected-state disposal.

Publication occurs once. Repeated successful calls return ALREADY_COMPLETE without
scanning or reacquiring. Protected-state disposal clears completeness. VISIBLE_ONLY,
CLEANUP_FAILED, and CLOSED cannot reopen; FULL restoration cannot establish a new
baseline in a continuing poisoned residency. Genuine tracking exit and entry
creates a new, incomplete residency that may establish fresh coverage.
Completeness is historical coverage only: later mutation, binding, candidate,
ownership, observation and output validation remain mandatory. No numeric or
LevelChunk-identity epoch, cross-residency scan cache, or recovery queue exists.

### Defensive acquisition exception safety

The binder reserves a section-attempt acquisition journal before acquiring. Known
successful acquisitions are recorded without a subsequent allocation, and unwind
on recoverable validation, subject construction, staging, or result-construction
failure. Previously committed bindings remain intact. Complete result construction
and staging precede publication through non-throwing owned-reference assignments.
This is section-local exception safety, not a whole-chunk transaction framework.

The tracker change is limited to constructing a successful acquisition snapshot
before publishing the first watch or incrementing a shared interest. Healthy
occurrence identity and reference counting are unchanged: same mapped protected
identity preserves the token, identity replacement and A → air → A produce fresh
occurrences, and invalidated watches remain invalidated.

An acquisition that throws has an ambiguous outcome at the binder boundary even
with the tracker ordering improvement. It is never blindly released. The binder
becomes FAILED and retains the ambiguous position for diagnostics; earlier known
acquisitions still unwind. Failed releases likewise make accounting untrustworthy,
retain diagnostic positions, and are never retried by close. Existing committed
interests receive their normal single cleanup attempt. Fatal Errors escape broad
recoverable handling. Injected/mock failures in tests demonstrate defensive
properties; they are not evidence of ordinary vanilla acquisition failures.

### Containment scopes

- A demonstrably local read-only setup failure, with healthy exact ownership,
  unchanged live layout, trustworthy owned continuity/accounting, and current
  earlier snapshots, uses the level owner's exact-residency containment primitive.
  It terminally makes that residency VISIBLE_ONLY and releases its interests.
  Another healthy residency's token, interest, local subject, and disclosure state
  remain valid.
- Occurrence mismatch/invalidation, layout drift, or loss of authoritative FULL
  continuity uses existing exact chunk invalidation/poisoning. It is never treated
  as local setup failure. Existing policy is preserved: if binding already marked
  a binder FAILED, its cleanup remains failed and chunk containment escalates.
- Ambiguous accounting, missing owned watches, failed cleanup, changed protected
  components, or unusable ownership use existing attachment-first broader failure
  and retained cleanup diagnostics. Ownership is never reconstructed or reopened.
- Genuine residency removal during an attempt returns RESIDENCY_ENDED after
  verifying healthy ownership and terminal old-residency cleanup; a replacement
  residency receives no publication from the old attempt.

The contract remains synchronous and server-thread-only. Inventory/protection
collaborators are read-only: no yielding, task pumping, world mutation callbacks,
loading, scheduling, or output. Final checks reject observed adversarial ownership,
availability, and association drift; they do not prove arbitrary reentrant world
mutation safe. Independent per-residency scans share occurrence tokens through
the level tracker while retaining separate interests, subjects, and disclosure.

The baseline is now production-connected at pre-send readiness, as described
below. Inactive current-binding preparation is now implemented without a production
caller, as described below. All ADR 0011 disclosure, dynamic correction, exclusive
authority, and activation gates remain prerequisites to hiding even one
client-visible block. Baseline completeness grants no disclosure/output authority.


## Production Pre-Send Baseline Opportunity

`PlayerChunkSenderBaselineMixin` uses MixinExtras `@WrapOperation` at the single
static invocation of:

```text
PlayerChunkSender.sendChunk(Lnet/minecraft/server/network/ServerGamePacketListenerImpl;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/LevelChunk;)V
```

inside `sendNextChunks(Lnet/minecraft/server/level/ServerPlayer;)V`. It specifies
`require = 1`, `allow = 1`, with no ordinal or `@Local`. The enclosing method's
player argument is forwarded directly; connection, level, and chunk are the
original invocation arguments. Ordering is baseline coordination, then
`original.call(connection, level, chunk)` exactly once. There is no conditional
send policy or Mixin catch. Every normal result continues vanilla, including
COMPLETE, ALREADY_COMPLETE, NOT_READY, VISIBLE_ONLY, and OWNERSHIP_REVOKED.
Existing escaping contract failures propagate; fatal Errors remain fatal.
Baseline unavailable does not mean vanilla chunk unavailable.

Installed Minecraft 26.2 runs this path through `MinecraftServer.runServer` ->
`processPacketsAndTick` -> `tickServer` -> `tickChildren` -> `sendNextChunks` on
the server execution thread. The coordinator independently retains its own
`isSameThread()` guard before ownership lookup. No scheduling or task pumping
is introduced. The vanilla batch-start packet already precedes the wrapped
invocation; baseline coordination precedes the chunk packet's construction.

Initial tracking's `ChunkMap.markChunkPendingToSend(ServerPlayer, ChunkPos)` may
find no send-ready chunk. Membership already exists. Later
`onChunkReadyToSend(ChunkHolder, LevelChunk)` consults the existing tracking view
and queues the chunk through the existing sender. `sendNextChunks` selects the
ready chunk and offers the same residency a baseline. No tracking callback,
readiness queue, loading lookup, player scan, or dimension lookup is added.
Resend keeps membership, subjects, and disclosure state; successful baseline
publication is idempotent with no repeat acquisition. A terminal VISIBLE_ONLY
residency cannot reacquire after FULL restoration.

V1 `PlayerChunkSenderMixin` remains separate and unchanged. Its context HEAD and
RETURN injections are inside `sendChunk`, so baseline coordination precedes V1
context establishment; packet construction and normal context cleanup keep their
existing ordering. No priority dependency between these responsibilities exists.
Installed Fabric's attachment API also wraps the same invocation. Its operation
call precedes its attachment-sync work, so either nesting order preserves the
baseline-before-chunk-packet boundary. No priority override is required.

`./gradlew baselineMixinAudit` runs actual Fabric transformations and controlled
execution with real ownership and mocked Minecraft collaborators. It verifies
the exact installed target/cardinality, composed operation bridges and argument
forwarding, baseline-before-packet ordering, delayed readiness and resend, and
existing V1 context/section serialization, tracking, availability, removal, and
mutation Mixins. Zero/extra invocation fixtures fail on this wrapper's own
minimum/maximum bounds. For the zero-target fixture only, an isolated copy of
Fabric's competing attachment Mixin relaxes its minimum to zero so it cannot
mask this wrapper's failure; installed dependencies and the positive audit are
untouched. Fixture jars and logs stay under build/ and are not committed.

Installed versions: Minecraft 26.2, Fabric Loader 0.19.3, Fabric API
0.149.2+26.2, MixinExtras 0.5.4, Fabric Sponge Mixin 0.17.3+mixin.0.8.7.
These tests do not claim live-server/client gameplay validation or a measured
scan-performance bound. Each first baseline still scans every section for each
residency synchronously. No packet data, disclosure, observation, replacement,
dynamic correction, V1 behavior, or representation authority is changed.


## Inactive Current-Binding Representation Preparation

`MinecraftCurrentBindingRepresentationPreparer` is a disconnected infrastructure
coordinator. Its API is:

```java
Optional<PreparedRepresentation> prepare(
        ServerLevel level,
        ServerPlayer player,
        MinecraftRepresentationResidency expectedResidency,
        LevelChunk candidate,
        MinecraftResidencySubjectBinder.BoundCandidate binding)
```

It accepts an already-established binding. It never discovers bindings by position,
rebinds, acquires interests, or invokes baseline acquisition. The baseline flag is
historical coverage; both initial and final current-binding checks are mandatory.
A present result is ephemeral operation-local evidence, not output authorization,
durable freshness, delivery evidence, or commitment. The nested
`public static final class PreparedRepresentation` has private construction and
read-only accessors for exactly:

- `BlockState representationState`: the exact concrete state resolved from this
  invocation's lifecycle-approved representation.
- `boolean exposesAuthoritativeState`: whether that representation is the exact
  authoritative concrete state covered by this invocation's final freshness proof.
  It describes possible exposure if that exact state is used, not output having occurred.

A synchronous delivery consumer must recompute preparation for every attempt and
must not retain a result for queued/asynchronous reuse. The result does not replace
BoundCandidate or delivery-time ownership, listener-association, and connection-admission
checks. Empty represents ordinary stale/unavailable work only. Disconnected position
delivery consumes this public API. The disconnected section composer consumes the
package-private `prepareSectionRepresentation` seam, which retains the approved
replacement result through the same preparation implementation. No production entry
point, including the existing pre-send hook, invokes either preparation API.

### Ordering and read boundaries

The preparer requires the authoritative server thread before attachment lookup.
Admission validates exact operational root/level/player/residency ownership, a
healthy mutation observer, OPEN_PROTECTED and usable protected components, complete
baseline, and exact non-loading live FULL candidate. It validates the supplied
local/absolute coordinates and the relevant section slot against level/chunk height
and section-index mappings, including negative Y. It reads current concrete state,
maps identity, and establishes binder continuity/currentness before interpreting
an identity disagreement. Legitimate observed mutation makes old work stale; only
an otherwise-current supplied occurrence disagreeing with Minecraft demonstrates
lost continuity. Same-identity property changes do not invalidate occurrence tokens.

Existing camera/path collection and observation evaluation feed
`RevealCoordinationService`, with accepted section terrain provided by
`MinecraftSectionReplacementCandidateSource` and `ReplacementContextMapper`.
ADR 0008/0009 semantics are unchanged: unknown paths conservatively observe the
target. Replacement remains deterministic section-terrain selection, without a
dimension-specific policy; unavailable accepted terrain keeps authoritative state.
The residency lifecycle's non-mutating `approve` enforces committed monotonic
visibility. The existing block resolver reads from the validated chunk and maps the
approved representation. Neither visible nor hidden calculation commits disclosure.

Before returning, the preparer rechecks operational ownership and observer, exact
residency and protected components, baseline, usable binder, live FULL candidate,
section association, mapped identity, concrete authoritative state, and supplied
binding freshness. Checks following collaborator queries prevent use of revoked
ownership through captured components. A concrete state change during the attempt
rejects the result even when its occurrence token remains current.

Only after every final check succeeds, and only when concrete resolution is present,
the preparer constructs the result and classifies exposure with
`representationState == authoritativeState`, using the already-read authoritative
state covered by that proof. Minecraft 26.2 canonical state identity includes all
properties; `StateHolder.equals` is also reference equality. Equal block type or
protected identity with different concrete properties is insufficient. No registry
ID comparison, additional mutable Minecraft-state read, or callback is introduced.
Even an empty resolver result must traverse the existing final checks before return,
so it cannot mask structural failures.

Classification describes the actual approved concrete state, not the desired or
approved decision enum. A genuine distinct replacement reports false. Visible
representation, including approval for an already committed subject, reports true;
a replacement path resolving to the exact authoritative state also reports true.
A property mutation before preparation uses the new current authoritative state;
a concrete-state drift during the attempt is still rejected by final revalidation.
Neither field extends that proof beyond the synchronous, non-reentrant operation.

### Failure scopes

Incomplete baseline, stale supplied binding under trustworthy continuity, genuine
residency termination, and terminal VISIBLE_ONLY return empty. A candidate already
detached/replaced/not FULL at admission returns empty without poisoning another
current chunk. INACTIVE/STOPPED attachment has no preparation opportunity.

Missing or foreign expected ownership, unusable components, missing owned watches,
and accounting inconsistency are structural failures, never empty results. Known
ownership/accounting failures use the existing attachment-first failure transition
and throw. Foreign-server accessors and malformed caller coordinates propagate
contract errors without traversing foreign ownership. Malformed section association
also propagates a structural error. An invalidated watch or an authoritative
identity mismatch against a still-current binding uses existing chunk-wide
invalidation/poisoning and throws; failed containment escalates through existing
ownership failure. Unaccounted chunk/FULL/section drift after admission likewise
cannot be treated as a fresh admission miss. A normally observed FULL-loss callback
has already terminally contained the residency, so old preparation simply stops.

No baseline-specific local containment primitive is reused or generalized.
`RevealCoordinationService` retains its own conservative policy-dependency
RuntimeException handling. Other collaborator failures propagate rather than being
blanket-converted to empty or visibility. The only new RuntimeException catch
surrounds chunk containment itself to escalate failed containment. Fatal Errors
propagate throughout.

### Inactivity and remaining boundaries

All work is synchronous and collaborators must be read-only and non-reentrant:
no world mutation, loading, yielding, task pumping, scheduling, or output. Final
checks reject observed drift; occurrence tokens are not versions of concrete
properties, camera state, or surrounding geometry and do not prove arbitrary
reentrant mutation safe. No locks, epochs, caches, or retained preparation results
are introduced. Continuity diagnosis uses the existing binder-owned-watch query;
this inactive slice claims no production performance bound.

`MinecraftSectionRepresentationWriter.prepare` and `append` are never called.
No section copy, palette/container mutation, serialization, packet construction,
buffer write, send, reveal delivery, ordinary-update accounting, or correction
obligation is performed. V1 remains the sole client-visible authority.

Focused preparer tests cover decision composition, real observation collection,
monotonic approval without commitment, stale/ended occurrences, property changes,
multiple players, readiness and structural failures, final drift, fatal errors,
concrete exposure classification after approval, empty-resolution final checks,
and prohibited side effects. Existing runtime/domain/adapter suites remain the
underlying policy and ownership evidence. No new transformation audit is required
for this component because no Mixin or production caller changes.

## Inactive Disclosure-Safe Position Delivery

`MinecraftCurrentBindingRepresentationDelivery` has zero production callers. Its API is:

```java
public boolean deliver(ServerLevel level, ServerPlayer player,
        MinecraftRepresentationResidency expectedResidency, LevelChunk candidate,
        MinecraftResidencySubjectBinder.BoundCandidate binding)
```

Each attempt validates arguments and the authoritative server thread, captures the
exact player listener, and checks disconnect, reciprocal association, and
`isAcceptingMessages()`. It synchronously invokes preparation with all five exact
inputs. Empty preparation returns false. A present result requires the exact supplied
residency's protected components and disclosure lifecycle; unexpected absence is
structural. Delivery then rechecks disconnect, the captured listener association,
and admission before privately constructing `ClientboundBlockUpdatePacket` using
`binding.authoritativePosition()` and `prepared.representationState()`.

The explicit packet constructor only retains those immutable values. Delivery uses
only `prepared.exposesAuthoritativeState()` to decide whether to invoke the retained
lifecycle's `commitVisibility(binding.subject())`, immediately followed by the
captured listener's `send(packet)`. There is no exposure recomputation, state comparison,
mutable-world reread, yield, task pumping, loading, scheduler, arbitrary callback,
or retained prepared result between preparation and handoff. Evidence is local to
this uninterrupted synchronous attempt, not authorization or durable freshness.

A genuine hidden replacement does not commit. Authoritative exposure, including an
already committed subject or a replacement concretely equal to current state, commits
before send entry. Commitment failure prevents send. Once committed, send failure,
possible enqueue before throwing, or a racing disconnect never rolls commitment back.
No success callback controls disclosure. Exceptions, vanilla send wrappers, and fatal
Errors propagate without a new catch. A disconnected player or non-accepting listener
returns false before new commitment; missing, foreign, or replaced association while
otherwise admitted is structural, not an ordinary false result.

`true` means only that the synchronous handoff call returned normally. It proves no
network transmission, receipt, client application, rendering, or acknowledgment.
Tests probe the real disclosure lifecycle at send entry, capture exact packet values
and recipient isolation, and simulate send failure and record-then-throw uncertainty.
Source and rebuilt-bytecode audits verify private construction before conditional
commitment and the sole exact-recipient send; no constructor-failure seam is added.

V1 remains sole production client-visible representation authority. No delivery
entry point, Mixin, event, section writer, or chunk-output integration is added.
Ordinary-update activation, correction servicing, terminal correction,
binding work discovery, exclusive authority, and activation remain deferred.
Disconnected section-wide exposure accounting is implemented below. A future
position-only caller must establish its binding through approved existing responsibilities; delivery adds no lookup, repair, rebinding,
baseline acquisition, or occurrence-interest acquisition capability.


## Inactive Authoritative Single-Position Update Capture

`MinecraftAuthoritativeBlockUpdateCaptureCoordinator` is stateless and recipient-independent.
Its consumers are the disconnected positional correction adapter and dormant
ordinary-update coordinator:

```java
CaptureResult capture(ServerLevel level, LevelChunk candidate, BlockPos position)
```

The sealed result is either a privately constructed `AuthoritativeBlockUpdateCapture`
or an `Unavailable` enum value: INACTIVE, STOPPED, CANDIDATE_UNAVAILABLE,
UNWATCHED_PROTECTED, or OBSERVED_CHANGE. Successful public payload is exactly
`position()`, `state()`, and `occurrenceToken()`. Exact origin level-runtime and
candidate chunk identity are privately retained, without public ownership accessors.
There is no recipient, residency, subject, binding, timestamp, epoch, or durable-validity
flag. The coordinator retains no captures or operation state.

### Read ordering and provenance

Arguments are validated before authoritative server-thread admission. Exact operational
attachment/root/level-runtime/observer ownership is established before copying the
absolute position. The candidate must be the exact non-loading `getChunkNow` result,
currently FULL, with valid containing coordinates and level/chunk section association.
The coordinator queries existing occurrence evidence, reads the concrete state from
that candidate, maps block identity, and requeries occurrence evidence. It validates
snapshot identity/token continuity before interpreting stable world disagreement.
It then revalidates ownership, live FULL candidate and exact section, rereads concrete
state, verifies occurrence consistency again, and privately constructs evidence only
if the canonical state and occurrence have remained consistent.

The new level-runtime `queryExistingOccurrence(BlockPos)` is a narrow server-thread
query requiring usable exact level/server ownership and an active observer. It exposes
only a WatchSnapshot, including explicit invalidated evidence for structural diagnosis.
It performs no mutation, repair, watch creation, binding, or interest acquisition and
exposes no tracker mutation APIs. Empty means only that no existing watch exists.

Protected state requires a trustworthy CURRENT watch matching the mapped identity
and exact stable occurrence token. UNWATCHED_PROTECTED acquires neither a watch nor
an interest and never classifies that state as unprotected. Unprotected/air can succeed
tokenless; any existing watch must consistently contain no protected identity/token.
Mapped protected identity is present if and only if successful capture has a token.
Same-identity property changes preserve occurrence identity, but concrete drift during
the capture interval rejects capture. O1 -> O2 and A -> air -> A cannot substitute
new information under an old captured token.

### Failure and lifetime boundaries

INACTIVE/STOPPED and a candidate already non-live/non-FULL at admission are ordinary
unavailability. Observed state/token changes reject this attempt. Invalidated or
inconsistent watch facts and stable tracker/world disagreement use existing chunk
invalidation/poisoning and throw; failed containment escalates through the existing
attachment-first ownership failure. Unexpected watch loss or unusable/lost ownership
is structural, never an ordinary unsuccessful result. Unaccounted chunk/FULL/section
loss after admission preserves the existing structural continuity semantics.
Contract and unexpected read/query exceptions propagate, as do fatal Errors. No new
containment primitive or broad recovery catch is introduced.

All reads must be uninterrupted, synchronous and non-reentrant. No callback, task
pumping, scheduling, chunk loading or world mutation is introduced. Repeated checks
do not make arbitrary reentrancy safe. Evidence is operation-local, with no durable
freshness after return and no support for delayed historical updates. A future audited
capture -> explicit packet construction -> recipient accounting -> handoff operation
must consume captured position/state directly. Production capture does not construct,
accept, own, serialize or send packets. A focused test constructs
`new ClientboundBlockUpdatePacket(capture.position(), capture.state())` and proves
exact retained immutable position and concrete state without the world-reading constructor.

Recipient accounting is implemented separately below. Capture itself performs no recipient
lookup, binding, rebinding, baseline/interest acquisition, policy/replacement/reveal
evaluation, disclosure commitment, output, queue or capture retention. No production caller,
Mixin, V1, writer, full-chunk path or authority switch changes. V1 remains sole
production representation authority.


## Inactive Recipient-Local Authoritative Exposure Accountant

`MinecraftAuthoritativeExposureAccountant` is stateless. Its consumers are the
disconnected positional correction adapter and dormant ordinary-update coordinator:

```java
AccountingResult accountAuthoritativeExposure(
        AuthoritativeBlockUpdateCapture capture,
        ServerPlayer player,
        MinecraftRepresentationResidency expectedResidency,
        Optional<BoundCandidate> binding)
```

The input must be successful capture evidence from the same uninterrupted synchronous
server-thread operation. The accountant consumes captured position/state/token directly;
it never rereads mutable block state to reconstruct provenance. Capture's package-scoped
`origin()` and `hasCurrentCandidate()` are the entire internal seam. The latter checks
retained candidate association using non-loading getChunkNow/FULL checks, without
exposing the candidate publicly or extending capture lifetime. No public ownership
getter, new occurrence/disclosure primitive, epoch, durable permit, or result retention
is introduced.

### Admission and outcomes

Exact origin runtime, server attachment/root, level, and active mutation observer must
remain operational. The player must belong to the captured level, the residency must
cover the captured position, and identity-based lookup must return that exact residency.
A genuine CLOSED old residency rejects before following a departed player; exit/reentry
never substitutes a fresh residency. Missing otherwise-open membership is structural.

| Result | Meaning |
| --- | --- |
| PROTECTED_VISIBILITY_COMMITTED | Exact current recipient subject committed visible, including idempotent recommitment. |
| UNPROTECTED_NO_COMMITMENT | Valid tokenless unprotected/air capture and recipient association; no subject touched. |
| TERMINAL_VISIBLE_ONLY | Exact continuing residency is terminal; protected accounting is inapplicable. No correction delivery or obligation completion is claimed. |
| Rejected.RESIDENCY_ENDED | Old residency genuinely ended. |
| Rejected.MISSING_BINDING | Protected accounting lacks a supplied binding; none is acquired. |
| Rejected.STALE_BINDING | Healthy continuity does not validate the supplied local binding. |
| Rejected.CANDIDATE_UNAVAILABLE | Retained candidate is already unavailable at accounting admission. |

Terminal classification precedes protected-component access and candidate readiness:
it states only terminal residency capability, not current authoritative output readiness.
Neither tokenless nor terminal results manufacture subjects or commit old subjects.
Independent terminal correction/recovery remains unimplemented. A protected capture
still requires an existing current watch, which may be absent after terminal disposal;
this accountant does not solve that separate recovery boundary.

### Protected commitment

OPEN_PROTECTED requires the exact usable residency-owned binder and disclosure lifecycle.
Owned-watch continuity is checked before treating missing/stale binding as ordinary work.
The supplied absolute/local position must match capture. `isCurrentBinding` validates
recipient-local subject ownership and current occurrence; only then are capture token
identity and mapped protected identity compared. Mapped identity is obtained from the
captured immutable state, never another world read.

Ownership, exact membership, protected components, continuity, and binding currentness
are checked again immediately before commitment, including ownership/component checks
after collaborator queries. Baseline completeness is not consulted: it is a hiding
prerequisite, not a prerequisite for committing an existing current binding visible.
No observation, replacement, preparation, `approve`, baseline/binding acquisition,
rebinding, or subject creation participates.

`disclosure.commitVisibility(binding.subject())` is the first normal irreversible
recipient-local effect. Normal return yields PROTECTED_VISIBILITY_COMMITTED. Exceptions
prevent a success result; an already-performed commitment is never compensated. Later
encoding/send/output failures cannot roll it back. No post-commit world reread or receipt
acknowledgment is required. Structural containment may itself revoke capability before
commitment on failing paths.

Commitment remains occurrence/subject-based. O1 -> O2 and A -> air -> A make old bindings
stale; current captures cannot commit their old subjects. Same protected identity property
changes before capture preserve token/subject, and accounting uses the exact newly
captured state. Tokens are not concrete-state versions: a capture retained across mutation,
yielding, task pumping, callbacks, scheduling, or asynchronous delay is unsupported.
Repeated checks cannot prove arbitrary reentrancy safe or repair historical evidence.

### Failure scopes and separation

Invalidated continuity or a binding still claiming currentness while contradicting
trustworthy same-operation capture uses existing chunk invalidation/poisoning and throws.
Missing owned watches, missing/unusable OPEN components, component replacement, or lost
exact ownership use existing attachment-first broader failure and throw. Cleanup failure
escalates through that same policy. Only containment and null protected-component invariant
handling have narrow RuntimeException handling; unexpected query/collaborator exceptions
and fatal Errors propagate. Baseline-specific local containment is never repurposed.
Unaccounted candidate drift after admission is structural; already-completed normal
terminal containment instead returns the terminal classification.

Accounting results are immediate operation-local facts, not reusable output permissions.
Future output must still own exact connection admission and consume the captured values
without breaking the synchronous lifetime. Prepared-position delivery remains separate:
its own preparer evidence decides whether selected concrete representation exposes the
subject, including replacements equal to authoritative state. An explicitly authoritative
accounting call needs no exposure flag and must not be used for a distinct hidden replacement.

Focused tests cover recipient isolation, no baseline requirement, tokenless and terminal
paths, exact associations, stale occurrences, property changes, structural contradictions,
revocation during queries, failure propagation, and no world reconstruction/acquisition.
Compiled-reference tests permit the positional and dormant ordinary-update accountant consumers, enforce forbidden-operation
absence, and the accountant plus existing disconnected delivery as the only main-source
commitVisibility callers. No packet, writer, Mixin, V1, or existing delivery path changes.
V1 remains the sole client-visible authority. Dynamic recovery, production accounting
integration, and all other ADR 0011 activation gates remain separate work.


## Disconnected Residency-Owned Correction Obligations

Each `MinecraftRepresentationResidency` exposes immutable correction-scope snapshots,
independent of its protected binder, disclosure lifecycle and baseline. Scope is
`NONE`, `POSITIONS`, `WHOLE_CHUNK`, or `ENDED`. Positional scope contains copied,
immutable absolute block positions in that residency's chunk; it retains no block
state, capture, occurrence token, subject, binding or output authorization.

`MinecraftServerLevelRepresentationRuntime.requireCorrection(player, expected, position)`
and `requireWholeChunkCorrection(player, expected)` require the server thread and
exact current level/player/residency ownership. They acquire no protected state and
have no active production callers. The dormant ordinary-update coordinator uses only
positional latching on failure; the dormant chunk coordinator uses whole-chunk latching
on construction/handoff failure. Duplicate pending latching is idempotent; latching only
expands scope. Whole-chunk promotion dominates positions and cannot demote to them. Later
occlusion, disclosure decisions and baseline changes cannot erase latched scope.
Returned immutable snapshots describe scope only, never current output authority.

The existing `makeVisibleOnly()` lifecycle boundary promotes to a conservative
whole-chunk authoritative refresh before protected disposal. This also covers
continuing residencies with no previously recorded positional work. Existing
containment callers retain their failure semantics; no new event hook is added.
Protected components remain disposable, FULL regain never reopens the residency,
and `VISIBLE_ONLY` does not mean correction has been delivered.

If cleanup fails while membership continues, the whole-chunk requirement survives
under the existing failed-ownership semantics. It does not authorize recovery through
failed ownership. Genuine exit/shutdown changes correction scope to `ENDED` before
cleanup, including when `CLEANUP_FAILED` diagnostics remain. Uncertain binder releases
are not retried. A genuine new residency starts independently at `NONE`; old references
cannot latch work for it. Existing failed-binder diagnostic retention is unchanged.

Terminal promotion and exit publish preallocated scope values before protected cleanup.
Failures propagate without claiming successful latching or rolling back existing debt.
Disclosure commitment remains a separate irreversible accounting operation.

## Disconnected Correction Attempt and Service Core

### Exact progress ownership

The residency owns pending scope, at most one active opaque `CorrectionAttempt`, and
an earliest timing summary for the outstanding episode. Public scope snapshots describe
`pending union claimed`; claiming does not make debt disappear. Snapshots are historical
and never authorize completion. Materializing a positional snapshot costs its full set
size; service selection uses constant-size summaries and bounded claims instead.

| Operation | Result |
| --- | --- |
| Latch position | Copy absolute position into pending; duplicate pending positions are idempotent. A claimed position can independently reappear in pending. |
| Latch whole chunk / terminal promotion | Pending becomes whole chunk; existing claim remains correlated. |
| Claim | Move bounded pending positions, or all-or-nothing whole chunk, into one immutable claim with opaque object identity. |
| Exact success | Remove only that active claim; keep all later pending requirements. |
| Exact failure | Restore/merge claimed scope before releasing the attempt. Preserve original timing. |
| Requirement during whole-chunk claim | Keep another whole-chunk requirement pending, including for a positional latch. |
| Duplicate/stale completion | No progress and no substitution of another attempt or residency. |
| Genuine exit | End pending and claimed ownership before cleanup; reentry is independent. |

`claimCorrection` and `completeCorrection` are owner-mediated server-thread operations.
No numeric chunk/residency/per-position version is needed. A claim contains scope only,
not binding, subject, occurrence, capture, BlockState or LevelChunk authority. Whole-chunk
success can return scope to `NONE` but never changes `VISIBLE_ONLY` capability.
There is no partial whole-chunk completion operation.

### Experimental manual service

`MinecraftCorrectionService` belongs to an existing level runtime. Its `step` method
has no production caller or clock source. The caller supplies monotonic service time,
urgency/deadline policy, bounded lookahead, maximum consecutive deadline-preferred
turns, and budgets for player turns, residency examinations, readiness checks, positions,
positions per attempt, whole-chunk attempts, attempts and total level in-flight claims.
These are experimental service-policy inputs, **not production defaults/configuration
or measured safe constants**. No latency, distance or capacity value is selected.

Player identity lookup remains exact. Ordered membership buckets inside the existing
level owner rotate players and residency candidates; debt is never stored solely in an
index or queue. New membership enters at the tail. Bounded traversal rediscovers debt
without a latch notification. There is no additional global ownership registry.

Within a player's bounded window, deadline turns prefer earliest deadlines with stable
ties. After the supplied maximum preference turns, a mandatory fair turn selects in
membership order. An unavailable preferred selection consumes preference too; idle,
active, deferred and budget-ineligible residencies rotate. Ready unselected work retains
its fair place. Selected work rotates, with at most one attempt per player per step and
no same-step retry. When a global allowance is exhausted, traversal stops before consuming
another player's opportunity. Whole-chunk allowance is separate from position allowance;
positive recurring whole-chunk capacity can therefore service chunks of any block count.
Exhausting a used scope allowance may conservatively end the step with other allowances
unused. Budgets are ceilings, not promises to consume every allowance.

Fairness requires recurring usable budgets, resolved attempts and supported finite work.
It does not prove bounded latency under unlimited arrivals, unavailable data, a permanently
zero allowance or an unresolved fake handoff. No real workload capacity is claimed.
Whole-chunk storms remain debt and advance through bounded turns; nothing drops them.

Known earliest age/deadline survives claims, failures, retries and deduplication. New urgency
can shorten but cannot postpone a deadline. This deliberately conservative per-residency
episode summary resets only when no debt remains. Untimed existing obligations retain
unknown original age and are immediately due on first examination; service time is not
invented as their creation time. No world game-time or wall-clock policy is hidden here.
Due/overdue and capacity reports describe only examined work, not a global deadline audit.
Overdue/capacity reporting neither contains ownership nor changes representation gates.

### Readiness, fake handoff and failures

Package-scoped readiness verifies server-thread, exact operational attachment/root/level,
mutation-owner health, current player/residency identity, usable continuing capability,
listener association and connection usability. It uses `getChunkNow`, exact level/chunk
coordinates, FULL status and a repeated live candidate lookup without loading/generating.
Ownership/component drift is checked even before ordinary deferral returns. No block state
is reconstructed and no tracking, baseline, binding, occurrence or disclosure state is
acquired. Genuine exit is stale work; unexplained owner replacement is structural failure.
A ready result permits service selection only, never authoritative output. The positional
adapter below obtains fresh evidence and accounts exposure separately.

Temporary connection/chunk unavailability retains scope and timing. A later manual step
can discover FULL again without a new latch; same-object reclaim or replacement can permit
terminal correction selection, but never reopen protected capability. Failed ownership or
`CLEANUP_FAILED` does not authorize servicing. Existing ownership-failure containment applies
to structural violations; no baseline helper or new continuity policy is repurposed.

The handoff returns accepted, not-ready or preparation-rejected and may report immediate
or delayed success/failure. Immediate outcomes remain staged until the invocation returns
normally. A callback followed by an exception cannot clear the claim. Delayed completion
must return to the authoritative server thread and match the exact active attempt. The service itself
contains no networking or client acknowledgment, and fake success does not mean delivery.

Ordinary fake rejection/failure preserves work. Unexpected runtime exceptions propagate;
an invocation that throws restores its claim where healthy ownership permits. Fatal Error
propagates unchanged; unresolved claims remain outstanding and a callback from that failed
invocation cannot later clear them. Structural failure may retain debt under failed ownership;
it never becomes empty/success. A per-level guard rejects nested steps across service instances.

### Remaining activation boundaries

The service itself has no packet, send, writer, Mixin, event registration, tick callback
or exposure accounting. The optional positional adapter below adds fresh preparation and
local-write correlation without activating the service. Existing delivery/capture/accounting
semantics and V1 output remain unchanged. Event coverage and periodic servicing remain future work.

Future hiding must respect affected pending positional scope and pending whole-chunk scope;
overdue/capacity failure cannot silently coexist with unsafe replacement. This slice changes
no hiding gate and chooses no production containment response. Policy values and capacity
require runtime measurement and human review. V1 remains the sole client-visible authority.


## Disconnected authoritative positional correction handoff

### Supported scope and evidence

`MinecraftAuthoritativePositionCorrectionDelivery` is an optional, unregistered consumer
of `CorrectionHandoff`; no main-source caller constructs or invokes it. Manual test
service calls compose it with the existing service. It supports bounded claimed positions,
not whole-chunk attempts. Unsupported work returns preparation-rejected and remains debt.

`isCurrentCorrectionAttempt(player, residency, attempt)` provides owner-mediated read-only
admission, using exact attempt identity. `existingBinding(position)` returns the binder's
existing immutable candidate/token/subject snapshot without acquiring interests, rebinding
or querying mutable world state. Lookup alone does not establish currentness or output authority.

The OPEN path captures fresh concrete state and composes the existing accountant. It does
not use observation, replacement selection, the current-binding preparer, or baseline
acquisition. Protected visibility commits before output; already-visible commitment is
idempotent. Missing/stale bindings and unwatched protected positions are deferred. No
subject from an earlier occurrence can authorize the current one.

The terminal path reads authoritative state directly from the non-loading live FULL candidate,
validates exact height/section association and final concrete-state stability, and never
reconstructs subjects, watches, binder or disclosure state. `TERMINAL_VISIBLE_ONLY` accounting
classification is not used as output authorization. Terminal capability cannot reopen.
Fresh evidence is confined to each uninterrupted prepare/account/send operation; it does
not survive a prior position's send callback. Endpoint checks detect observed drift, not
arbitrary intervening callbacks/mutations. Production integration still needs that audit.

### Local write correlation

The adapter sends explicit immutable-position/concrete-state block-update packets through
`ServerGamePacketListenerImpl.send(Packet<?>, ChannelFutureListener)`. It does not change
Connection, serializers, packet writers or existing delivery. There is no chunk/section
packet construction or normal chunk resend fallback.

A package-scoped receipt records one completion slot per required write. All slots must
succeed and all send invocations must return normally before success can be reported.
Duplicate callbacks cannot count twice. A failure prevents success, and a rejected or
throwing handoff cancels its queued receipt. Service completion retains its existing
normal-return staging: an immediate callback followed by a throw cannot clear the claim.
Partial batch failure retries the complete claim rather than inventing partial progress.

Netty callbacks record only local outcomes. `MinecraftServer.executeIfPossible` dispatches
application to the server, where thread and exact owner/attempt checks still apply.
Dispatch rejection propagates without off-thread completion. If a callback never arrives,
or dispatch fails asynchronously, the claim stays outstanding; transport-stall policy is
not implemented. During shutdown, genuine lifecycle exit ends the old residency's work.
The receipt retains no packet, BlockState, LevelChunk, binding, subject, occurrence token
or capture. It is correlation bookkeeping, not retained output authorization.

Success proves local write completion only. No client receipt/application acknowledgment
is claimed. Packet construction, send return and disclosure commitment are insufficient.
Commitment survives construction, handoff or write failure; retries read fresh state and
cannot undo visibility. Vanilla's send wrapper may expose a ReportedException rather
than the original throwable; this adapter propagates what it receives without broad conversion.

### Deferred integration and validation

WHOLE_CHUNK remains all-or-nothing and is rejected by this adapter. A positional attempt
started before terminal promotion can finish without clearing the pending whole chunk.
No whole-chunk completion is inferred from terminal capability. Normal chunk packets still
traverse V1's section representation hook and are not proven authoritative terminal correction.
Block-entity states are also explicitly deferred until auxiliary synchronization is designed.
New protected-binding acquisition, transport timeout/overload policy, and failed-owner
recovery are not implemented here.

Tests cover current and stale attempts, same-position re-latching, recipient isolation,
terminal disposal/regain, fresh concrete state, commitment surviving failed output,
partial batches, immediate/delayed/duplicate callbacks, server-thread dispatch and rejection.
Compiled-reference audits allow this disconnected and the dormant ordinary-update capture/accountant consumers, retain
the three direct commitVisibility callers (position delivery, authoritative accounting,
and disconnected section composition), and prohibit service activation,
new policy/acquisition work, section/chunk output and hooks. V1 remains sole production
representation authority. No scheduler registration, hiding-gate enforcement, latency
constant or production capacity claim is introduced.


## Dormant Disclosure-Safe Section Composition

`MinecraftSectionRepresentationComposer` has one dormant production consumer,
`MinecraftChunkOutputCoordinator`. Its sole
entry point, `composeAndAppend(level, player, expectedResidency, candidate,
sectionIndex, mode, destination)`, returns an optional selected writer outcome.
A present outcome means the append returned normally, not packet send, transport
completion, client receipt or correction completion. Empty means ordinary stale or
unavailable work without output; structural failures escape.

### Evidence and ordering

1. Validate server-thread execution and exact healthy attachment/root/level/player/
   residency ownership, non-loading FULL chunk, and vertical section association.
2. Capture a private section copy and complete protected inventory using the existing
   protection policy. Retain its concrete block states and authoritative size contract.
3. For OPEN_PROTECTED, map every protected candidate to its existing exact binding,
   occurrence token and subject. Check continuity before interpreting an identity
   disagreement. Never acquire, rebind, reconstruct or repair missing coverage.
4. In EVALUATED mode, require baseline completion and invoke the preparer's
   package-private section seam once per protected binding. It uses the same
   observation/reveal/replacement/lifecycle-approval implementation as position
   preparation. AUTHORITATIVE skips policy and supplies no replacements to the writer.
5. Invoke the existing writer on the private snapshot. It returns complete bytes,
   actual outcome and actual replaced positions; transformed failure or size mismatch
   can select complete authoritative fallback.
6. Derive exposure from that actual selection and the complete inventory. Transformed
   output commits candidates outside actual replaced positions. Authoritative selection
   commits every protected candidate. Per-position exposure flags are insufficient.
7. Revalidate the entire binding cohort, protected components, ownership, exact live
   FULL chunk/section, size and all concrete block states against captured evidence.
   Validation does not recompute policy or substitute a later state/subject for bytes.
8. Commit exposed subjects before one append, with no intervening world/policy queries.
   No permission object escapes for delayed or asynchronous use.

The collaborator contract is synchronous, read-only and non-reentrant, as with the
existing preparer. Checks reject observed drift; they do not make arbitrary reentrant
world, observation or ownership mutation safe. Private copying and complete scans are
bounded by section size, but no production cost or latency target is claimed.

### Modes and failures

EVALUATED accepts only OPEN_PROTECTED with complete baseline and current inventory
coverage. AUTHORITATIVE in OPEN_PROTECTED still requires complete current bindings
and commits all protected exposure, but does not need a hiding baseline.

For an already terminal VISIBLE_ONLY residency, explicit AUTHORITATIVE output uses
ADR 0011's durable no-more-hiding capability without reconstructing discarded subjects.
It still requires healthy ownership and current FULL availability. An open attempt
that loses FULL availability, exits or becomes terminal must stop; a later attempt
starts with fresh evidence. No output result clears pending correction obligations.

Missing/stale bindings and observed section/state drift reject before append. Broken
ownership/accounting uses existing failure containment; an invalidated tracker or a
captured identity contradicting a still-current binding poisons the chunk. Writer
preparation failures leave the destination untouched. Commitment failure also prevents
append and retains any earlier commitments. Append failure propagates, retains all
commitments, and never triggers a second fallback append; its destination must be
discarded by a future caller.

### Validation and remaining work

Composer tests cover transformed/authoritative decode, unchanged authoritative state,
counts and biomes, actual-output exposure, rejected-transform fallback, monotonic resend,
recipient isolation, stale occurrence/binding, missing inventory coverage, FULL loss,
residency exit, failed ownership, terminal restoration, commitment/append failure and
fixed-buffer completion across multiple sections. Source and compiled-reference audits
permit only the dormant chunk coordinator as an external composer consumer. The
composer itself has no packet/send, scheduler, activation or correction-service integration. Installed Minecraft bytecode tests
check both section counts/palettes, authoritative size allocation and final buffer fill.
The baseline Mixin transformation audit also checks the existing output hook. Its
mutation-wrapper fixture selects the intended method by exact parameter signature;
the original composition mission changed no production Mixin. The subsequent dormant
chunk connection is described below.

Chunk-output activation, ordinary-update activation, gameplay reveal/
recovery, exclusive server-session authority and controlled real-server validation
remain separate V2.0 work. This component is not production hiding authorization.
Whole-chunk scheduling, new correction-time bindings, block-entity correction,
transport-stall handling and advanced recovery remain outside this mission. V1 is
still the sole client-visible representation authority.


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

### Checkpoint 2B.2 — bounded collection contract and numerical audit

Bounded collection is available through `MinecraftObservationPathCollector` but does
not activate dynamic observation. A caller supplies a nonnegative finite `long`
voxel-visit budget. Each sample is admitted separately; actual visits across all
samples share the budget. Complete results expose contexts, including any existing
world UNKNOWN facts. Incomplete results expose no contexts and cannot be evaluated
as complete NOT_OBSERVED evidence. The compatibility list API throws on incomplete
collection and uses an experimental 8,192-visit ceiling.

**Reservation proof for installed Minecraft 26.2.** `BlockGetter.traverseBlocks`
uses adjusted start `lerp(-1e-7, origin, sample)` and end
`lerp(-1e-7, sample, origin)` per axis, then reciprocal phase increment
`h = sign(end-start)/(end-start)`, or `Double.MAX_VALUE` for a zero axis.
The collector computes those exact doubles in constant time, with no preliminary
voxel traversal. Nonfinite or non-int-representable coordinates/arithmetic are rejected
rather than converted to observation evidence. This numeric validity check is not a
recipient-distance limit; normal Minecraft world coordinates are representable.

Adjusted coordinates in the accepted int interval imply nonzero `h` is at least
approximately 2^-32; the implementation additionally requires `h >= 2^-34` and
finite. Initial phase is nonnegative (the fractional-coordinate calculation may
round to one). Vanilla selects the minimum phase only while some phase is <= 1.
For `h < 1`, the rounded addition to a selected phase has absolute error at most
2^-52, hence advances by at least `h/2`. For `h >= 1`, at most two selections
can occur. Therefore `ceil(nextUp(2/h)) + 1` bounds each axis's selections,
including the final boundary crossing and zero-axis duplicate visits. One initial
callback plus the sum of the three axis bounds safely bounds a sample. Coincident
origin/sample vectors cause zero callbacks. Ties do not change the per-axis bound.
The outward `nextUp` covers quotient rounding; the bounded integer-coordinate domain
keeps all bound arithmetic within `long`. An installed-bytecode fingerprint test pins
the reviewed traversal and Mth arithmetic; changes require re-auditing this proof.
Differential fixtures also cover numeric boundaries and unchanged vanilla facts.

Reservation and consumption are distinct: unreadable cells may terminate early,
while target-excluded callbacks still consume visits. Insufficient remaining budget
returns incomplete before that sample performs any visits. Earlier partial contexts
are discarded. `requiredSampleVisits` explains the immediate admission failure;
`restartVisitBudget` sums all sample bounds, giving a sufficient fresh-attempt budget
for the same input geometry regardless of changed world facts. This sum is metadata,
not whole-collection admission. No repeated automatic insufficient retry, stored
world snapshot or prepared packet exists. Future scheduling must provide a sufficient
turn or explicitly contain/defer work; it must not treat exhaustion as hiding evidence.

Work and allocations are bounded by the supplied visits plus at most four arithmetic
reservations. This is not a global memory/capacity guarantee: callers must choose
appropriate finite budgets, and enormous explicitly admitted paths remain expensive.
No maximum reveal radius or camera-facing rule was added. UNKNOWN after an apparent
occluder, long-cave visibility and monotonic disclosure semantics remain unchanged.

Remaining dependencies are bounded sampled observation-to-correction integration,
admission/capacity and transport-stall containment, exclusive startup authority, and
real-server validation. Revised ADR 0011 accepts undetected transient exposure; it
does not require historical reconstruction or permit forgetting detected positives.
No observation scheduler,
mutation producer or activation is included; V2 remains dormant and V1 remains active.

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

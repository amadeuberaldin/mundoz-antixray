# ADR 0011 - Dynamic Reveal and Representation Authority

## Status

Accepted. Architecture contract only; no V2 output activation is authorized.
V1 remains the sole client-visible AntiXray authority in the current runtime.

## Relationship to ADR 0010

This decision extends [ADR 0010](0010-player-representation-lifecycle-semantics.md).
It preserves that decision's occurrence identity, residency identity, monotonic
disclosure, server-thread ownership, and irreversible output-commitment semantics.
It resolves the dynamic-correction and authority choices left open there, without
rewriting the original decision history. Observation and replacement policies
remain unchanged; this ADR specifies when their results may control output.

## Context

Production tracking creates residencies, and authoritative mutation observation
and FULL-loss handling protect retained continuity. Production baseline acquisition,
V2 representation output, and V2 dynamic reveal are still missing. Implemented
observation collection and pure reveal coordination do not themselves deliver
corrections. The V1 radius-four post-break revealer only addresses the acting player
and cannot establish V2 coverage for movement, cameras, other players, or resends.

A current NOT_OBSERVED sample cannot prove that a target was never required-visible
between samples. A later occluded view cannot erase an earlier disclosure obligation.
Independent hiding authorities also cannot safely share a residency without sharing
its disclosure history. These are correctness prerequisites, not later optimizations.

## Decision: Dynamic Correction

V2 may hide a protected authoritative occurrence only if the runtime guarantees
that every transition making that occurrence required-visible can eventually
produce authoritative client-visible correction for every affected residency.
Required-visible includes accepted observed/unknown outcomes, an existing disclosure
commitment, and inability to continue proving safe hiding. It also includes loss
of protected-output capability; that case may require correction of a whole chunk.

The minimum model is hybrid: event-driven invalidation/accounting plus mandatory
bounded periodic coverage on the authoritative server thread. Events can prioritize
work and record changes; periodic service prevents dependence on another mutation.
Neither an event-only radius scan nor sampling only at chunk transmission is enough.
No optimized reverse index, exact hidden-position cache, or new domain model is
required. Conservative recomputation and redundant authoritative corrections are valid.

### Latched obligations and observation gaps

Once a hidden occurrence becomes required-visible, its correction obligation stays
pending even if subsequent observations would permit hiding. Additional events may
widen the work but must not reset its age or postpone its existing deadline.
If the runtime cannot prove safe hiding throughout an observation gap, it must latch
a conservative correction. Merely sampling NOT_OBSERVED again is not such proof.
An implementation without complete intervening-change knowledge must conservatively
correct the affected scope through periodic service rather than renew hiding on
that sample alone. Brief required-visible transitions must therefore not disappear
between samples. This can reveal more information than optimized observation;
valid visible information takes priority.

A pending obligation is distinct from disclosure commitment and from a queued task.
Queue replacement, rescheduling, and later policy results cannot erase it. It is
resolved by valid authoritative correction handoff, genuine residency termination,
or an explicit connection/output termination that prevents continued stale use.
A failed attempt while the residency remains usable retains retry/correction work.
A reported asynchronous encoding/send failure likewise retains or reinstates that
work; successful enqueue alone cannot justify ignoring a subsequently known failure.
A completed server handoff does not claim receipt or rendering and requires no
client acknowledgment. Commitments remain irreversible regardless of attempt success.
If the old occurrence ends, correction uses the current authoritative state rather
than resurrecting the old block. Any new protected occurrence has its own subject;
exposing it requires its own accounting. Occurrence replacement alone does not
prove that a client's previously hidden representation has been corrected.

### Operational meaning of eventually

Dynamic correction must make bounded, starvation-free progress while the residency,
connection, ownership, and authoritative data remain usable. Before activation,
the implementation must select and validate a finite maximum service latency,
measured against advancing server execution, covering detection/coverage, scheduling,
and authoritative output handoff. This ADR selects no numeric tick constant.
Transport delivery and a stopped server cannot have a server-tick guarantee.

The implementation must validate its supported workload and admission limits so
all potentially hidden residencies receive service. New work cannot starve old work.
If safe hiding or service capacity cannot be maintained, stop admitting replacement
and conservatively service outstanding corrections; merely changing a state flag
without correcting already-hidden client data is insufficient. If valid output is
impossible, defer with a retained obligation or abort/terminate the affected output
according to existing ownership/transport failure semantics. Do not silently drop
work or promise a bound that the configured workload cannot satisfy.

Temporary unavailability suspends the data-dependent handoff, not the obligation
or non-loading readiness checks. On restoration, service must resume within the
validated recovery bound; repeated events cannot reset obligation age or fairness.
Loss of trustworthy ownership uses the failure/availability rules below rather than
pretending the healthy-service preconditions still hold.

### Trigger and lifecycle coverage

| Input | Required coverage |
| --- | --- |
| Player movement | Reevaluate affected continuing residencies without waiting for mutation; latch unsafe observation gaps. |
| Active camera, eye position, or other observation-input changes | Same guarantee, including camera changes without player movement; do not invent new field-of-view semantics. |
| Geometry, break, placement, neighbor changes | Cover all affected resident observers, not only the changed position or acting player. Radius four alone is insufficient. |
| Another player's or non-player mutation | Same coverage as any authoritative geometry change; mutation ownership does not identify the only recipient. |
| Ordinary authoritative single-block/section update | Account for each recipient's exposed occurrence before output; also cover changed observation geometry. |
| Chunk resend or readiness requeue | Retain residency, obligations, and disclosure; evaluate current inputs and never replay stale hiding bytes. |
| FULL loss/restoration | Preserve terminal VISIBLE_ONLY and the correction obligation described below. |
| Transition to VISIBLE_ONLY for any containment reason | Correct potentially hidden data when trustworthy authoritative output is possible; never reopen replacement. |
| Tracking membership retained | Continue periodic coverage even if there are no subsequent events or sends. |
| Actual tracking exit/reentry | End/cancel old residency work; reentry creates fresh state and baseline. Resend is not exit. |
| Player removal/dimension departure/disconnect | Exact ownership cleanup ends affected residencies and their pending delivery work; no transfer to a new player incarnation. |
| Unknown observation or unavailable authoritative state | Fail visible when a valid authoritative state exists; otherwise retain correction and use non-loading recovery or output abortion. |

The existing mutation and FULL-loss hooks retain their separate continuity roles.
This contract does not add observation scheduling, output policy, or membership
reconstruction to those Mixins. Future infrastructure coordination owns delivery.

## Decision: Unified Disclosure Accounting

For the same authoritative occurrence and residency, once authoritative exposure is
committed, no later V2 output may replace it. Initial chunks, authoritative fallback,
explicit V2 reveal, vanilla single-block updates, vanilla section updates, and chunk
resends all obey this rule, including broadcasts separately for each recipient.

The runtime must prove current ownership, exact occurrence, and current local binding
before using a subject. Coordinate or mapped identity equality alone is insufficient.
If a packet carries an older state, its association cannot be inferred merely from
the current world state. Reject stale prepared work or contain uncertainty; never
fabricate a binding. A new occurrence has its own lifecycle, as specified by ADR 0010.

For section output the ordering is:

1. Establish current bindings and observation inputs; compute desired results.
2. Apply RepresentationDisclosureLifecycle.approve for each relevant subject.
3. Prepare and serialize privately; select complete valid bytes or authoritative fallback.
4. Determine all protected current subjects exposed by the actual selected bytes.
5. Call commitVisibility for those subjects before appending to the output destination.
6. Append, finish packet construction, and hand off for send/encoding.

Positions outside the writer's actual replacedPositions are authoritative. Fallback
exposes the whole section, not merely candidates originally intended to be revealed.
A replacement request mapping to the authoritative concrete state is also exposure.

For position/section updates, current subject accounting and commitment must precede
the send/output handoff. Private packet preparation may precede commitment if it
cannot escape to output and freshness remains proven. A shared packet does not
eliminate recipient-local accounting. Ordinary updates may remain authoritative;
rewriting them to hide is not required for the minimum implementation.

Commitment means authorization to expose, not acknowledgment of receipt. Encoding,
append, packet construction, or send failure after commitment never rolls it back.
Abandon malformed/partial output; do not append a second fallback into a damaged
destination. Retry, if appropriate, preserves disclosure and uses current facts.

If safe binding or commitment is impossible, output must not expose information
and later recreate it as an undisclosed replacement-capable subject. Use existing
terminal containment and authoritative fallback where trustworthy, or defer/abort.
A residency already terminally VISIBLE_ONLY needs no reconstructed subjects merely
to send authoritative correction: it cannot issue later replacements at all.

## Decision: Availability and Failure After Hidden Output

FULL continuity loss already invalidates occurrence knowledge and converts continuing
protected residencies to terminal VISIBLE_ONLY. Restoration never repairs those
bindings, creates another residency, or reopens protected capability.

Future output infrastructure must retain a correction obligation for potentially
hidden client state independently of the discarded protected binder/disclosure state.
A conservative whole-chunk obligation is sufficient; an exact hidden-position index
is optional. This is delivery work, not an epoch, occurrence ledger, replacement
runtime, or reconstruction of lost continuity.

While current authoritative data is unavailable, do not load/generate chunks or send
stale snapshots merely to reveal. Keep the obligation and perform non-loading
readiness checks. When safely available, deliver a complete authoritative correction
for the affected scope through the bounded recovery service. Validate exact server,
thread, level, candidate coordinates, non-loading getChunkNow identity, and current
FULL accessibility. Never restore the old occurrence/binding authority to do this.

Cleanup follows actual membership termination, not temporary unavailability. A
resend can satisfy correction only if its selected output is authoritative for the
required scope and its output handoff succeeds. Marking VISIBLE_ONLY alone does not
correct client data. Failed ownership may not be used for protected preparation;
where independent trustworthy authoritative delivery is possible it must honor
correction obligations. Otherwise abort output/terminate the unusable session as
appropriate rather than manufacture ownership or silently strand hidden state.
Existing chunk-local containment and broader failure escalation remain unchanged.
Fatal Errors propagate; this contract does not introduce broad recovery catches.

## Decision: Exclusive Session Authority

Before player representation begins, server-session startup selects exactly one
AntiXray representation authority: V1 or V2. Configuration may choose that startup
value, but no configuration mechanism is implemented or activated by this ADR.
The minimum model has no per-player/per-chunk split and no runtime V1/V2 switching.

| Situation | Authority requirement |
| --- | --- |
| V1 session | V1 alone controls AntiXray output; V2 foundation/shadow work has no output authority. |
| V1 session -> restart -> V2 session | New session/residencies establish fresh V2 baselines; do not import or pretend to reconstruct V1 disclosure history. |
| Selected V2 startup fails | Prevent player representation startup, or continue only through a trustworthy authoritative-only V2 failure mode. Never silently choose V1 hiding. |
| V2 runtime ownership fails | Use V2 containment, authoritative correction/fallback, or abortion. Never recreate ownership or reactivate V1 hiding. |
| Operator wants another authority | Requires a new server session, not a hot switch or a residency-local exception. |

Initial chunk output, explicit reveal, ordinary updates, and resends must participate
in the selected session's accounting contract. Retaining legacy code for another
startup choice is permitted; running independent hiding authorities simultaneously
is not. V1 remains unchanged and solely authoritative until a separately approved
activation mission satisfies all gates below.

## Decision: First Replacement Activation Gate

Before V2 may replace even one client-visible block, prove all of:

- exclusive V2 session authority selected before representations begin;
- healthy exact server/level ownership and authoritative server-thread execution;
- an actual continuing representation residency with OPEN_PROTECTED capability;
- exact authoritative live FULL candidate, immutable positions, and correct section
  association using non-loading current identity checks;
- complete trustworthy baseline for the represented scope, current authoritative
  occurrence, and current residency-local binding immediately before consumption;
- current accepted observation result permitting hiding, with no pending required
  disclosure/correction or unproven observation gap;
- accepted safe replacement and disclosure lifecycle approval;
- valid isolated representation preparation, exact exposure accounting, and
  commitment-before-output for every exposed protected subject;
- operational explicit reveal, ordinary-update accounting, dynamic reevaluation,
  visible-only recovery, and monotonic resend paths;
- a finite selected and validated correction-service/recovery bound, starvation-free
  scheduling, and sufficient admission/service capacity for the supported workload;
- exclusive, exception-safe recipient context and installed-boundary validation,
  including packet validity, failure containment, and server/client reveal scenarios;
- explicit approval of V2 behavior differences and runtime activation.

Missing or uncertain prerequisites forbid replacement. Select authoritative output
with durable disclosure/terminal containment when safe, defer with retained work,
or abort under existing ownership/output contracts. Never fabricate protected
continuity or fall back to another hiding authority.

## Implementation Dependency Order

1. This architecture contract.
2. Authoritative baseline acquisition for existing residencies.
3. Inactive current-binding representation preparation.
4. Disclosure-safe position delivery.
5. Ordinary authoritative-update disclosure accounting.
6. Dynamic observation, bounded correction service, and availability/failure recovery.
7. Inactive chunk-output integration with exclusive authority selection.
8. Separately approved exclusive V2 activation after every gate is proven.

Baseline and inactive preparation do not need an already-active reveal path. Hiding
does. Implementation can retain legacy code, but cannot use legacy V1 reveal as
proof of V2 coverage. Legacy removal is a separate later mission.

## Superseded Guidance and Rejected Alternatives

The historical readiness roadmap's hiding-before-reveal order and its first guarded
chunk-activation proposal are superseded. The historical migration plan's gradual
replacement wording does not authorize simultaneous independent V1/V2 authorities.
Those documents remain available for their investigation and decomposition value.

Rejected: event-only post-break coverage; unbounded best-effort queues; resetting
pending deadlines on new events; forgetting brief required-visible transitions;
re-hiding after send failure; loading chunks to clear correction work; reopening
VISIBLE_ONLY; runtime fallback to V1 hiding; and activating initial hiding before
reveal/update correctness is proven.

## Consequences and Remaining Implementation Choices

Conservative correction can reduce protection and produce redundant traffic. It is
preferable to invalid client representation or forgotten disclosure. The runtime
must own correction scheduling/delivery independently from pure desired policy,
without putting Minecraft dependencies into domain/application code or policy into
Mixins. No static global mutable representation ownership is introduced.

Concrete service latency, per-tick budgets, admission limits, queue layout, event
hooks, and safe packet adapters remain implementation choices. They must be selected
and validated before activation; they cannot weaken this contract. No fixed tick
count, optimized index, new observation semantics, or transport acknowledgment is
selected here. This ADR authorizes no runtime implementation or V2 output.

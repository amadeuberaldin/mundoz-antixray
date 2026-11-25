# ADR 0011 - Dynamic Reveal and Representation Authority

## Checkpoint A1 status

Superseded for the future AntiXray runtime by ADR 0012. The body below is preserved as decision and implementation history, including its former accepted status; it is not an additional current requirement.

See [ADR 0012](0012-v1-derived-stateless-antixray.md). No runtime behavior changes in this checkpoint.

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

The following implementation context records the original decision. Current runtime
progress is described in the implementation/readiness documents. The sampled
observation revision below changes temporal coverage, not occurrence or output safety.

Production tracking creates residencies, and authoritative mutation observation
and FULL-loss handling protect retained continuity. Production baseline acquisition,
V2 representation output, and V2 dynamic reveal are still missing. Implemented
observation collection and pure reveal coordination do not themselves deliver
corrections. The V1 radius-four post-break revealer only addresses the acting player
and cannot establish V2 coverage for movement, cameras, other players, or resends.

A current NOT_OBSERVED sample cannot prove that a target was never observable
between samples. This revision deliberately accepts that limitation: an entirely
undetected transient exposure is not guaranteed to be recorded. A later occluded
view still cannot erase a detected reveal obligation or committed disclosure.
Independent hiding authorities cannot safely share a residency without sharing
its disclosure state.

## Decision: Sampled Observation and Dynamic Correction

Observation evaluates current Minecraft world state for protected candidates in
active recipient-local chunk residencies. Mandatory bounded periodic evaluation
provides ordinary coverage on the authoritative server thread. World mutation
events may prioritize evaluation; a mutation is not proof of recipient visibility.
Neither an event-only radius scan nor sampling only at chunk transmission is enough.

No historical geometry journal, player movement ledger or historical world
reconstruction is required or selected. Sampled observation replaces the previous
requirement to prove safe hiding throughout every intervening observation gap or
conservatively correct merely because that history is unavailable. The previous
contract demanded complete temporal coverage (or conservative correction), not a
particular journal implementation. That temporal guarantee is intentionally removed.

The current-eye origin, sampling and path policy of ADRs 0008/0009 are unchanged.
There is no fixed visibility radius, FOV or camera-direction restriction. Distance
may affect scheduling, never establish NOT_OBSERVED. Tracking bounds candidate
ownership, not visibility: crossing a chunk boundary is not tracking exit, and a
resend does not begin a new residency. Genuine exit, dimension departure and
connection termination retain ADR 0010 cleanup semantics. No discovery history is
persisted across ended residencies; valid local disclosure commitments remain required.

V2 may hide only with current accepted observation and all ownership, disclosure,
output and operational prerequisites below. It must provide bounded detection of
persistent legitimate visibility under an admitted workload, and bounded delivery
of latched corrections. Required-visible includes detected positive observations,
genuine world UNKNOWN under the accepted policy, existing disclosure commitments,
and loss of protected-output capability. Capability loss may require whole-chunk
correction. Absence of historical samples alone is not capability loss.

### Observation, disclosure and work are distinct

| Condition | Meaning and required handling |
| --- | --- |
| Undetected transient exposure | Exposure begins and ends between evaluations without a detected positive result. Detection is not guaranteed; a later complete current NOT_OBSERVED result does not prove historical non-observation, but may permit hiding subject to all other gates. |
| Detected positive observation | A complete accepted evaluation returns OBSERVED for the exact valid occurrence/residency. Durably latch its reveal obligation; re-occlusion, rescheduling and budget pressure cannot erase it. |
| Committed disclosure | Irreversible recipient-local authorization to expose the exact subject. No later output may hide it during valid continuity, regardless of send success. This is not proof of receipt. |
| Pending correction | Durable delivery debt, distinct from commitment and queue membership. It persists until resolved under the correction lifecycle below. |
| Genuine world UNKNOWN | Unavailable required path information in a completed collection retains ADR 0008's fail-visible meaning, including UNKNOWN after an apparent occluder. Output still requires trustworthy authoritative state and accounting. |
| Budget-incomplete evaluation | Computation did not complete. It supplies no NOT_OBSERVED evidence and is not synthetic world UNKNOWN. Preserve unfinished work for sufficient bounded service or an explicitly approved containment policy; do not silently mark evaluation complete. |

### Irreversible detected reveals and continuing coverage

Every detected positive observation must remain irreversible for its valid
occurrence/residency. Its correction obligation stays pending even if subsequent
observations permit hiding. Commitment-before-output remains mandatory; this ADR
does not select a new early-commit implementation. Additional events may widen work
but must not reset its age or postpone its existing deadline.

Observation must continue for other eligible subjects while correction work is
pending or in flight. A pending correction must not suspend the whole residency's
ordinary observation coverage. Disclosed subjects need no repeated visibility
classification, but their continuity and resend accounting remain authoritative.
No optimized reverse index, exact hidden-position cache or duplicate disclosure
state is required. Conservative recomputation and redundant safe corrections are valid.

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
measured against advancing server execution: detection of persistent legitimate
visibility under an admitted workload, then scheduling and authoritative handoff of
latched corrections. Quantitative guarantees are deferred to capacity testing and
must be validated before activation. Periodic evaluation cannot guarantee detection
of arbitrarily short exposures; no fixed duration defines a missed transient here.
This ADR selects no numeric tick constant.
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
| Player movement | Periodically evaluate current origins for continuing residencies without waiting for mutation; retain every detected positive result. No historical movement reconstruction is required. |
| Active camera, eye position, or other observation-input changes | Same sampled coverage for the current camera eye position, including origin changes without player movement; yaw/pitch/FOV are not observation prerequisites. |
| Geometry, break, placement, neighbor changes | Events may prioritize current evaluation; periodic coverage includes affected resident observers, not only the changed position or acting player. Radius four alone is insufficient. |
| Another player's or non-player mutation | Same coverage as any authoritative geometry change; mutation ownership does not identify the only recipient. |
| Ordinary authoritative single-block/section update | Account for each recipient's exposed occurrence before output; also cover changed observation geometry. |
| Chunk resend or readiness requeue | Retain residency, obligations, and disclosure; evaluate current inputs and never replay stale hiding bytes. |
| FULL loss/restoration | Preserve terminal VISIBLE_ONLY and the correction obligation described below. |
| Transition to VISIBLE_ONLY for any containment reason | Correct potentially hidden data when trustworthy authoritative output is possible; never reopen replacement. |
| Tracking membership retained | Continue periodic coverage even without subsequent events or sends, including other eligible subjects during pending corrections. Crossing a chunk boundary does not end retained membership. |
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
  disclosure/correction; budget-incomplete collection
  cannot supply this observation result;
- accepted safe replacement and disclosure lifecycle approval;
- valid isolated representation preparation, exact exposure accounting, and
  commitment-before-output for every exposed protected subject;
- operational explicit reveal, ordinary-update accounting, dynamic reevaluation,
  visible-only recovery, and monotonic resend paths;
- finite selected and validated persistent-visibility detection, correction-service
  and recovery bounds, starvation-free scheduling, and sufficient CPU/memory
  admission and service capacity for the supported workload;
- explicit handling of incomplete and oversized observation paths, including initial
  chunk preparation and the compatibility collection ceiling; no endless insufficient
  retry or accidental interpretation as NOT_OBSERVED;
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
pending deadlines on new events; forgetting detected positive observations or
latched corrections; treating budget incompleteness as NOT_OBSERVED;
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
count, optimized index, changed path policy, or transport acknowledgment is
selected here. Oversized-path handling (including the 8,192-visit compatibility
ceiling), correction recovery, memory admission and operational latency remain
explicit activation dependencies. This revision does not approve targeted fail-visible
fallback for budget exhaustion or any other unresolved operational fallback policy.
This ADR authorizes no runtime implementation or V2 output.

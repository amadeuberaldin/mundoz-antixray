> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# MundoZ AntiXray Reveal Slice

## Historical design status

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md) supersedes this guide wherever it prescribes geometric observation,
broad fluid/transparency exposure, discovery history or additional protected targets.
The original design below is retained for reference, not as required future runtime
structure. The approved architecture is stateless, ore-only and event-driven.

## Purpose

The reveal slice decides when previously hidden information may return to a
player-specific representation.

Reveal does not modify the authoritative Minecraft world.

## Domain Decision

The reveal policy consumes decisions that have already been made by the
protection and observation domains.

A target is revealed only when:

- the target is protected; and
- the target is observed.

All other combinations remain outside the reveal action.

The reveal policy does not calculate exposure, adjacency, transparency, or
line of sight. Those are observation concerns. This describes the pure desired
policy, not an exhaustive condition for authoritative correction: prior disclosure,
uncertainty, or terminal VISIBLE_ONLY may independently require visible output.
[ADR 0011](decisions/0011-dynamic-reveal-and-representation-authority.md) owns that
runtime correction and disclosure contract.

## Minecraft Infrastructure

The Minecraft reveal candidate scanner reads the radius-four cube centered on
a changed block position. It translates supported Minecraft block states and
positions into candidate information for later policy evaluation.

The scanner:

- includes both boundaries of the radius-four cube;
- returns immutable candidate information;
- does not decide whether a candidate is observed;
- does not modify block state;
- does not send packets.

The radius preserves the bounded search area learned from the v1 reveal
implementation. It does not preserve the v1 adjacency rule as observation
semantics. Radius-four post-break scanning is insufficient for V2 correctness:
movement/camera changes, distant intervening geometry, other players, and retained
residencies without further mutations also require coverage. The minimum runtime
uses ADR 0011's event-plus-periodic model; this scanner is only a bounded read tool.

## Application Coordination

`RevealCoordinationService` is an inactive, stateless application boundary.
For one supported block identity, it combines an already-evaluated observation
decision with protection and reveal policy. If hidden representation remains
appropriate, it delegates selection to the existing replacement evaluation
service.

The result is a desired representation: `KEEP_VISIBLE` preserves the
authoritative input representation and `REPLACE` identifies an accepted safe
replacement. It does not report whether a client representation changed.

The coordinator stores no candidate, position, observer, input list, previous
decision, or runtime state. `ReplacementContext` copies the supplied
replacement list before synchronous replacement-policy evaluation.

## Current Integration Status

The v2 reveal domain, application coordinator, and read-side Minecraft
adapters are inactive.

Production residencies now own disclosure/binding state, but this slice has no
authoritative evaluation or delivery caller. Event integration, periodic correction
service, and player representation updates remain implementation work governed by
ADR 0011. Initial hiding cannot activate before those guarantees are proven.

The legacy `AntiXrayRevealer` remains the active runtime path. This slice does
not alter its behavior.

## Visibility Decision Status

The earlier `VisibilityDecision` enum is not part of reveal coordination. Its
`VISIBLE`, `HIDDEN`, and `REPLACE` values overlap the newer, separated
observation, reveal, and replacement decisions, while it cannot identify the
concrete representation required by a replacement result.

It is therefore likely superseded scaffolding. Older architecture documents
still describe it as the final visibility decision, so removal or
reinterpretation requires a separate documentation and architecture review.
This slice does not modify or delete it.

# MundoZ AntiXray Reveal Slice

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
line of sight. Those are observation concerns.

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
semantics.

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

Event registration, runtime observation triggering, retained player state, and
player representation updates remain deferred until a reviewed runtime mission
has a real caller for the reveal slice.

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

> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# MundoZ AntiXray Replacement Integration

## Checkpoint A1 applicability

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md) defines the approved future AntiXray contract. This document
preserves existing dormant/shadow implementation details; its geometric policy and
disclosure dependencies are not required future architecture. V1 remains active.

## Purpose

The replacement integration slice connects the existing protection and
replacement decisions to Minecraft block-state translation without activating
the v2 runtime.

## Inactive Flow

```text
Minecraft BlockState
        |
        v
BlockIdentityMapper
        |
        v
ReplacementIntegrationService
        |
        +-- ProtectionEvaluationService
        |
        +-- ReplacementEvaluationService
        |
        v
ReplacementResult
        |
        v
ReplacementRepresentationMapper
        |
        v
Minecraft BlockState
```

`ReplacementIntegrationService` is a small application coordinator. The
existing evaluation services remain focused on their individual policies; the
coordinator sequences them and prevents replacement evaluation for unprotected
information.

`ReplacementContextMapper` translates available Minecraft terrain states
into the existing domain replacement representations. It recognizes only
stone, deepslate, netherrack, end stone, and tuff. It does not read a world,
sample terrain, or select a replacement.

`MinecraftReplacementService` owns the Minecraft boundary. It maps the input,
delegates all decisions to the application layer, and maps a successful
replacement back to a valid default Minecraft block state.

## Failure Boundaries

The original Minecraft state remains visible when:

- the input block has no supported domain identity;
- protection evaluation returns `NOT_PROTECTED`;
- no accepted terrain representation is available;
- replacement evaluation returns `KEEP_VISIBLE`.

Unsupported or unsafe candidate states are not passed into the domain
replacement context. The slice never invents a fallback state.

## Runtime Status

This slice is inactive. It does not modify:

- `AntiXrayObfuscator`;
- `AntiXrayRevealer`;
- mixins;
- chunks or palettes;
- packet serialization;
- the authoritative Minecraft world.

Terrain sampling and active packet integration remain deferred to a later
mission with explicit runtime and serialization review.

## Desired Representation Mapping

`MinecraftDesiredBlockStateMapper` converts an already-approved
`ReplacementResult` into a concrete Minecraft block state. It preserves the
authoritative state for `KEEP_VISIBLE` and maps the exact selected
representation for `REPLACE`. It does not evaluate any policy.

`MinecraftBlockRepresentationResolver` is the inactive, non-delivering read
boundary for a later position-specific representation. It verifies that the
current authoritative state still has the identity for which the approved
result was prepared before mapping that result. `Optional.empty()` means only
that the prepared operation is stale and requires reevaluation. Mapping,
configuration, and programming failures propagate to a future reviewed outer
output boundary.

Neither component sends packets, retains lifecycle or disclosure state, or has
a production runtime caller.

## Inactive Complete-Section Output

`MinecraftSectionRepresentationWriter` consumes operation-scoped, section-local
representations that have already passed application policy and future
lifecycle adjustment. It verifies each prepared authoritative identity, maps
only approved replacements, and mutates one temporary section copy. It never
modifies the authoritative section or reevaluates protection, observation,
reveal, replacement, or lifecycle policy.

Candidate serialization occurs in isolated staging. A transformed section is
accepted only when its complete serialized length equals the authoritative
section size predicted by Minecraft's current chunk-payload boundary. Stale
identity, transformation failure, or length mismatch discards the candidate
and stages the complete authoritative section afresh. Preparation returns an
owned ordinary-byte representation before any destination mutation. Its outcome
is either `TRANSFORMED` or `AUTHORITATIVE`. Its `replacedPositions` are exactly
the section-local positions whose selected concrete state differs from the
authoritative state because an AntiXray replacement was applied; every other
position is authoritative at this representation boundary. An authoritative
outcome therefore exposes the whole section and has no replaced positions.

A separate append operation writes only those already selected bytes. It does
not validate identities, select fallback, reevaluate policy, or mutate lifecycle
state. Authoritative serialization or destination append failure propagates
because no further valid AntiXray fallback exists. A future outer lifecycle
coordinator must inspect the outcome, map authoritative positions to its own
residency-local subjects, and commit visibility before calling append. The
encoder does not own subjects or residency state.

The writer is inactive. It has no packet, Mixin, Fabric, player, residency,
disclosure-state, or production runtime integration.

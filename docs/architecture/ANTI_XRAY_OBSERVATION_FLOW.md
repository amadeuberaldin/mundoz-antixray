> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# MundoZ Observation Flow

## Historical design status

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md) supersedes this guide wherever it prescribes geometric observation,
broad fluid/transparency exposure, discovery history or additional protected targets.
The original design below is retained for reference, not as required future runtime
structure. The approved architecture is stateless, ore-only and event-driven.

The world state is authoritative.

Players never receive the world state directly.

Instead, they receive a player-specific representation.

---

World State
    |
    v
Observation Analysis
    |
    v
Observation Decision
    |
    v
Policy Evaluation
    |
    v
Representation Builder
    |
    v
Minecraft Adapter
    |
    v
Minecraft Packet
    |
    v
Client

---

# Responsibilities

## Observation

Determines which information belongs to the player's observable world.

## Policies

Apply gameplay and security rules.

Examples:

- AntiXray
- Admin View
- Spectator
- Future visibility optimizations

## Representation Builder

Builds a valid player representation.

The original world is never modified.

## Minecraft Adapter

Transforms the representation into Minecraft packet structures.

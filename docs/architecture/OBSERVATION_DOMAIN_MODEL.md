> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# MundoZ Observation Domain Model

## Historical design status

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md) supersedes this guide wherever it prescribes geometric observation,
broad fluid/transparency exposure, discovery history or additional protected targets.
The original design below is retained for reference, not as required future runtime
structure. The approved architecture is stateless, ore-only and event-driven.

## Purpose

Define concepts related to player-specific world representation.

The observation domain decides what information belongs
to an observer.

---

# Observer

Represents the entity receiving a world representation.

The observer is not limited to a normal player.

Examples:

- player;
- spectator;
- administrator;
- future observation systems.

---

# Observation Context

Represents the relationship between an observer
and world information.

Contains concepts such as:

- observer position;
- target position;
- environmental information;
- calculated observation facts.

The context provides information.

It does not decide observation.

---

# Observation Decision

Represents whether information belongs
to the observer representation.

Possible results:

- OBSERVED
- NOT_OBSERVED

Observation describes perception.

It is not a permission system.

---

# Policy

Policies apply additional rules.

Examples:

- AntiXray;
- Admin visibility;
- Gameplay restrictions.

Policies decide how observed information
should be represented.

---

# Representation

The final data sent to the observer.

The representation must:

- be valid;
- preserve world consistency;
- never modify the real world.

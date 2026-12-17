> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# MundoZ AntiXray Domain Entities

## Historical design status

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md) supersedes this guide wherever it prescribes geometric observation,
broad fluid/transparency exposure, discovery history or additional protected targets.
The original design below is retained for reference, not as required future runtime
structure. The approved architecture is stateless, ore-only and event-driven.

## Block Identity

Represents the identity of a block relevant to AntiXray rules.

The domain does not know Minecraft BlockState.

Examples:

- DIAMOND_ORE
- ANCIENT_DEBRIS
- GOLD_ORE

---

## Protected Block

Represents a block identity that requires visibility evaluation.

A protected block may be:

- hidden;
- visible;
- replaced temporarily.

Protection does not mean automatic hiding.

---

## Visibility Decision

Represents the result of evaluating visibility.

Possible decisions:

- VISIBLE
- HIDDEN
- REPLACE

---

## Replacement Block

Represents the safe block representation used when information is hidden.

Examples:

- STONE
- DEEPSLATE
- NETHERRACK

---

## Exposure Context

Represents the information required to decide visibility.

Contains concepts such as:

- block position;
- nearby blocks;
- player observation context.

The domain does not know how this information is collected.

---

## Block Position

Represents the location of a block in the world.

The domain does not know Minecraft BlockPos.

It only knows spatial information required by visibility rules.

---

## Visibility Rule

Represents a rule used to decide whether a protected block
should be visible.

Examples:

- exposed to air;
- exposed to fluids;
- close to player;
- hidden inside terrain.

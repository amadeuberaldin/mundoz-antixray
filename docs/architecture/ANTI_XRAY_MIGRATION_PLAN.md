> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# MundoZ AntiXray Migration Plan

## Current migration authority

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md) governs the V1-derived stateless migration. Modernize proven ore
adjacency gameplay with the approved target, lava/water and glass corrections.
Remove geometric and discovery-history requirements from the future runtime; retain
only demonstrated delivery safeguards. Existing Java remains unchanged in A1.

Follow the finite checkpoint order in
[Runtime Integration Readiness](ANTI_XRAY_RUNTIME_INTEGRATION_READINESS.md).
V1 remains active until separately approved exclusive activation. No merge of hiding
authorities, hot switch or automatic runtime fallback to V1 is authorized.

The original plan below is historical decomposition material. “Preserve behavior”
does not restore V1's rejected non-ore targets or its broad fluid/transparency rule,
and does not require retaining the superseded geometric V2 architecture.

## Goal (Historical)

Refactor the current AntiXray implementation into a domain-driven
architecture while preserving existing behavior.

The migration must happen incrementally.

---

# Migration Principles

## Preserve behavior first

The first objective is not to add features.

The first objective is to reproduce V1 behavior inside the new architecture.

---

# Current V1 Components

## AntiXrayBlocks

Current responsibility:

- classify protected blocks;
- identify hidden resources;
- identify replacement candidates.

Future responsibility:

- domain block visibility policies.

---

## AntiXrayObfuscator

Current responsibility:

- inspect chunk sections;
- decide replacements;
- mutate temporary section copy;
- write packet data.

Future responsibility:

Split into:

- domain decision service;
- Minecraft section adapter.

---

## AntiXrayRevealer

Current responsibility:

- detect exposed blocks after mining;
- send block updates.

Future responsibility:

Split into:

- Reveal use case;
- Minecraft packet sender.

---

## AntiXrayContext

Current responsibility:

- store active chunk transmission context.

Future responsibility:

Infrastructure-only context.

---

## Mixins

Current responsibility:

- intercept Minecraft packet creation.

Future responsibility:

Minecraft adapter layer.

---

# Migration Order

1. Create domain models.
2. Extract block classification rules.
3. Extract visibility decision logic.
4. Extract replacement strategy.
5. Create Minecraft adapters.
6. Replace old implementation gradually.
7. Remove legacy classes.

---

# Validation

Each migration step must:

- compile;
- keep server behavior;
- preserve anti-xray protection;
- avoid world modification.

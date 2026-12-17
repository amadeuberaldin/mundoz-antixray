> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# MundoZ AntiXray Protected Blocks

This document summarizes the approved future ore-only scope in
[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md). Exactly the 19 resource targets below qualify.
Current V1 and dormant V2 classifications have not yet been changed.

The list is based on the v1 implementation and refined
according to production experience.

---

# Protected Categories

## Resources

These blocks provide unfair advantages when revealed through xray.

Protected:

- COAL_ORE
- DEEPSLATE_COAL_ORE
- COPPER_ORE
- DEEPSLATE_COPPER_ORE
- IRON_ORE
- DEEPSLATE_IRON_ORE
- GOLD_ORE
- DEEPSLATE_GOLD_ORE
- REDSTONE_ORE
- DEEPSLATE_REDSTONE_ORE
- EMERALD_ORE
- DEEPSLATE_EMERALD_ORE
- LAPIS_ORE
- DEEPSLATE_LAPIS_ORE
- DIAMOND_ORE
- DEEPSLATE_DIAMOND_ORE
- NETHER_GOLD_ORE
- NETHER_QUARTZ_ORE
- ANCIENT_DEBRIS

Reason:

These resources affect progression and economy.

---

# Excluded Blocks

The approved future architecture excludes the following blocks (active V1 is unchanged):

## Lava

- LAVA, source and flowing states.

Lava is neither a protected target nor a qualifying exposure neighbor.

## Geode blocks

- AMETHYST_BLOCK
- BUDDING_AMETHYST
- AMETHYST_CLUSTER
- LARGE_AMETHYST_BUD
- MEDIUM_AMETHYST_BUD
- SMALL_AMETHYST_BUD
- CALCITE
- SMOOTH_BASALT

Reason:

They are part of natural exploration and should remain visually correct.

---

## Structure blocks

- TUFF_SLAB
- Trial-chamber structure blocks and ordinary building materials

Reason:

Structure-related blocks can also be used in player construction.

Hiding them damages normal gameplay.

---

# Migration Notes

The following blocks exist in V1 but are excluded from the approved future
protection scope (this documentation does not change code):

- LAVA
- AMETHYST_BLOCK
- BUDDING_AMETHYST
- AMETHYST_CLUSTER
- LARGE_AMETHYST_BUD
- MEDIUM_AMETHYST_BUD
- SMALL_AMETHYST_BUD
- CALCITE
- SMOOTH_BASALT
- TUFF_SLAB

This is an intentional behavior change based on production experience.

The v2 architecture preserves lessons learned from v1,
not every v1 implementation detail.

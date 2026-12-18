# ADR 0013 — Protect all approved ore resources

## Status

Accepted — December 17, 2026.

## Context

ADR 0012 established the V1-derived stateless
AntiXray architecture.

During implementation, the default protection
policy was restricted to ten ore identities.

The restriction was intended to reduce operational
work by excluding abundant or less valuable ores.

The remaining nine identities and their Minecraft
mappings were retained.

Four manual server experiments were subsequently
performed using Minecraft 26.2:

- Vanilla control.
- Stable V1.
- Stateless V2 with ten protected identities.
- Stateless V2-All with nineteen protected identities.

The V2-All experiment changed only the default
protection target map.

## Evidence

The experimental results are documented in:

[Experimental validation](../../validation/v2.0.0/README.md)

The measurements did not demonstrate a consistent
operational penalty from expanding the protection
policy.

The limited policy left abundant common ores
visible through Xray.

The complete policy produced a cleaner underground
representation comparable to V1.

Both stateless variants revealed ores during
normal mining without perceptible delay.

The complete policy may also discourage continued
Xray usage.

This deterrence effect remains a qualitative
hypothesis, not a measured behavioral outcome.

## Decision

Protect exactly the following nineteen ore identities
by default:

1. COAL_ORE
2. DEEPSLATE_COAL_ORE
3. COPPER_ORE
4. DEEPSLATE_COPPER_ORE
5. IRON_ORE
6. DEEPSLATE_IRON_ORE
7. GOLD_ORE
8. DEEPSLATE_GOLD_ORE
9. REDSTONE_ORE
10. DEEPSLATE_REDSTONE_ORE
11. LAPIS_ORE
12. DEEPSLATE_LAPIS_ORE
13. EMERALD_ORE
14. DEEPSLATE_EMERALD_ORE
15. DIAMOND_ORE
16. DEEPSLATE_DIAMOND_ORE
17. NETHER_GOLD_ORE
18. NETHER_QUARTZ_ORE
19. ANCIENT_DEBRIS

All protected identities belong to the RESOURCE
protection category.

Lava, structure blocks and ordinary building
materials remain outside the protection policy.

The existing exposure policy remains unchanged.

Lava does not constitute exposure.

Approved air, water and glass categories continue
to expose adjacent protected resources.

No additional persistent state, scanning mechanism,
configuration system or infrastructure abstraction
is introduced.

## Alternatives considered

### Retain ten protected identities

Rejected.

The observed operational measurements did not
establish a sufficiently clear benefit to justify
the reduced concealment coverage.

### Protect all nineteen approved identities

Accepted.

This provides the preferred functional behavior
without introducing architectural complexity.

### Introduce configurable protection targets

Deferred.

No configuration requirement currently justifies
the additional implementation and maintenance cost.

## Consequences

More ore positions may participate in initial
concealment and mutation-driven revelation.

Existing capacity and processing limits remain
unchanged.

The protection target policy remains isolated
within the domain.

Regression tests must reflect the complete
approved target set.

Existing negative tests must continue to verify
that unrelated blocks remain unprotected.

No universal performance equivalence is claimed.

## Relationship to previous decisions

This ADR supersedes only the restriction to ten
default protected identities recorded in ADR 0012
and subsequent implementation checkpoints.

All other accepted stateless architecture decisions,
invariants, operational limits and limitations
remain unchanged.

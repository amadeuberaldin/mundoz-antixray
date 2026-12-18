# AntiXray Rules

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md)
defines the stateless architecture.
[ADR 0013](decisions/0013-protect-all-ore-resources.md)
defines the complete default protection policy.

## Protection

- Protect exactly the nineteen approved ore identities.
- Do not protect lava, geode/structure blocks or ordinary building materials.
- Do not maintain persistent ore discovery or placement history.
- Apply the same domain protection policy to initial concealment,
  mutation admission and dynamic revelation.

## Exposure

- Exposure is an OR across six face-adjacent neighbors.
- Air variants, source/flowing water, ordinary/stained glass,
  ordinary/stained panes and tinted glass qualify.
- Source/flowing lava does not qualify and never vetoes another
  qualifying neighbor.
- Waterlogging qualifies only if the actual block independently
  belongs to an approved exposure category.
- Generic non-occlusion and nonempty fluid are insufficient.
- Known exposure takes precedence over unavailable evidence.
- Known out-of-height boundaries do not expose.

## Representation

- Never modify the authoritative Minecraft world.
- Recompute initial representation from current world state.
- Preserve valid private section serialization and native ownership.
- Use the approved section-local replacement priority.
- Apply only the accepted section-level authoritative fallback.
- Keep no discovery history or monotonic disclosure commitments.

## Dynamic revelation

- Admit only current protected face neighbors of relevant mutations.
- Process revelation through bounded local pending work.
- Evaluate fresh authoritative evidence before delivery.
- Respect native tracking, ownership and lifecycle boundaries.
- Do not introduce periodic ore scanning or geometric observation.
- Pending delivery work is not ore discovery history.

## Operational constraints

The supported execution contract, capacity limits, retry rules,
fallback behavior and accepted limitations are defined in the
[current architecture](ANTI_XRAY_ARCHITECTURE.md).

## Validation

The nineteen-target policy was selected following the
[experimental validation](../validation/v2.0.0/README.md)
performed on Minecraft 26.2.

The final artifact passed
[automated release validation](../validation/v2.0.0/RELEASE_VALIDATION.md).

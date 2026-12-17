> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# AntiXray Rules

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md) is authoritative for the approved future architecture.
These rules are not yet implemented; V1 remains active.

- Protect exactly the 19 ore targets listed in ADR 0012, including Ancient Debris.
- Do not protect lava, geode/structure blocks or ordinary building materials.
- Exposure is an OR across six face-adjacent neighbors: air variants, source/flowing
  WATER blocks, ordinary/stained glass, ordinary/stained panes and tinted glass.
- Source/flowing lava does not qualify and never vetoes another qualifying neighbor.
- Waterlogging qualifies only if the actual block independently belongs to an
  approved category. Neither nonempty fluid nor generic non-occlusion is sufficient.
- Recompute every chunk preparation from current world state, including resends.
- Keep no ore-discovery history or monotonic disclosure commitments.
- Process dynamic revelation through bounded local mutation work for appropriate
  tracking recipients. No periodic ore scanning or geometric observation.
- Never modify the authoritative world. Preserve valid private output and delivery
  ownership; pending delivery work is not discovery history.

Overload, unavailable-world-data and failed-delivery policies remain unresolved as
listed in ADR 0012. These rules do not invent fallback behavior.

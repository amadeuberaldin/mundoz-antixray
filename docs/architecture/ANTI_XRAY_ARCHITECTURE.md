# Stateless AntiXray architecture

A4.5b.2 establishes one operational implementation in the development artifact.
ADR 0012 and subsequent approved decisions define its policy. V1, version-selection
authority, geometric shadow diagnostics and migration adapters are retired.
Historical V1 remains at `v1.0.0` (`f6fafb4d32f77b6df56c82c87502c8b2e469129e`).
This development change does not authorize production deployment.

## Boundaries

Pure Java domain policies own protected identities, exposure evidence and replacement
priority. Application protection evaluation delegates to those policies. Minecraft
infrastructure owns authoritative access, private transformation, serialization,
mutation admission, pending work, eligibility, delivery and lifecycle. The Fabric
entrypoint registers only the operational lifecycle; six Mixins provide native boundaries.
There is no implementation-selection flag or fallback implementation.

## Policy

Exactly nineteen targets are protected by default, as approved by
[ADR 0013](decisions/0013-protect-all-ore-resources.md): coal, copper, iron,
gold, redstone, lapis, emerald and diamond ores and their deepslate variants,
Nether gold ore, Nether quartz ore and ancient debris.
Lava and all other block identities remain unprotected.
Configuration is not implemented.

Exposure is an OR over six faces: air variants, actual source/flowing water,
glass, stained glass, glass panes, stained panes and tinted glass. Lava and other
blocks do not expose. Waterlogging does not independently qualify an unapproved
block; approved panes remain exposing. No geometry, player distance or history
participates in exposure classification.

Known exposure takes precedence over unavailable evidence. Initial preparation
preserves an ore with insufficient evidence; dynamic evaluation retains unresolved
work while ownership is valid. Known out-of-height boundaries do not expose.

Replacement is selected once per participating section from the explicit fourteen
concrete-state priority in `DefaultReplacementPolicy`: stone; deepslate Y/X/Z;
netherrack; end stone; tuff; basalt Y/X/Z; blackstone; granite; diorite; andesite.
Palette availability is conservative and does not prove a state remains in use.

## Initial representation and integrity

Native chunk transmission determines distribution. Initial output uses exact native
tracking-view membership, including pending initial transmission, independently of
the dynamic eligibility radius. It validates active server/level ownership, live FULL
chunk identity, section ordering, player/connection identity, byte sizes and packet
backing-buffer association. Missing ownership rejects construction; it never selects
another implementation or whole-chunk authoritative recovery.

Section preparation reads authoritative neighbors without loading. It performs at
most one application-level position traversal, at most six adjacency reads per protected
position with early exposure termination, and zero or one lazy private section copy.
It recalculates private counts once and serializes privately before append. Minecraft's
internal copy/palette/count/serialization work is separate from those bounds.

Extraction, preparation, private serialization and append run synchronously on the
server thread, without yielding, pumping tasks or authoritative mutation callbacks.
Nested output is rejected; scope cleanup runs in finally. Native block-entity
`getUpdateTag` callbacks follow section extraction and remain untouched. Arbitrary
external callbacks that mutate terrain or pump tasks violate the supported contract;
there is no universal same-thread mutation or mod-compatibility guarantee.
No authoritative content snapshots, exhaustive freshness comparisons, hashes or
version registries are used. The transformation copy never modifies real terrain.

No targets, no replacement, no required substitutions, supported transformation
failure or incompatible transformed serialized size retain the approved section-level
authoritative behavior. Structural violations, authoritative serialization failures,
append failures and native handoff failures propagate as before. There is no chunk
recovery queue, historical debt, protection bypass or guarantee of a later resend.

## Revelation and ownership

A successful storage transition admits only non-exposing to exposing changes.
Canonical no-ops, same-block property changes and irrelevant exposure categories
are rejected before candidate work. At most six face neighbors are read, only current
protected ores admitted, and no origin position is added solely because it changed.
Direct piston writes consume an exact level/position marker before storage, including
no-ops. Nested contexts restore in finally; indirect secondary mutations remain eligible.
Native storage executes once and its result/exceptions are preserved; admission failure
cannot turn an already completed native mutation into a fabricated native failure.

Operational attachments provide exact lifetime ownership, not version selection.
ACTIVE, FAILED and CLOSED semantics, terminal failure and server-thread restrictions
remain. Revelation state is created lazily. Native chunk unload/FULL loss, level removal
and shutdown clear obsolete work; replacement chunks inherit no pending history.

Existing mutation-originated candidates become eligible within an inclusive 20-block
3D distance from a block center to any current native tracking player. Movement creates
no terrain scan. Fresh evaluation and delivery share one synchronous operation; no
positive evidence is retained as future authorization. Applicable tracking recipients
receive positional updates, including recipients beyond 20 blocks; pending initial
transmissions are excluded from revelation recipients.

| Shared operational limit | Value |
| --- | ---: |
| Reserved positions per server / level / chunk | 8192 / 4096 / 512 |
| Candidate examinations / evaluations per server tick | 256 / 64 |
| Attempt-status checks per server tick | 256 |
| Delivery attempts / attempt deadline | 2 / 40 server ticks |

Claims reserve capacity, preserve newer arrivals and settle independently. Distant
work has no age expiration. Capacity exhaustion explicitly rejects new work without
eviction and records aggregate counts. Retry uses fresh state; disappearing recipients
before handoff retain work without consuming an attempt. Partial/failed delivery consumes
an attempt, with one retry. Conclusive non-protection/non-exposure completes work;
insufficient evidence remains pending. Late callbacks cannot settle newer attempts.
Deadline buckets are independent of status polling: exceptional same-tick expiration
can process up to the capacity-derived 8192 outstanding candidate attempts. This accepted
bound and worst-case recipient fanout were not measured during A5.
Position budgets are not CPU or network bounds independent of player count.

## Accepted limitations

Ordinary notified updates synchronize the changed position and may disclose an enclosed
ore. Silent writes are not automatically synchronized. Exposure ending before deferred
evaluation is not reconstructed. No discovery history, immediate re-hiding, periodic
repair scan, persistent ore inventory or piston genealogy exists. Rejected overload work
and exhausted delivery retries may remain visually stale until later relevant work or
fresh chunk output. Section fallback favors valid representation over perfect concealment.
Single-player functional validation and exploratory operational measurements
are documented in [A5 validation](../validation/v2.0.0/README.md).
No causal performance improvement, statistical equivalence, multiplayer scalability
or production readiness is claimed.

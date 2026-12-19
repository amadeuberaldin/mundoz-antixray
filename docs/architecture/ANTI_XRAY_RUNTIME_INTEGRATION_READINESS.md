# Runtime integration readiness

## Current status

Version 2.0.1 targets Minecraft 26.3.

The stateless V2 implementation is the sole active
AntiXray implementation. The V1-to-V2 architectural
migration is complete.

Automated and isolated functional validation of the
Minecraft 26.3 migration has been completed.

Production deployment requires separate owner approval.

## Completed validation

### Minecraft 26.2

Version 2.0.0 completed automated release validation.

Historical functional observations and exploratory
performance measurements remain available in:

- [Experimental validation](../validation/v2.0.0/README.md)
- [Release validation](../validation/v2.0.0/RELEASE_VALIDATION.md)

These measurements do not describe Minecraft 26.3.

### Minecraft 26.3

Version 2.0.1 completed:

- 563 automated tests across 33 suites;
- installed mutation and piston transformation audits;
- installed chunk output transformation audits;
- negative fixtures for missing and duplicate targets;
- isolated real-client gameplay validation;
- controlled shutdown and restart;
- validated artifact and evidence preservation.

See [Release validation](../validation/v2.0.1/RELEASE_VALIDATION.md)
and [Validation evidence](../validation/v2.0.1/evidence/README.md).

## Architectural contracts

Preserve authoritative world storage, valid client-visible
representations, synchronous chunk construction, native
packet handoff, exact runtime ownership and lifecycle,
non-loading terrain acquisition and bounded revelation work.

The approved protection policy and accepted limitations
remain defined by [architecture](ANTI_XRAY_ARCHITECTURE.md)
and [rules](ANTI_XRAY_RULES.md).

## Remaining deployment validation

The current evidence does not establish:

- compatibility with the complete production mod set;
- proxy and Bedrock client compatibility;
- multiplayer scalability;
- measured revelation latency;
- comparative Minecraft 26.3 performance;
- visual gameplay persistence after server restart.

Deployment validation must address the intended environment,
including overload, recipient fanout, deadline bursts,
legitimate mining latency, ordinary-update disclosure,
unavailable evidence, section fallback and external
callback compatibility.

Current limits are approved experimental values,
not measured optima.

Additional validation scope requires owner approval.
Historical artifacts and worlds require controlled
compatibility validation before rollback or deployment.

## Build verification

Run:

    ./gradlew clean build mutationMixinAudit chunkOutputMixinAudit

Follow the [Minecraft upgrade guide](../maintenance/MINECRAFT_VERSION_UPGRADE.md)
when changing the native Minecraft environment.

Historical shadow tasks and legacy implementation
selection are no longer part of the project.

Prior integration checkpoints remain available in
[historical evidence](history/ANTI_XRAY_RUNTIME_INTEGRATION_READINESS.md)
and Git history.

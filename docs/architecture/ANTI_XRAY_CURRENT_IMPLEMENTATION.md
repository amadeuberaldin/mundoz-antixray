# Current stateless implementation

The sole implementation is `2.0.1`, targeting Minecraft 26.3. Its policy, bounds, supported
execution contract and accepted limitations are defined in [architecture](ANTI_XRAY_ARCHITECTURE.md).

| Responsibility | Production implementation |
| --- | --- |
| Protected identities and policy | `DefaultBlockProtectionRule`, `ProtectionEvaluationService`, `BlockIdentityMapper` |
| Exposure evidence | `AdjacencyExposurePolicy`, `MinecraftExposureBlockClassifier` |
| Replacement selection and concrete mapping | `DefaultReplacementPolicy`, `MinecraftSectionReplacementCandidateSource`, `ReplacementRepresentationMapper` |
| Authoritative non-loading access | `MinecraftAuthoritativeAdjacencyAccess` |
| Lazy section preparation and private serialization | `MinecraftAdjacencySectionPreparer`, `MinecraftSectionRepresentationWriter`, `MinecraftSerializedSection` |
| Native output scope and integrity | `MinecraftChunkOutputCoordinator` |
| Exact lifetime ownership | `MinecraftRepresentationRuntimeAccess`, attachment and server/level runtime owners |
| Storage transition and piston origin | `MinecraftRepresentationMutationCoordinator`, `MinecraftPistonMutationContext` |
| Protected-only admission | `MinecraftMutationRevelationAdmission` |
| Pending reservations and claims | `MinecraftPendingRevelationWork` |
| Eligibility / fresh evaluation / delivery | `MinecraftProximityRevelationEligibility`, `MinecraftLocalRevelationEvaluator`, `MinecraftStatelessRevelationDelivery` |
| Shared servicing, retries and deadlines | `MinecraftStatelessRevelationRuntime`, `MinecraftRevelationLimits` |
| Native lifecycle | `MinecraftServerRepresentationLifecycleCoordinator` |

`MundoZAntiXrayMod` registers only the lifecycle coordinator. There is no block-break
revelation callback, shadow experiment, version selector or legacy implementation.
The retained Mixins are `MinecraftServerMixin`, `LevelChunkMutationMixin`,
`PistonBaseMutationMixin`, `PistonFinalizationMutationMixin`, `PlayerChunkSenderMixin`
and `ClientboundLevelChunkPacketDataMixin`.

Historical checkpoint evidence is retained in [history](history/ANTI_XRAY_CURRENT_IMPLEMENTATION.md)
and Git; its former activation blockers and class inventories do not describe this revision.

## Minecraft 26.3 integration adaptations

Version 2.0.1 preserves the stateless architecture and
nineteen-target protection policy introduced in 2.0.0.

The domain and application layers remain unchanged.

MinecraftChunkOutputCoordinator uses the current
ClientboundLevelChunkWithLightPacket accessors:

- x()
- z()
- chunkData()

Packet ownership, section order, serialized size,
backing-buffer identity and native handoff contracts
remain unchanged.

PistonFinalizationMutationMixin intercepts the native
finalTick invocation of:

    Level.setBlockAndUpdate(BlockPos, BlockState)

Direct piston mutation exclusion remains applicable.
Original operation invocation and context cleanup
are preserved.

Related integration tests cover the current packet,
light and block-entity APIs.

Installed transformation audits verify native interception
targets and reject missing or duplicate targets.

See [Minecraft 26.3 release validation](../validation/v2.0.1/RELEASE_VALIDATION.md)
for migration results and validation boundaries.

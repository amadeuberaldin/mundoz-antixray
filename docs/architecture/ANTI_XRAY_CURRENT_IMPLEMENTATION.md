# Current stateless implementation

The sole implementation is `2.0.0`, targeting Minecraft 26.2. Its policy, bounds, supported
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

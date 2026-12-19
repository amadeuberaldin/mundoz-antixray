# MundoZ AntiXray

Server-side Fabric AntiXray for Minecraft 26.3. The `2.0.1`
artifact has one stateless implementation; it modifies outgoing representations,
never authoritative world storage. No client installation is required.

Initial chunk transmission conceals enclosed default protected ores using approved
terrain states. All nineteen ore identities are protected by default: coal,
copper, iron, gold, redstone, lapis, emerald and diamond ores (including
deepslate variants), Nether gold ore, Nether quartz ore and ancient debris.
Six-face air, water and approved glass/pane adjacency exposes ores;
lava does not.

Relevant mutations enqueue only adjacent protected ores. Existing pending work becomes
eligible within 20 blocks of a tracking player, then fresh authoritative exposure
results are shared with applicable native trackers. There is no periodic terrain scan,
legacy 729-position break scan, discovery history or version-selection setting.

## Build and release validation

Requires Java 25.

Current development environment:

- Minecraft 26.3
- Fabric Loader 0.20.1
- Fabric API 0.169.0+26.3
- Fabric Loom 1.19.7
- Gradle 9.8.0

Build and validate:

    ./gradlew clean build mutationMixinAudit chunkOutputMixinAudit

Version 2.0.1 passed 563 automated tests across 33 test suites,
with no failures, errors or skipped tests. Both installed
Mixin audits passed.

The final artifact underwent isolated real-client functional
validation on Minecraft 26.3.

The migration preserved the domain and application layers.
Only two production Java files required native API adaptations.

The validated server used `-Djoml.nounsafe=true` to select
the JOML NIO memory implementation.

The previous FreeType repository workaround is no longer
required in the validated Minecraft 26.3 build environment.

The nineteen-target policy remains unchanged from version 2.0.0.

Production deployment has not yet been approved. Stable V1 remains
available independently at tag `v1.0.0` (`f6fafb4d32f77b6df56c82c87502c8b2e469129e`).

No new comparative performance benchmark was performed.
No causal performance improvement, statistical equivalence or
multiplayer scalability is claimed.

## Documentation

- [Minecraft 26.3 release validation](docs/validation/v2.0.1/RELEASE_VALIDATION.md)
- [Minecraft 26.3 validation evidence](docs/validation/v2.0.1/evidence/README.md)
- [Minecraft 26.2 release validation](docs/validation/v2.0.0/RELEASE_VALIDATION.md)

- [Protected block catalog](docs/architecture/ANTI_XRAY_PROTECTED_BLOCKS.md)
- [Current protection rules](docs/architecture/ANTI_XRAY_RULES.md)
- [Experimental validation and results](docs/validation/v2.0.0/README.md)
- [Final protection policy decision](docs/architecture/decisions/0013-protect-all-ore-resources.md)

- [Architecture, limits and accepted limitations](docs/architecture/ANTI_XRAY_ARCHITECTURE.md)
- [Current components](docs/architecture/ANTI_XRAY_CURRENT_IMPLEMENTATION.md)
- [Runtime flow](docs/architecture/ANTI_XRAY_RUNTIME_FLOW.md)
- [Readiness and remaining validation](docs/architecture/ANTI_XRAY_RUNTIME_INTEGRATION_READINESS.md)
- [Build and Minecraft upgrade guidance](docs/maintenance/MINECRAFT_VERSION_UPGRADE.md)

Ordinary block updates can disclose enclosed ores. Missing evidence, bounded overload,
delivery exhaustion and approved section fallback may reduce concealment or delay visual
updates. Arbitrary external callbacks that invalidate synchronous construction are outside
the supported compatibility boundary. Consult the architecture before deployment.

## License

All Rights Reserved.

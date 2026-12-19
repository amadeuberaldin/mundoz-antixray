# Minecraft Version Upgrade Notes

## 26.1.x → 26.2

Validated components:

- LevelChunkSection.write
- LevelChunkSection.copy
- PalettedContainer
- ClientboundLevelChunkPacketData

Known risk areas:

- chunk serialization;
- palette handling;
- packet structure.

Investigation result:

The public API signatures remained compatible.

No direct mapping incompatibility was found during migration analysis.

## Plain JUnit Minecraft Bootstrap

Tests that directly reference vanilla registry objects such as `Blocks`
do not run through the normal Minecraft launcher lifecycle.

Initialize Minecraft before any static field references `Blocks.*`:

```java
SharedConstants.tryDetectVersion();
Bootstrap.bootStrap();
```

The order is required.

`SharedConstants.tryDetectVersion()` establishes the current game version.
Registry bootstrap may initialize data fixers, which require that version.
Calling `Bootstrap.bootStrap()` first can fail with:

```text
IllegalStateException: Game version not set
```

`Bootstrap.bootStrap()` then initializes the built-in registries and their
dependent vanilla classes. Referencing `Blocks` before bootstrap can fail with:

```text
IllegalArgumentException: Not bootstrapped
```

Place this setup before static mappings or fixtures that access `Blocks.*`.
The sequence is an internal Minecraft lifecycle requirement and must be
revalidated during version upgrades.

## Stateless native boundaries

Revalidate all six registered Mixins when upgrading Minecraft: exact section write,
piston movement/finalization call counts, server attachment, scoped chunk construction,
section extraction and native packet handoff. Installed mutation and chunk-output audits
include missing/duplicate target rejection; preserve their native argument/result/exception
assertions. Lifecycle regression tests cover startup, unload, FULL loss and shutdown.

Check `getChunkNow` remains non-loading, FULL availability semantics, tracking-view
membership for initial sends (including pending transmission), and native tracker exclusion
of pending initial transmission for revelation. Verify synchronous extraction, section
ordering, exact serialized size, backing-buffer identity and private copying. Native
block-entity `getUpdateTag` callbacks remain untouched; arbitrary external terrain mutation
or task pumping during construction is unsupported. Historical geometric traversal APIs
are no longer runtime dependencies.

## Historical Minecraft 26.2 Mojang FreeType resolution

The following repository configuration describes Minecraft 26.2.
It is retained as historical troubleshooting guidance, not as
the current Minecraft 26.3 build configuration.

Minecraft requires `org.lwjgl:lwjgl-freetype:3.4.1-mojang-2.15.0.3`, a Mojang
build unavailable from Maven Central. `build.gradle` routes this exact coordinate,
including classifiers, to the official `https://libraries.minecraft.net/`
repository. All other `org.lwjgl` coordinates remain on Maven Central; unrelated
dependencies and plugin repositories retain their existing routing.

Loom 1.14.10's `forceLWJGLFromMavenCentral` otherwise installs a group-wide
exclusive repository rule, which conflicts with a separate exact-version rule.
The build declares the `MavenCentralLWJGL` repository before Loom configures
libraries, using Gradle's public repository/content APIs. Loom recognizes that
repository name and skips installing its competing rule. One exclusive group
rule then combines Central (excluding only the exact Mojang FreeType version)
and Mojang (including only that version). This name-based coordination is specific
to the installed Loom behavior and must be reviewed on upgrades.

The standard command is `./gradlew clean build`, without an external initialization
script. No dependency, toolchain or mod versions, integrity mechanisms or runtime
behavior are changed. Historical checkpoint records using
`/tmp/a22c-mojang-lwjgl.init.gradle` remain workaround-assisted evidence.

On upgrades, review the FreeType coordinate and Loom repository setup before
retaining or removing this rule. Verify fresh resolution and repository origin
with `--info`; a warm cache alone does not prove routing. Before temporarily
moving affected cache entries, ensure no Gradle work is accessing them, preserve
only the affected version's artifacts and descriptors, and retain the backup
until retrieved bytes match official Mojang checksum evidence. Do not clear the
entire cache. This verifies the affected dependency, not a completely fresh
machine: network access, repository availability and the normal Java 25/toolchain
environment remain prerequisites.

## Minecraft 26.3 migration lessons

The migration from v2.0.0 to v2.0.1 required changes
to only two production Java files. Domain and application
production and test files remained unchanged.

See [Release validation](../validation/v2.0.1/RELEASE_VALIDATION.md).

### Dependency configuration

Use gradle.properties as the central version configuration
for Minecraft, Fabric Loader, Fabric API, Loom and the mod.

Expected Mixin and MixinExtras audit versions are also
centralized there.

Update the Gradle wrapper when required by Loom and Java.

Verify generated fabric.mod.json metadata after resource
expansion.

### Current FreeType resolution

Minecraft 26.3 requires:

    org.lwjgl:lwjgl-freetype:3.4.3-mojang-2.15.0

Loom 1.19.7 successfully resolved the affected dependency
without the historical repository routing workaround.

The controlled resolution experiment confirmed downloads
of the POM, Java JAR and Linux native JAR from Mojang.

Retain the cache preservation and repository verification
procedure described in the historical section.

Do not reintroduce repository workarounds without
reproducing the current resolution failure.

### Native API inspection

Inspect the installed Minecraft classes and bytecode.
Verify invocation owners, descriptors, cardinality and
native operation semantics.

Inspect the APIs of returned objects as well as direct
integration methods.

Minecraft 26.3 changed chunk packet accessors to
record-style methods, including x(), z() and chunkData().

Related light packet and block-entity APIs also changed.

The piston finalTick native invocation changed from
Level.setBlock(BlockPos, BlockState, int) to
Level.setBlockAndUpdate(BlockPos, BlockState).

Preserve the native operation and existing interception
contracts when adapting signatures.

### Audit environment

Keep expected installed versions synchronized with
the Gradle configuration.

AuditEnvironment is a test-only helper for shared
environment verification and child JVM configuration.

Ensure child audit processes receive required JVM
properties.

Verify test-only helpers are absent from the production JAR.

### JOML memory access

The validated Minecraft 26.3 environment uses:

    -Djoml.nounsafe=true

This selects the JOML NIO memory implementation instead
of its Unsafe implementation.

Supply the property before JOML initialization.

The property is configured for Gradle tests, JavaExec
verification tasks, child transformation audit processes
and the isolated validation server.

The production mod must not silently modify global JVM
properties or replace Minecraft dependencies.

Evaluate the server launch argument explicitly before
deployment.

Do not confuse implementation selection with warning
suppression.

The performance impact of selecting NIO has not been
independently measured.

### Validation sequence

Use focused tests while investigating specific failures.

After completing a Minecraft migration, execute:

    ./gradlew clean build mutationMixinAudit chunkOutputMixinAudit

Inspect test totals, positive transformation results,
negative fixtures and compiler diagnostics.

Avoid redundant complete builds when the final
validation command already covers the required checks.

Record the artifact checksum before functional validation.

Use an isolated server and the exact validated artifact.

Select gameplay scenarios according to the affected
runtime contracts and approved protection rules.

Record observed behavior and unverified scenarios
separately.

Preserve evidence before another clean build or removal
of experimental directories.

Documentation-only changes do not require rebuilding
an otherwise unchanged validated artifact.

### Release evidence

Create a version-specific directory under docs/validation.

Preserve historical validation reports.

Record dependency versions, native adaptations,
architectural preservation, automated results,
functional observations, artifact identity and
validation limitations.

Preserve original evidence privately and sanitize
public copies before publication.

Do not infer performance improvements or production
readiness solely from successful validation.

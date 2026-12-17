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

## Observation Path APIs

The inactive observation collector depends on these Minecraft 26.2 behaviors:

- `ServerPlayer.getCamera()` returns the player when no alternate camera is
  active and the camera entity otherwise;
- `Entity.getEyePosition()` returns the current, non-interpolated eye origin;
- `BlockGetter.traverseBlocks()` visits voxel cells in origin-to-target order
  and includes endpoint cells;
- `ServerChunkCache.getChunkNow()` returns an already-loaded chunk or `null`
  without requesting generation;
- `LevelHeightAccessor.isOutsideBuildHeight()` identifies invalid vertical
  positions before state access.

The collector excludes its exact target `BlockPos` instead of depending on
endpoint bias inside `traverseBlocks`. It uses traversal only for cell order;
block behavior still comes from `MinecraftObservationPathClassifier`.

Minecraft upgrades must revalidate method availability, traversal ordering,
endpoint behavior, mutable `BlockPos` callback reuse, camera fallback, and
non-loading chunk access before enabling observation integration.

## Minecraft 26.2 Mojang FreeType resolution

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

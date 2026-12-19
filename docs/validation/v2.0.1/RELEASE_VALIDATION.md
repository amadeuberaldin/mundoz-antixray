# MundoZ AntiXray 2.0.1 — Release Validation

## 1. Migration objective

Migrate the stateless MundoZ AntiXray 2.0.0 implementation
from Minecraft 26.2 to Minecraft 26.3 while preserving
the approved protection policy, architectural boundaries,
runtime contracts and accepted limitations.

This release introduces no new gameplay features.

## 2. Target environment

| Component | Previous | Current |
| --- | --- | --- |
| MundoZ AntiXray | 2.0.0 | 2.0.1 |
| Minecraft | 26.2 | 26.3 |
| Fabric Loader | 0.19.3 | 0.20.1 |
| Fabric API | 0.149.2+26.2 | 0.169.0+26.3 |
| Fabric Loom | 1.14.10 | 1.19.7 |
| Gradle | 9.2.1 | 9.8.0 |
| Java | 25 | 25 |
| JUnit | 5.11.4 | 5.11.4 |
| Mockito | 5.20.0 | 5.20.0 |

The installed transformation environment includes:

- Sponge Mixin 0.17.5+mixin.0.8.7
- MixinExtras 0.5.5

## 3. Architectural preservation

The migration baseline contains 44 production Java files.

Only two production Java files required modification:

- MinecraftChunkOutputCoordinator.java
- PistonFinalizationMutationMixin.java

The affected production Java files represent approximately
4.55 percent of the production Java file inventory.

No domain or application production files were modified.
No domain or application test files were modified.

Git comparison against v2.0.0 confirmed that these
directories remain unchanged.

The nineteen-target protection policy remains unchanged.

No new production abstraction, discovery history,
persistent player representation or terrain mutation
mechanism was introduced.

The authoritative Minecraft world remains unmodified
by AntiXray representation processing.

## 4. Minecraft API adaptations

### 4.1 Chunk packet accessors

ClientboundLevelChunkWithLightPacket now exposes
record-style accessors.

Production adaptations:

- getX() -> x()
- getZ() -> z()
- getChunkData() -> chunkData()

Related integration tests were adapted to the current
chunk, light and block-entity packet APIs.

The existing output integrity checks remain in place:

- exact connection, level and chunk ownership;
- complete section traversal;
- exact serialized size;
- packet coordinate validation;
- backing-buffer identity;
- single native packet handoff.

No new serialization strategy was introduced.

### 4.2 Piston finalization

The native finalTick interception target changed from:

    Level.setBlock(BlockPos, BlockState, int)

to:

    Level.setBlockAndUpdate(BlockPos, BlockState)

The wrapper and its transformation audit were adapted
to the new native signature.

Exact target cardinality, original operation invocation
and context cleanup remain enforced.

The direct piston mutation exclusion defined by ADR 0012
remains unchanged.

## 5. Build environment

### 5.1 Dependency resolution

Minecraft 26.3 requires:

    org.lwjgl:lwjgl-freetype:3.4.3-mojang-2.15.0

The repository-specific workaround required by
Minecraft 26.2 and Loom 1.14.10 was removed.

A controlled dependency resolution experiment temporarily
removed the affected version's cached artifacts and
metadata while preserving the original files.

Resolution with Loom 1.19.7 succeeded in 62 seconds.

The complete resolution log confirms that the POM,
Java artifact and Linux native artifact were downloaded
from the official Mojang library repository.

Official SHA-1 reference values were preserved for the
Java artifact, Linux native artifact and POM.

The experiment validates resolution of the affected
dependency in the tested environment, not a completely
fresh Gradle installation or every supported platform.

### 5.2 JOML memory implementation

JOML 1.10.9 previously accessed terminally deprecated
sun.misc.Unsafe functionality.

The verification environment now uses:

    -Djoml.nounsafe=true

A diagnostic probe confirmed selection of
org.joml.MemUtil$MemUtilNIO instead of the Unsafe
implementation.

Focused tests also passed with Unsafe memory access
explicitly denied by the JVM.

The permanent configuration applies the JOML property
to Gradle tests, JavaExec verification processes and
the child transformation audit processes.

The isolated validation server used the same property.

This selects a different memory implementation.
It does not merely suppress the deprecation warning.

The production mod does not globally modify JVM
properties or replace the Minecraft JOML dependency.

The performance impact of this memory implementation
change has not been independently measured.

### 5.3 Compiler diagnostics

Unchecked and deprecation compiler diagnostics are enabled.

An unchecked generic varargs operation in an integration
test was replaced with equivalent sequential stubbing.

The final validation reported no Java compiler warnings
or JOML Unsafe warnings.

A JVM class-sharing warning remains in the test environment.

### 5.4 Verification configuration

Expected Minecraft, Fabric Loader, Fabric API, Mixin
and MixinExtras versions are supplied through centralized
Gradle properties.

The test-only AuditEnvironment helper shares the
environment validation and child JVM configuration.

Minecraft and loader metadata are expanded from the
same Gradle version configuration.

AuditEnvironment is not included in the production JAR.

## 6. Automated validation

Validation command:

    ./gradlew clean build mutationMixinAudit chunkOutputMixinAudit --console=plain

| Verification | Result |
| --- | --- |
| Build | SUCCESSFUL |
| Test suites | 33 |
| Tests | 563 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |
| Mutation Mixin audit | PASSED |
| Chunk output Mixin audit | PASSED |
| Piston audit | PASSED |
| Elapsed wall time | 198.830 seconds |

The installed audits exercised Minecraft 26.3
transformations, including negative fixtures for
missing and duplicate interception targets.

The piston audit verified six wrappers and fourteen
native call sites.

The chunk output audit retained native packet
construction, section serialization, packet handoff
and lifecycle verification.

## 7. Functional validation

### 7.1 Environment

Validation was performed on December 19, 2026,
using an isolated Minecraft 26.3 Fabric server.

The server contained only Fabric API and the final
MundoZ AntiXray 2.0.1 candidate.

Configuration:

- Java 25.0.5.1
- Initial heap: 2 GiB
- Maximum heap: 4 GiB
- View distance: 16
- Simulation distance: 10
- Online authentication enabled
- Whitelist enabled
- JOML NIO implementation selected
- Newly generated validation world
- One participating player

The production Survival server was not modified.

### 7.2 Gameplay observations

The owner performed manual validation using a real
Minecraft client with Xray enabled.

Observed scenarios included:

- initial connection and chunk transmission;
- surface exploration;
- vertical and horizontal Overworld mining;
- vertical and horizontal Nether mining;
- TNT-assisted Nether excavation;
- revelation following adjacent block removal;
- exposure through water and glass;
- concealment after reconnecting with lava adjacency;
- revelation after modifying lava and glass adjacency;
- direct sticky piston mutation behavior.

No visual chunk corruption was reported.

Protected ores were observed to remain concealed
until qualifying exposure occurred.

Revelation during mining was reported to work normally.

These observations are qualitative and do not establish
a measured revelation latency or exhaustive manual
coverage of all nineteen protected identities.

### 7.3 Accepted piston limitation

Direct sticky piston movement did not trigger
revelation of an adjacent concealed ore.

Subsequent qualifying block removal revealed the ore.

This behavior is consistent with the existing direct
piston mutation exclusion.

The owner explicitly retained this policy because
large piston-based machines are common in the intended
production environment.

No change to ADR 0012 was approved.

### 7.4 Lava and representation lifecycle

Lava does not qualify as exposure evidence.

The owner confirmed concealment after reconnecting
and subsequent revelation when qualifying exposure
was restored.

The implementation does not dynamically re-conceal
previously disclosed ores.

This remains an accepted stateless representation
limitation, not a new migration regression.

### 7.5 Shutdown and restart

The first server session ended with a controlled
shutdown and exit code 0.

The server was restarted using the same world
and unchanged mod artifacts.

The second startup successfully initialized
AntiXray and loaded the existing world.

The second session also ended with exit code 0.

Both shutdowns reported saving the Overworld,
Nether and End.

No player connection was recorded during the
second session.

Post-restart visual persistence and gameplay
behavior were therefore not independently verified.

## 8. Runtime diagnostics

The first session recorded:

- two handleDisconnection warnings associated
  with rejected whitelist connections;
- fourteen informational corrective block
  resend messages.

No visual defect was reported in association with
the corrective resend messages.

Their underlying cause was not established.

The second session contained no matching warning,
error, fatal, exception or Unsafe diagnostic entries.

No new benchmark or controlled comparison was
performed to attribute runtime costs to AntiXray.

## 9. Validated artifact

Filename:

    mundoz-antixray-2.0.1.jar

Size:

    135694 bytes

SHA-256:

    8347a78055071a48ddf247ad7d02f19e11b7136a064f57d6631ab06c4ed435c7

The artifact checksum remained unchanged throughout
functional validation, restart and evidence archival.

The exact validated artifact was preserved independently
of the experimental server directory.

Original evidence remains in the owner's local archive.
Public evidence must be sanitized before publication.

The local archive is not an independent physical backup.

## 10. Validation boundaries

This release validation does not establish:

- production deployment approval;
- multiplayer scalability;
- compatibility with every external mod;
- compatibility with every client or proxy configuration;
- exhaustive manual coverage of every protected ore;
- measured revelation latency;
- causal performance improvement;
- statistical equivalence with earlier releases;
- visual persistence after server restart.

Previously accepted architectural limitations remain
applicable.

The Minecraft 26.2 experimental performance results
remain historical evidence and must not be presented
as measurements of Minecraft 26.3.

## 11. Development process

The Minecraft 26.3 migration was conducted through
owner-executed terminal commands and ChatGPT assistance.

No Codex execution tokens were used for this migration.

The migration preserved the existing domain and
application architecture while adapting the native
Minecraft integration boundaries.

Historical v2.0.0 validation remains available in
the preceding release validation directory.

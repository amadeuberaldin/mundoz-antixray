# MundoZ AntiXray 2.0.0 — Release Validation

## Target environment

| Component | Version |
| --- | --- |
| MundoZ AntiXray | 2.0.0 |
| Minecraft | 26.2 |
| Java | 25 |
| Fabric Loader | 0.19.3 |
| Fabric API | 0.149.2+26.2 |
| Fabric Loom | 1.14.10 |
| Gradle | 9.2.1 |

## Final protection policy

The official implementation incorporates the exact nineteen-target
policy used in the V2-All experimental build.

The production Java change consists of nine additional entries in
DefaultBlockProtectionRule.

No production infrastructure or Mixin changes were required.

Seven test classes were updated to reflect the approved policy
while preserving positive and negative coverage.

## Validation command

    ./gradlew clean build mutationMixinAudit chunkOutputMixinAudit --console=plain

## Results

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
| Gradle tasks executed | 9 |
| Elapsed wall time | 204.817 seconds |

The piston audit verified all six wrappers, fourteen call sites,
and rejection of missing or extra targets.

The mutation Mixin audit verified installed Minecraft 26.2
transformations and rejection of missing or duplicate targets.

The chunk output Mixin audit verified installed Minecraft 26.2
transformations and rejection of missing or duplicate section
and handoff targets.

## Release artifact

Filename:

    mundoz-antixray-2.0.0.jar

SHA-256:

    0a9eb65172c8ff9e9854db4d45ece859bb219bd7b63dd97f71960aed4b3c5242

Reported size: 132 KiB.

## Build warnings

The build reported unchecked Java operations in an integration test,
deprecated sun.misc.Unsafe usage by JOML, and a JVM class-sharing warning.

These warnings did not prevent successful compilation, testing
or installed Mixin auditing.

## Validation boundaries

The experimental measurements and functional observations are
documented separately in README.md in this directory.

The final release artifact passed automated validation.
The gameplay experiments used the earlier V2-All experimental
artifact with the identical default protection policy.

The final release artifact itself has not undergone a separate
gameplay benchmark.

No production deployment approval, causal performance improvement,
statistical equivalence or multiplayer scalability is established
by this validation.

## Development resources

The A5 experimental validation and release preparation were
conducted through owner-executed terminal commands and ChatGPT
assistance, without using Codex execution tokens.

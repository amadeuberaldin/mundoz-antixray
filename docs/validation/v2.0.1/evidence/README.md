# MundoZ AntiXray 2.0.1 — Validation Evidence

This directory contains evidence collected during the
Minecraft 26.3 migration and release validation.

See [Release Validation](../RELEASE_VALIDATION.md)
for the complete validation report and its limitations.

## Automated validation

- AUTOMATED_TEST_RESULTS.md: summary extracted from
  the 33 original JUnit XML result files.
- audits/mutation/: 15 transformation audit logs.
- audits/chunk-output/: 5 transformation audit logs.

The original automated results contain 563 tests,
with zero failures, errors or skipped tests.

The audit directories contain two installed-environment
logs and eighteen deliberately invalid fixtures.

The negative fixtures intentionally introduce missing
or duplicate interception targets.

Errors recorded in these negative fixtures are expected.
The parent audits verify that the invalid transformations
are rejected.

These logs must not be interpreted as production server
failures.

## Functional validation

- console-first-session.log: initial startup,
  gameplay validation and controlled shutdown.
- console-restart.log: restart and controlled shutdown.
- java-version.txt: Java runtime identification.
- server.properties: sanitized validation configuration.
- start-validation.sh: validation JVM configuration.
- start-time.txt: initial validation start time.
- mod-checksums.txt: checksums of the tested mod artifacts.
- world-before-restart.sha256: recorded level.dat checksum
  before the controlled restart.

The restart log establishes successful world loading
and server initialization, but not post-restart visual
or gameplay verification.

The level.dat checksum identifies the recorded
pre-restart file. It is not proof of complete world
integrity or unchanged world contents after restart.

## Dependency resolution

- freetype-resolution.log: controlled dependency
  resolution experiment.
- freetype-official-sha1.txt: official reference checksums.
- resolve-freetype.gradle: temporary resolution task.

The resolution log confirms downloads of the FreeType
POM, Java artifact and Linux native artifact from
the official Mojang library repository.

## Sanitization

Public logs and configuration files were derived from
the original locally preserved evidence.

Sanitization replaced selected identifying information:

- player identity;
- player UUID;
- network addresses;
- temporary connection ports;
- login coordinates and entity identifiers;
- personal filesystem paths;
- local hostname.

The sanitization process preserved the original
line counts, diagnostic messages and version identifiers.

The published configuration contains placeholders
and is not intended for direct execution without
restoring appropriate local values.

The experimental world seed was retained.

The automated test summary was generated from the
original XML results without rerunning the tests.

## Integrity manifests

ORIGINAL_SHA256SUMS records the checksums of the
original functional and dependency resolution evidence.

AUDIT_ORIGINAL_SHA256SUMS records the checksums of
the original transformation audit logs.

These two manifests identify private original files.
They are not expected to match sanitized public copies
where substitutions were performed.

SHA256SUMS records the checksums of the published
evidence files, excluding the manifest itself.

To verify the published evidence, execute:

    sha256sum -c SHA256SUMS

from this directory.

Checksums verify file identity and integrity.
They do not independently establish the correctness
of every conclusion in the validation report.

## Preservation

The original logs, JUnit XML files and validated JAR
remain in the owner's local archive.

The local archive is separate from the experimental
server directory, but is not an independent physical
backup.

No additional tests or builds were executed to prepare
this evidence collection.

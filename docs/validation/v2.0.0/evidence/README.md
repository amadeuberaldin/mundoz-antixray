# AntiXray v2.0.0 validation evidence

## Provenance

These files document the four manual server validation
experiments performed on December 17, 2026, using
Minecraft 26.2.

The experiments compare:

- Vanilla: Fabric server without AntiXray.
- V1: stable AntiXray v1.0.0.
- V2: stateless AntiXray protecting ten ore identities.
- V2-All: stateless AntiXray protecting nineteen ore identities.

All scenarios retain the same unrelated server mods.

The V2 and V2-All experiments originate from integration
commit:

34d742aca7c2ac8b60a5e1575196936d2609e04b

## Evidence files

- `*-report.txt`: sanitized compact experimental reports.
- `benchmark.sh`: benchmark collection script.
- `v2-all-policy.patch`: experimental policy modification.
- `ORIGINAL_SHA256SUMS`: checksums recorded before sanitization.
- `SHA256SUMS`: checksums of the published evidence files.

The compact reports contain environment information,
server logs, process statistics, garbage collection
statistics, system statistics and disk statistics.

Individual thread samples are retained in the original
external evidence archive.

## Sanitization

The published reports are sanitized copies.

The following information was replaced or redacted:

- Player name and UUID.
- Player login coordinates.
- Temporary client connection ports.
- Local account paths.
- Hostname.
- Voice Chat secret-related message contents.

No report lines were removed.

Experimental timestamps, benchmark markers, performance
samples, software versions, artifact checksums and
hardware specifications were preserved.

The loopback address remains visible because the
experiments used local client connections.

The benchmark script and experimental policy patch
remain unchanged.

## Original evidence archive

The original reports, individual thread samples,
benchmark scripts, experimental policy source and
experimental JAR were preserved separately in:

v2.0.0-validation-20261217.tar.gz

The archive is retained outside the Git repository.

Its integrity was verified using gzip and SHA-256.

The archive is not required to inspect the published
compact reports.

## Verification

Verify the published evidence with:

    sha256sum -c SHA256SUMS

The original checksums identify the archived evidence.
They are not expected to match sanitized report copies.

## Interpretation

These experiments provide functional observations and
exploratory operational performance measurements.

They are not deterministic benchmarks, statistical
equivalence tests or multiplayer scalability tests.

See the parent validation document for methodology,
results, conclusions and limitations.

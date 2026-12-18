# AntiXray v2.0.0 — Experimental Validation

## 1. Purpose

Validation performed on December 17, 2026, using
Minecraft 26.2.

The experiments evaluate:

- Functional correctness during normal mining.
- Concealment effectiveness against an active Xray client.
- Perceived revelation responsiveness.
- Operational CPU and memory consumption.
- Garbage collection pressure.
- The operational impact of expanding protection
  from ten to nineteen ore identities.

The experiments are exploratory operational measurements,
not deterministic performance benchmarks.

## 2. Implementation provenance

Integration baseline:

34d742aca7c2ac8b60a5e1575196936d2609e04b

Stable V1 reference:

v1.0.0

V2-All was produced from the integration baseline
by adding nine entries to DefaultBlockProtectionRule.

No infrastructure, exposure, replacement, serialization,
scheduling or lifecycle implementation was changed.

The experimental modification is preserved in:

[evidence/v2-all-policy.patch](evidence/v2-all-policy.patch)

The experimental source was compiled independently
without modifying the integration branch.

## 3. Experimental environment

| Component | Configuration |
| --- | --- |
| Processor | Intel Xeon E5-2680 v4 |
| Physical cores | 14 |
| Logical processors | 28 |
| System memory | Approximately 30 GiB |
| Storage | NVMe SSD |
| Java | OpenJDK 25.0.5.1 |
| Minecraft | 26.2 |
| Fabric Loader | 0.19.3 |
| Initial JVM heap | 4 GiB |
| Maximum JVM heap | 6 GiB |
| View distance | 16 chunks |
| Simulation distance | 10 chunks |
| Client connection | Local loopback |
| Concurrent test players | 1 |

Four independent copies of the production Survival
server were created from the same stopped server state.

The original production world was not used for mining
during the experiments.

The initial level.dat checksum matched across scenarios.
Unrelated active mod artifacts were kept identical.

The production server remained stopped during testing.

## 4. Scenarios

| Scenario | AntiXray implementation | Protection policy |
| --- | --- | --- |
| Vanilla | None | None |
| V1 | Stable v1.0.0 | Legacy policy |
| V2 | Stateless development implementation | 10 ore identities |
| V2-All | Stateless experimental implementation | 19 ore identities |

Vanilla is a shorthand for the control scenario.
It retains Fabric and the unrelated server mods.

V2-All differs from V2 only in the protected identities.

## 5. Methodology

The same player performed the following sequence
in each independent server copy:

1. Vertical mining in the Overworld toward bedrock.
2. Horizontal mining in the Overworld.
3. Teleportation to the Nether.
4. Vertical mining in the Nether.
5. Horizontal mining in the Nether.

The Xray client remained enabled throughout gameplay.

The player observed ore visibility and revelation
while performing ordinary mining actions.

Explicit server log markers identified the beginning
and end of the experimental phases.

Movement, mining speed, tool changes, terrain and
mob encounters were not artificially controlled.

The experiments intentionally prioritize realistic
manual gameplay over exact movement reproduction.

## 6. Measurement methodology

The benchmark collection script recorded:

- Process CPU and resident memory through pidstat.
- Individual thread CPU through pidstat.
- JVM heap and garbage collection through jstat.
- System activity through vmstat.
- Disk activity through iostat.
- Server logs and experimental environment metadata.

The nominal sampling interval was one second.

Gameplay measurements exclude startup, initial login
preparation and shutdown.

Process CPU uses the pidstat convention:

100 percent represents one logical processor.

Resident memory and heap usage are reported in GiB.

Heap usage is derived from the reported used JVM
heap generation values.

GC measurements use differences between the first
and last samples in the selected gameplay window.

GC event rates and accumulated GC time are normalized
by the observed sampling interval.

Accumulated GC time is not interpreted as exclusively
stop-the-world pause time.

Execution duration is not used as a performance
ranking criterion.

## 7. Process CPU results

| Metric | Vanilla | V1 | V2 | V2-All |
| --- | ---: | ---: | ---: | ---: |
| Gameplay samples | 481 | 400 | 345 | 306 |
| Mean CPU (%) | 51.41 | 52.66 | 57.86 | 56.15 |
| Median CPU (%) | 46.00 | 46.00 | 48.00 | 48.00 |
| P95 CPU (%) | 85.00 | 107.05 | 96.80 | 102.75 |
| P99 CPU (%) | 269.80 | 269.29 | 312.72 | 281.35 |
| Maximum CPU (%) | 768 | 523 | 800 | 498 |
| Mean host CPU capacity (%) | 1.84 | 1.88 | 2.07 | 2.01 |

Mean host CPU capacity represents the measured server
process CPU divided by 28 logical processors.

It does not represent total host utilization.

V2-All exhibited approximately 2.95 percent lower
mean process CPU than V2 in these particular runs.

Its P95 was approximately 6.15 percent higher.

The measurements do not demonstrate a consistent
CPU penalty from protecting the additional ore types.

They also do not establish statistical equivalence
or a causal performance improvement.

## 8. CPU by gameplay phase

| Phase | Vanilla | V1 | V2 | V2-All |
| --- | ---: | ---: | ---: | ---: |
| Overworld vertical | 52.63 | 53.11 | 62.93 | 52.71 |
| Overworld horizontal | 61.72 | 65.79 | 68.95 | 72.03 |
| Nether vertical | 30.89 | 26.19 | 36.55 | 36.25 |
| Nether horizontal | 39.79 | 47.92 | 43.86 | 43.43 |

Values represent mean process CPU percentages.

Phase workloads and durations differ between runs.

A skeleton interrupted the V2 vertical Overworld
mining phase and required normal combat.

Tool changes and block breaking speeds also varied.

All gameplay samples were retained.

No CPU difference is attributed specifically to
the skeleton encounter.

The Overworld horizontal phase includes the
transition to the Nether before the next marker.

## 9. Memory results

| Metric (GiB) | Vanilla | V1 | V2 | V2-All |
| --- | ---: | ---: | ---: | ---: |
| Mean resident memory | 3.495 | 3.456 | 3.453 | 3.443 |
| Maximum resident memory | 3.562 | 3.539 | 3.536 | 3.486 |
| Mean used heap | 1.469 | 1.385 | 1.354 | 1.481 |
| Maximum used heap | 2.521 | 2.528 | 2.528 | 2.524 |

V2-All exhibited approximately 9.35 percent higher
mean used heap than V2, corresponding to approximately
130 MiB.

Resident memory remained similar.

The difference cannot be attributed exclusively
to the expanded protection policy.

No sustained memory growth or memory exhaustion
was established during these short experiments.

## 10. Garbage collection results

| Metric | Vanilla | V1 | V2 | V2-All |
| --- | ---: | ---: | ---: | ---: |
| Young GC events | 8 | 7 | 6 | 5 |
| Young GC events/minute | 1.000 | 1.052 | 1.046 | 0.983 |
| Full GC events | 0 | 0 | 0 | 0 |
| Concurrent GC events | 0 | 0 | 2 | 0 |
| Accumulated GC time (seconds) | 0.234 | 0.197 | 0.211 | 0.155 |
| GC time/minute (milliseconds) | 29.3 | 29.6 | 36.8 | 30.5 |

No full garbage collection occurred during the
measured gameplay windows.

The observations do not indicate excessive
garbage collection pressure.

## 11. Functional observations

### Vanilla

The control scenario provided gameplay without
AntiXray concealment.

### V1

The legacy implementation concealed most ore
resources from the Xray client.

Diamond ore and ancient debris were discovered
during normal mining.

Revelation occurred without perceptible delay.

### V2

The limited protection policy concealed the
ten approved ore identities.

Common ores, including coal, copper and redstone,
remained abundant and visible through Xray.

Diamond ore and ancient debris were discovered
during normal mining.

Revelation occurred without perceptible delay.

### V2-All

The complete protection policy produced a visually
clean underground representation comparable to V1.

The additional common ores were no longer broadly
visible through Xray.

Naturally exposed ores remained visible.

Ore revelation during mining occurred without
perceptible delay.

The observer considered the complete protection
policy substantially more satisfactory.

Perceived responsiveness is a qualitative
observation, not an instrumented latency measurement.

## 12. Deterrence hypothesis

The limited policy leaves abundant common ores
visible to an Xray user.

This may encourage continued Xray usage because
the client appears to remain effective.

The complete policy substantially reduces visible
underground ore information.

This may discourage continued Xray usage and
reduce opportunities to notice and exploit
occasional representation limitations.

This is a qualitative deterrence hypothesis
derived from the observed client representation.

No player behavior study was performed.

No reduction in cheating frequency or exploitation
probability has been statistically demonstrated.

## 13. Operational stability

All four server runs completed with exit code zero.

No ERROR, Exception or Can't keep up messages
were identified in the inspected server logs.

No functional defect requiring architectural
modification was identified during the tested
mining scenarios.

This does not establish the absence of defects
outside the observed scenarios.

## 14. Architectural observations

The expansion from ten to nineteen protected
identities required nine additional map entries
in one production source file.

No infrastructure modification was required.

The experimental artifact was assembled in
approximately twelve seconds.

This demonstrates that protection target selection
is isolated from Minecraft integration concerns.

It does not establish that every future policy
change will have the same implementation cost.

The architecture preserves:

- Pure Java domain policies.
- Private client representation transformation.
- Unmodified authoritative world state.
- Stateless initial concealment.
- Bounded mutation-driven revelation.
- Native tracking and lifecycle ownership.
- No persistent ore discovery history.

## 15. Limitations

The experiments contain one manual run per scenario.

They do not establish:

- Statistical performance equivalence.
- Exact AntiXray-specific CPU consumption.
- Deterministic workload equivalence.
- Exact revelation latency.
- MSPT or TPS distributions.
- Multiplayer scalability.
- Worst-case mutation or recipient fanout behavior.
- Exhaustive mod compatibility.
- Exhaustive coverage of accepted runtime limitations.

The client and server operated on the same host.

The number of mined blocks and transmitted chunks
was not measured.

The V2-All artifact was an experimental build,
not the final release artifact.

Existing accepted architecture limitations remain
applicable.

## 16. Conclusions

The manual experiments support the functional
acceptance of the stateless implementation within
the tested gameplay scenarios.

The measurements do not demonstrate a sufficiently
clear operational benefit from restricting the
protection policy to ten ore identities.

The complete protection policy provides a more
satisfactory Xray-visible representation.

The selected release policy protects all nineteen
approved ore identities.

No speculative performance optimization is
justified by these observations alone.

The final release remains subject to automated
regression validation and installed Mixin audits.

Minecraft 26.3 compatibility will be addressed
separately after the Minecraft 26.2 release.

## 17. Evidence

See [evidence documentation](evidence/README.md)
for provenance, sanitization and verification.

- [Vanilla report](evidence/vanilla-report.txt)
- [V1 report](evidence/v1-report.txt)
- [V2 report](evidence/v2-report.txt)
- [V2-All report](evidence/v2-all-report.txt)
- [Benchmark collection script](evidence/benchmark.sh)
- [Experimental policy patch](evidence/v2-all-policy.patch)
- [Published checksums](evidence/SHA256SUMS)
- [Original checksums](evidence/ORIGINAL_SHA256SUMS)

## Final release validation

The final 2.0.0 artifact passed 563 automated tests across 33 suites,
with no failures, errors or skipped tests.

See [Release Validation](RELEASE_VALIDATION.md) for the final build,
installed Mixin audits and artifact checksum.

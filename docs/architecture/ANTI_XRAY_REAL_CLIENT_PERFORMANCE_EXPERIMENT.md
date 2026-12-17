> **Historical/superseded document:** retained as development or experimental evidence.
> Statements about current/future runtime, unresolved policy, V1 authority or shadow execution
> describe earlier checkpoints. Use [current architecture](ANTI_XRAY_ARCHITECTURE.md) and
> [implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for the sole stateless runtime.

# AntiXray Real-Client Performance Investigation

## Status and original question

The investigation is suspended. It asked whether the player representation
produced by AntiXray V1 provides a measurable client-performance benefit over
the equivalent original Minecraft representation and, if so, which mechanism
causes that benefit. The purpose was to identify useful representation
characteristics that V2 could preserve or improve without weakening
correctness or observation semantics.

Historical MundoZ use suggested smoother rapid terrain loading, particularly
during Elytra travel. That observation motivated the work; it is not proof of
a performance effect or a causal mechanism.

## Established findings

### V1 replacement and representation

- V1 reads the authoritative section, creates a temporary section copy for a
  participating transmission, replaces hidden protected states only in that
  copy, and serializes either the copy or the original. It does not modify the
  authoritative world section.
- In controlled Overworld and Nether fixtures, V1 selected its documented
  dominant terrain replacement and substantially reduced actual block-state
  diversity. Controls without protected targets were unchanged.
- The active copy-and-mutate path retained the original palette bit width in
  the measured ore-bearing fixtures. Reducing logical state diversity did not
  automatically compact the copied palette.

These are deterministic representation facts, not client-performance results.

### Packet and network representation

- No changed controlled fixture reduced uncompressed
  `LevelChunkSection.write` size or reproduced complete packet-payload size.
- At the reproduced Minecraft 26.2 protocol compression and framing boundary,
  changed fixtures compressed slightly better. Single-section final-unit
  savings were 4 to 14 bytes; repeated-section savings did not scale linearly.
- The results support the inference that dominant-terrain replacement creates
  repeated byte patterns that zlib can exploit. They do not establish
  production bandwidth savings, client-render savings, or an explanation for
  the historical observation.

### Client representation structure

- V1's diversity reduction survived Minecraft section serialization and
  client-side section decode in deterministic characterization fixtures.
- V1 did not reduce installed palette width for the measured non-singleton
  sections, the 4,096-position render-section scan, solid/model-path branch
  inputs, model lookup/tessellation dispatch counts, chunk installation, or the
  implied render-section rebuild count.
- Resource-backed model work, mesh construction, face selection, render
  layers, allocations, worker scheduling, GPU upload, caching, and frame
  presentation could not be measured reliably in the repository-only harness.

### Experimental infrastructure

- Phase 2 prepared a frozen protocol, immutable reset baselines, isolated
  Original/V1 modes, loopback controls, monitoring, MangoHud capture,
  full-session JFR intent, and an automatic Test A boundary controller.
- NON-MEASUREMENT validation demonstrated the controller/input-delivery
  subsystem, including the frozen 250 ms F9 dwell and boundary evidence. Those
  artifacts validate tooling only and are invalid for performance analysis.
- Later candidates exposed reproducibility and configuration failures. None
  satisfied the frozen scientific acceptance criteria.

## What was not established

The investigation did not establish:

- whether V1 produces a statistically meaningful client-performance
  improvement;
- the magnitude, sign, or gameplay relevance of any client difference;
- whether representation entropy, network delivery, decode and installation,
  meshing, model or resource caching, allocation and garbage collection,
  render scheduling, GPU behavior, or another mechanism is responsible;
- whether an apparent effect persists across controlled repetitions, cold and
  warm cache states, Vanilla and Sodium renderers, or rapid movement;
- how V1 performance compares with an eventual authoritative V2
  implementation, whose visibility semantics and hidden-block decisions may
  differ.

Lower state diversity, homogeneous replacement, and better compressibility
remain plausible contributors only. They are not demonstrated client
optimizations.

## Phase 2 scientific status

Phase 2 was suspended in Test A, block 1, while attempting the first V1-cold
repetition. The preserved manifests contain **zero valid Phase 2 repetitions**:

| Evidence class | Preserved status |
| --- | --- |
| NON-MEASUREMENT | Tooling, route, controller, input-observer, MangoHud, and boundary validations; never performance data. |
| MEASURED BUT INVALID | `p2-a-v1-cold-r01-20260814T135051-0300` and `p2-a-v1-cold-r01-20260815T121900-0300` began captures but failed frozen acceptance or classification gates. |
| Historical MEASURED BUT INVALID terminology | `p2-a-v1-cold-r01-20260831T085925-0300` remains unchanged under that classification even though its manifest records failure before controller START and no measurement data. It must not be relabeled retroactively. |
| PRE-CAPTURE INVALID | `p2-a-v1-cold-r01-20260831T093200-0300` failed before login and START; `measurement_started=false`, with no F9, MangoHud capture, or JFR. |
| VALID | None. V1-cold valid count: 0 of 5. Every other Test A and Test B mode/cache count: 0. |

No valid Original/V1 pair exists, so no frame-time comparison, statistical
analysis, or client-performance conclusion is available.

The latest attempt selected the stable frozen wrapper correctly, but Prism
parsed the pair-specific `JvmArgs` JFR option without its required commas. The
malformed `StartFlightRecording` value caused the Minecraft JVM to exit and no
JFR was created. This is preserved pre-capture evidence and is not fixed by
this closure. A resumed investigation must reassess the effective Prism/JFR
configuration and prove the actual JVM command line and JFR destination before
creating another candidate.

Prospectively, failures before controller START should use `PRE-CAPTURE
INVALID` with `measurement_started=false`. `MEASURED BUT INVALID` should be
reserved for captures that began. Existing classifications remain unchanged.

## Reason for suspension

The infrastructure complexity and reproducibility cost required to isolate a
small possible client effect became disproportionate to the immediate
architectural value of further V1 characterization. This is a prioritization
decision, not evidence that the historical effect exists or does not exist.

Manual player movement adds variance through route, input, camera, timing,
collision, and velocity differences. If small differences matter when this
work resumes, prefer automated, repeatable workloads with machine-verifiable
start, path, endpoint, and timing. Human movement should be supplementary.

## Conservative V2 guidance

V2 should keep hidden-player representation simple, deterministic, and
inexpensive where compatible with correctness. It must preserve the separation
between authoritative world state and player-visible representation and prefer
valid visible information over an invalid or inconsistent hidden
representation.

This does not require reproducing V1's exact replacement distribution. Any
claim that homogeneous replacement or reduced state diversity improves client
performance remains a hypothesis until measured. Observation correctness,
representation validity, normal gameplay, and world-state safety take
priority.

## Preserved evidence and resume point

All experiment data is outside Git under:

`/home/amadeu/experiments/antixray-client/phase2`

Preserve it without normalization or regeneration. Important entry points are:

- frozen protocol:
  `phase2/config/phase2-measurement-protocol.frozen.md`;
- immutable reset baselines: `phase2/reset-baseline/server-original` and
  `phase2/reset-baseline/server-v1`;
- instrumentation and identities: `phase2/config`, including
  `mangohud-phase2-frozen.conf`, Performance Lab snapshots, wrapper identities,
  world/mod identities, and JFR configuration evidence;
- controller/boundary tooling: `phase2/config/p2-x11-f9-timer`,
  `phase2/config/p2-x11-f9-timer.c`, and
  `phase2/config/p2-test-a-boundary.sh`;
- manifests and candidates: `phase2/raw/*.manifest.json` and run-ID-prefixed
  files in `phase2/raw`;
- NON-MEASUREMENT evidence: `phase2/raw/NON-MEASUREMENT-*`,
  `phase2/config/NON-MEASUREMENT-*`, and corresponding `phase2/mangohud` and
  `phase2/client-jfr` files;
- PRE-CAPTURE INVALID evidence:
  `phase2/raw/p2-a-v1-cold-r01-20260831T093200-0300.*` and
  `phase2/server-v1-spent-invalid-p2-a-v1-cold-r01-20260831T093200-0300`;
- MEASURED BUT INVALID evidence: the other three timestamped V1-cold
  manifests, their run/pair artifacts where present under `raw`, `mangohud`, `client-jfr`,
  and `server-monitoring`, and corresponding `server-v1-spent-invalid-*`
  directories;
- source/isolation evidence: `phase2/source-snapshot` and identity files under
  `phase2/config`.

Preceding characterization documents are:

- `ANTI_XRAY_V1_REPRESENTATION_EFFICIENCY.md`;
- `ANTI_XRAY_V1_PROTOCOL_COMPRESSION.md`;
- `ANTI_XRAY_CLIENT_REPRESENTATION_COST.md`;
- `missions/V1_REPRESENTATION_EFFICIENCY_CHARACTERIZATION.md`;
- `missions/V1_PROTOCOL_COMPRESSION_CHARACTERIZATION.md`;
- `missions/CLIENT_REPRESENTATION_COST_CHARACTERIZATION.md`;
- `missions/REAL_CLIENT_REPRESENTATION_PERFORMANCE_EXPERIMENT.md`.

The experiment is frozen before any valid Test A block-1 V1-cold repetition.
No V1 warm, Original measured pair, later Test A block, Test B scientific run,
or Sodium comparison was reached. Before resuming, inspect the frozen protocol,
all four manifests, latest Prism launch/error evidence, current Performance Lab
`instance.cfg`, stable wrapper identity, JFR argument encoding, and any
tool/runtime version changes. Do not assume the external client configuration
is launch-ready.

## Development handoff

**PERFORMANCE CHARACTERIZATION SUSPENDED — RETURN TO V2 DEVELOPMENT**

The next activity is not another benchmark. Return to
`v2-domain-architecture`, inspect the current V2 domain, application, and
runtime state, and select the next implementation mission based on
architectural correctness.

Dynamic observation/reveal is a known candidate for that review. Previous
investigation showed that a decision made during chunk transmission can become
stale when player position, camera, visibility paths, or world state changes.
That makes reevaluation important before V2 becomes authoritative, but it does
not automatically make dynamic observation/reveal the next implementation
task. Review the current V2 state and accepted architecture first.

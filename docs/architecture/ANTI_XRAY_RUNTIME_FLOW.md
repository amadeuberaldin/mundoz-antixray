# Operational runtime flow

1. Fabric initialization registers server/level/chunk lifetime callbacks and the existing
   end-server-tick callback. Server attachment startup validates exact level ownership.
2. `PlayerChunkSenderMixin` opens a synchronous output scope. The native packet constructor
   reaches `ClientboundLevelChunkPacketDataMixin`, which prepares each section statelessly.
   Handoff validates layout and backing bytes, then invokes the native send unchanged.
3. `LevelChunkMutationMixin` invokes the native storage operation exactly once. Matching
   piston origin is consumed beforehand. Relevant completed transitions admit protected
   neighbors through the bounded pending container; admission failure is isolated.
4. End-server-tick servicing rotates pending groups under shared budgets. Native trackers
   determine proximity eligibility, then fresh authoritative evaluation and positional
   delivery occur without duplicate per-recipient exposure evaluation.
5. Independent claims settle or retry under the existing two-attempt/40-tick policy.
   Exact-owner lifecycle callbacks discard obsolete work and isolate late completions.

See [architecture](ANTI_XRAY_ARCHITECTURE.md) for policy and failure semantics and
[current implementation](ANTI_XRAY_CURRENT_IMPLEMENTATION.md) for component mapping.

# MundoZ AntiXray Current Implementation

## Overview

This document describes the current v1 implementation.

The purpose is to preserve knowledge before the v2 migration.

---

# Current Flow

## Chunk Transmission

Flow:

Player joins chunk
        |
PlayerChunkSender
        |
AntiXrayContext
        |
ClientboundLevelChunkPacketData
        |
AntiXrayObfuscator
        |
Modified chunk data sent to client

---

# Current Responsibilities

## AntiXrayBlocks

Responsible for:

- protected block detection;
- hidden resource classification;
- replacement validation.

---

## AntiXrayObfuscator

Responsible for:

- reading chunk sections;
- creating temporary copies;
- replacing hidden blocks;
- serializing modified sections.

---

## AntiXrayRevealer

Responsible for:

- detecting newly exposed resources;
- sending block updates.

---

## Current Limitations

Known limitations:

- structure-like blocks previously caused visual issues;
- logic is coupled with Minecraft classes;
- difficult to test without a running server;
- Minecraft version updates require manual validation.

---

# Known Production Behavior

The current implementation provides:

- xray protection;
- no world modification.

Historical production use suggested smoother rapid terrain loading with V1,
but reduced client chunk processing has not been demonstrated. The established
representation findings and suspended real-client investigation are recorded
in `ANTI_XRAY_REAL_CLIENT_PERFORMANCE_EXPERIMENT.md`.

---

# Inactive V2 Infrastructure

`MinecraftAuthoritativeOccurrenceTracker` models lazy, reference-counted
authoritative occurrence continuity at absolute Minecraft positions. It is
externally owned and retains only mapped identity, an opaque tracker-local
token, watch validity, and interest count. A valid watch without a current
protected occurrence is distinct from invalid continuity knowledge.

The accepted future mutation source is loaded-world
`LevelChunk.setBlockState`, but no interception, Mixin, Fabric integration,
`ServerLevel` owner, player residency, subject binding, output path, or runtime
activation has been added. Calls have a server-thread precondition, and direct
`LevelChunkSection` mutation is outside the future initial hook's guarantee.

`MinecraftResidencySubjectBinder` provides the adjacent inactive
residency-local binding state. It translates complete section-local candidate
inventories to absolute positions, owns one tracker interest per encountered
position, and binds each current occurrence token to an opaque residency-local
subject. Batch failures expose no partial association and roll back new
interests. Candidate disappearance retains ownership until idempotent residency
cleanup. The binder has no disclosure, player, tracking, packet, Mixin, Fabric,
or runtime caller and cannot authorize representation output.

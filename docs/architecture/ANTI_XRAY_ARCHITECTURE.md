# MundoZ AntiXray Architecture

## Current architecture authority

[ADR 0012](decisions/0012-v1-derived-stateless-antixray.md) defines the approved V1-derived, stateless, event-driven architecture.
V1 remains active; dormant geometric V2 code is not the required future design.
No runtime implementation or activation occurs in Checkpoint A1.

## Vision

MundoZ AntiXray prevents unfair resource discovery by controlling
the information exposed to players.

The system never modifies the real world state.

It only modifies the representation sent to clients.

---

# Core Principle

World state and player representation are different concepts.

The server always keeps the original blocks.

AntiXray only controls what a player receives.

---

# Architecture Goals

The v2 architecture aims to:

- separate Minecraft infrastructure from domain logic;
- make anti-xray rules testable without Minecraft;
- isolate Mojang mapping changes;
- make future Minecraft upgrades safer;
- keep behavior explainable through Git history.

---

# Domain Responsibilities

The domain decides:

- what blocks are hidden;
- when a block should be revealed;
- which replacement block is acceptable;
- six-face adjacency exposure rules for the approved ore targets.

The domain does not know:

- Minecraft packets;
- Mixins;
- Fabric events;
- LevelChunk;
- FriendlyByteBuf.

---

# Application and Bootstrap Responsibilities

Application coordinates chunk representation, local reveal work and correction.
Bootstrap owns platform registration and exclusive implementation authority.
Neither requires a generalized observation framework or another platform.

# Infrastructure Responsibilities

The Minecraft layer handles:

- chunk interception;
- packet modification;
- player communication;
- conversion between Minecraft objects and domain objects.

---

# Invariants

## No world modification

AntiXray must never change the actual world.

## Fail safe

Never produce invalid output or mutate the world to recover. Overload, unavailable
data, replacement failure and failed-delivery policies require explicit resolution
under ADR 0012; this guide does not mandate a blanket authoritative fallback.

## Client representation only

All transformations affect only transmitted data.

---

# Evolution

Version 1 implemented the functionality directly using Minecraft classes.

Version 2 restructures the same behavior using domain-driven design principles.

---

# Future Evolution

Modernize proven V1 gameplay with explicit ore-only adjacency and fluid/glass rules.
Recalculate initial and later chunk representation from current state. Retain no
ore-discovery history or monotonic disclosure commitments. Reuse only ownership and
pending-work safeguards necessary for current, valid delivery.

Completed mutations drive bounded local reveal work, shared across appropriate
tracking recipients. Tick servicing of pending work is permitted; periodic ore
scans, geometric observation and movement history are not required or selected.

Minecraft-independent policy improves future adaptability without speculative
interfaces, factories or a multi-platform framework. See ADR 0012 for component
reuse, unresolved operational choices and the implementation sequence.

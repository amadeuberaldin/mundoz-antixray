# MundoZ AntiXray Development Instructions

## 1. Project Status

MundoZ AntiXray is a server-side Fabric mod that protects
ore resources by modifying client-visible representations.

The V1-to-V2 architectural migration is complete.

The current implementation is stateless.
Legacy implementation selection and historical shadow
experiments are no longer part of the runtime.

Use gradle.properties as the authoritative source of
current Minecraft, mod and dependency versions.

This document governs development regardless of whether
changes are performed manually or with AI assistance.

## 2. Documentation Authority

Consult the documents relevant to the current task.

Primary architectural references:

- docs/architecture/ANTI_XRAY_ARCHITECTURE.md
- docs/architecture/ANTI_XRAY_RULES.md
- docs/architecture/ANTI_XRAY_CURRENT_IMPLEMENTATION.md
- docs/architecture/ANTI_XRAY_RUNTIME_FLOW.md
- docs/architecture/ANTI_XRAY_PROTECTED_BLOCKS.md

For architectural decisions, consult the applicable ADRs
under docs/architecture/decisions.

For Minecraft version upgrades, consult:

- docs/maintenance/MINECRAFT_VERSION_UPGRADE.md

For deployment readiness, consult:

- docs/architecture/ANTI_XRAY_RUNTIME_INTEGRATION_READINESS.md

For release results and evidence, consult the applicable
version directory under docs/validation.

Historical documents and Git history provide context
when investigating previous decisions or regressions.

Do not require complete historical documentation or
repository history inspection for every task.

Approved architectural contracts and decisions take
precedence over implementation convenience.

If current code, documentation and approved decisions
conflict, report the conflict before changing behavior.

## 3. Architectural Invariants

AntiXray must never modify authoritative world storage
to implement concealment.

Concealment applies exclusively to outgoing client-visible
representations.

Preserve:

- valid Minecraft packet representations;
- authoritative terrain and block states;
- synchronous chunk construction and native handoff;
- exact server, level, chunk and connection ownership;
- non-loading authoritative terrain acquisition;
- bounded mutation admission and revelation processing;
- native lifecycle and exception semantics;
- approved section fallback behavior.

The stateless implementation must not introduce discovery
history, per-player concealment history, periodic terrain
scans or legacy implementation selection without explicit
architectural approval.

Preserve the approved protection and exposure rules.

Direct piston mutation exclusion remains an intentional
architectural decision.

Do not treat documented and accepted limitations as
implementation defects without supporting evidence.

## 4. Dependency Direction

Preserve the following dependency direction:

    infrastructure -> application -> domain
    bootstrap -> application / infrastructure

The domain must remain independent of:

- Minecraft;
- Fabric;
- Mixins;
- packet serialization;
- native runtime lifecycle;
- external infrastructure.

The application layer coordinates domain behavior
without depending on native Minecraft implementation
details.

Infrastructure translates native Minecraft state into
domain-compatible evidence and applies domain decisions
through the approved runtime boundaries.

Mixins belong to native integration, not domain policy.

Minecraft version-specific adaptations should remain
isolated within infrastructure and native integration.

Do not modify domain rules merely to accommodate
Minecraft API changes.

## 5. Behavior Priorities

When implementation concerns conflict, preserve the
following priorities:

1. Valid client-visible representations.
2. Authoritative world integrity.
3. Legitimate gameplay correctness.
4. Approved AntiXray protection behavior.
5. Performance optimization.

False-positive concealment of legitimate visible blocks
is less acceptable than disclosure under an approved
fallback or insufficient-evidence condition.

Do not strengthen concealment by violating native
Minecraft behavior or approved architectural contracts.

Performance claims require appropriate measurements.

## 6. Development Workflow

Development is owner-supervised.

For each task:

1. Establish the objective and relevant constraints.
2. Inspect the relevant implementation and documentation.
3. Identify the smallest coherent change.
4. Implement the approved change.
5. Validate affected behavior.
6. Review the resulting changes.
7. Update relevant documentation.

Use existing evidence whenever it remains applicable.

Do not repeat completed investigations without a new
technical reason.

Do not introduce additional planning phases, checkpoints
or diagnostic tasks that do not materially reduce risk
or advance the current objective.

Group related work when it can be reviewed safely.

Report unexpected behavior, uncertainty and blockers
instead of silently expanding the task.

Do not invent test results, execution results or
observations.

## 7. Scope and Abstractions

Keep changes within the approved task scope.

Prefer existing components and architectural boundaries
over unnecessary new abstractions.

Introduce an abstraction only when it has a concrete
responsibility and improves the current design.

Do not create speculative interfaces, adapters,
frameworks or extension points for hypothetical needs.

Avoid unrelated refactoring, formatting changes,
dependency upgrades and documentation rewrites.

Architectural changes require explicit approval and
appropriate documentation.

Do not retain obsolete implementations or temporary
diagnostics without an identified purpose.

## 8. Validation Discipline

Select validation according to the actual change and risk.

Use focused tests during investigation and implementation.

Run broader regression validation when changes affect
shared behavior or integration boundaries.

For a completed Minecraft version migration, the
standard final validation command is:

    ./gradlew clean build mutationMixinAudit chunkOutputMixinAudit

Preserve installed transformation audits and their
missing/duplicate target rejection fixtures.

Verify native invocation semantics, not only compilation.

Do not repeat an equivalent complete build or test suite
when existing results already cover the unchanged code.

Documentation-only changes do not require recompilation
or execution of unchanged automated tests.

Functional validation must use an isolated environment
and the exact candidate artifact.

Agree on gameplay scenarios and required diagnostics
before functional testing.

Record observations separately from measured results
and unverified scenarios.

Preserve evidence before cleaning build outputs or
removing experimental environments.

Successful validation does not automatically establish
production readiness.

## 9. Git and Release Discipline

Inspect the current branch and working tree before
making changes.

Preserve unrelated existing work.

Use explicit staging paths and review staged changes.

Do not use indiscriminate staging when unrelated or
unreviewed files are present.

Keep commits coherent and describe their actual purpose.

Do not commit credentials, private logs, local caches,
temporary experimental data or unintended artifacts.

Sanitize public evidence while preserving original
evidence privately.

Preserve existing release tags and historical reports.

Do not rewrite published history or move existing
release tags.

Release preparation must establish:

- the intended version and dependency environment;
- completed validation results;
- the validated artifact checksum;
- documented limitations;
- reviewed source and documentation changes;
- preserved validation evidence.

Commit creation, release tagging, pushing and production
deployment require the applicable owner approval.

Approval of one operation does not imply approval of
subsequent operations.

If autonomous agents are used in the future, their
branch, scope and integration procedure must be
explicitly approved.

## 10. Human Approval

The project owner retains authority over:

- protection policy and gameplay behavior;
- architectural changes and new dependencies;
- changes to accepted limitations;
- expansion of approved task scope;
- integration and release decisions;
- production deployment;
- destructive operations and cleanup.

AI assistance must respect the approved workflow.

Do not silently reinterpret requirements or replace
approved decisions with implementation preferences.

When a decision is required, explain the relevant
technical alternatives and consequences.

When the existing approved decision is sufficient,
continue without requesting redundant approval.

The objective is reliable, maintainable software
developed through proportionate engineering effort,
not procedural activity for its own sake.

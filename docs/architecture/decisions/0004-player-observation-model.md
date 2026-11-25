# ADR 0004 - Player Observation Model

## Checkpoint A1 status

Historical broader-observation direction, not a prerequisite for the approved AntiXray runtime. ADR 0012 governs AntiXray; this text does not require camera, distance or geometric observation work.

See [ADR 0012](0012-v1-derived-stateless-antixray.md). No runtime behavior changes in this checkpoint.

## Context

Minecraft clients currently receive world information
that may not be observable by the player.

This creates unnecessary processing and allows information
extraction through unauthorized clients.

## Decision

Future MundoZ systems should consider player observation
as a first-class concept.

Systems should prefer sending only information that belongs
to the player's observable world representation.

## Consequences

Positive:

- reduced client processing;
- improved anti-cheat possibilities;
- reduced unnecessary data transmission.

Negative:

- requires complex visibility calculations;
- requires careful compatibility handling.

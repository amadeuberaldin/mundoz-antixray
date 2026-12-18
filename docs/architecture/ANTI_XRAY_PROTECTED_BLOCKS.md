# AntiXray Protected Blocks

The default protection policy is defined by
[ADR 0013](decisions/0013-protect-all-ore-resources.md).

Exactly nineteen Minecraft block identities are protected.

## Overworld resources

| Resource | Standard block | Deepslate block |
| --- | --- | --- |
| Coal | coal_ore | deepslate_coal_ore |
| Copper | copper_ore | deepslate_copper_ore |
| Iron | iron_ore | deepslate_iron_ore |
| Gold | gold_ore | deepslate_gold_ore |
| Redstone | redstone_ore | deepslate_redstone_ore |
| Lapis | lapis_ore | deepslate_lapis_ore |
| Emerald | emerald_ore | deepslate_emerald_ore |
| Diamond | diamond_ore | deepslate_diamond_ore |

## Nether resources

| Resource | Block |
| --- | --- |
| Gold | nether_gold_ore |
| Quartz | nether_quartz_ore |
| Ancient debris | ancient_debris |

All identifiers use the minecraft namespace.

All nineteen identities belong to the RESOURCE protection category.
Protection applies to block identity independently of block state properties.

## Exclusions

All other Minecraft block identities remain unprotected.

Examples include:

- Lava.
- Amethyst and geode blocks.
- Mineral storage blocks.
- Structure blocks.
- Ordinary terrain and building materials.

## Policy boundaries

Protected identity does not independently determine concealment.

Current exposure evidence, replacement availability and representation
integrity determine the resulting client representation.

No placement or discovery history is maintained.

The same default domain policy is used by initial concealment,
mutation admission and dynamic revelation.

See the [current rules](ANTI_XRAY_RULES.md) and
[current architecture](ANTI_XRAY_ARCHITECTURE.md).

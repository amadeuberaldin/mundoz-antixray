package com.amadeu.mundozantixray.domain.protection;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ProtectionCategory;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DefaultBlockProtectionRuleTest {

    private static final Map<BlockIdentity, ProtectionCategory> EXPECTED_CATEGORIES =
            Map.ofEntries(
                    Map.entry(BlockIdentity.IRON_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.DEEPSLATE_IRON_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.GOLD_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.DEEPSLATE_GOLD_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.EMERALD_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.DEEPSLATE_EMERALD_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.DIAMOND_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.DEEPSLATE_DIAMOND_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.NETHER_GOLD_ORE, ProtectionCategory.RESOURCE),
                    Map.entry(BlockIdentity.ANCIENT_DEBRIS, ProtectionCategory.RESOURCE)
            );

    private final DefaultBlockProtectionRule rule =
            new DefaultBlockProtectionRule();

    @Test
    void exactlyTenOresAreProtected() {
        assertEquals(
                EnumSet.copyOf(EXPECTED_CATEGORIES.keySet()),
                EnumSet.complementOf(EnumSet.of(BlockIdentity.LAVA,
                        BlockIdentity.COAL_ORE, BlockIdentity.DEEPSLATE_COAL_ORE,
                        BlockIdentity.COPPER_ORE, BlockIdentity.DEEPSLATE_COPPER_ORE,
                        BlockIdentity.REDSTONE_ORE, BlockIdentity.DEEPSLATE_REDSTONE_ORE,
                        BlockIdentity.LAPIS_ORE, BlockIdentity.DEEPSLATE_LAPIS_ORE,
                        BlockIdentity.NETHER_QUARTZ_ORE))
        );
        assertEquals(10, EXPECTED_CATEGORIES.size());
    }

    @Test
    void everyIdentityHasExpectedCategory() {
        for (BlockIdentity identity : EnumSet.allOf(BlockIdentity.class)) {
            assertEquals(
                    EXPECTED_CATEGORIES.get(identity),
                    rule.categoryFor(identity).orElse(null),
                    identity.name()
            );
        }
    }

    @Test
    void nullIdentityIsRejected() {
        assertThrows(
                NullPointerException.class,
                () -> rule.categoryFor(null)
        );
    }
}

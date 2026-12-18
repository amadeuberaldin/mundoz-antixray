package com.amadeu.mundozantixray.domain.protection;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ProtectionCategory;
import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DefaultProtectionPolicyTest {
    @Test void onlyApprovedOreIdentitiesAreProtected() {
        var policy = new DefaultProtectionPolicy(new DefaultBlockProtectionRule());
        var protectedIdentities = EnumSet.of(
                BlockIdentity.COAL_ORE,
                BlockIdentity.DEEPSLATE_COAL_ORE,
                BlockIdentity.COPPER_ORE,
                BlockIdentity.DEEPSLATE_COPPER_ORE,
                BlockIdentity.REDSTONE_ORE,
                BlockIdentity.DEEPSLATE_REDSTONE_ORE,
                BlockIdentity.LAPIS_ORE,
                BlockIdentity.DEEPSLATE_LAPIS_ORE,
                BlockIdentity.NETHER_QUARTZ_ORE,
                BlockIdentity.DIAMOND_ORE, BlockIdentity.DEEPSLATE_DIAMOND_ORE,
                BlockIdentity.ANCIENT_DEBRIS, BlockIdentity.IRON_ORE,
                BlockIdentity.DEEPSLATE_IRON_ORE, BlockIdentity.GOLD_ORE,
                BlockIdentity.DEEPSLATE_GOLD_ORE, BlockIdentity.NETHER_GOLD_ORE,
                BlockIdentity.EMERALD_ORE, BlockIdentity.DEEPSLATE_EMERALD_ORE);
        for (BlockIdentity identity : EnumSet.allOf(BlockIdentity.class)) {
            assertEquals(protectedIdentities.contains(identity) ? ProtectionDecision.PROTECTED
                    : ProtectionDecision.NOT_PROTECTED, policy.evaluate(identity), identity.name());
        }
    }

    @Test void validUnmappedIdentityIsNotProtected() {
        var policy = new DefaultProtectionPolicy(block -> Optional.empty());
        assertEquals(ProtectionDecision.NOT_PROTECTED, policy.evaluate(BlockIdentity.COAL_ORE));
    }

    @Test void nullRuleIsRejected() {
        assertThrows(NullPointerException.class, () -> new DefaultProtectionPolicy(null));
    }

    @Test void nullIdentityIsRejectedBeforeRuleEvaluation() {
        var policy = new DefaultProtectionPolicy(block -> Optional.of(ProtectionCategory.RESOURCE));
        assertThrows(NullPointerException.class, () -> policy.evaluate(null));
    }
}

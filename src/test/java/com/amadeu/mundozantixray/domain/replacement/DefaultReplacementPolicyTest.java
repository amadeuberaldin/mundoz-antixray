package com.amadeu.mundozantixray.domain.replacement;

import com.amadeu.mundozantixray.domain.model.ReplacementDecision;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.ArrayList;
import java.util.EnumSet;
import static com.amadeu.mundozantixray.domain.model.ReplacementRepresentation.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultReplacementPolicyTest {

    private final DefaultReplacementPolicy policy =
            new DefaultReplacementPolicy();

    private static final List<ReplacementRepresentation> EXPECTED_PRIORITY = List.of(
            STONE, DEEPSLATE, DEEPSLATE_X, DEEPSLATE_Z, NETHERRACK, END_STONE, TUFF,
            BASALT, BASALT_X, BASALT_Z, BLACKSTONE, GRANITE, DIORITE, ANDESITE);

    @Test
    void explicitPriorityCoversEveryRepresentationExactlyOnceAndIsImmutable() {
        assertEquals(EXPECTED_PRIORITY, DefaultReplacementPolicy.priorityOrder());
        assertEquals(14, EXPECTED_PRIORITY.size());
        assertEquals(EnumSet.allOf(ReplacementRepresentation.class), EnumSet.copyOf(EXPECTED_PRIORITY));
        assertThrows(UnsupportedOperationException.class,
                () -> DefaultReplacementPolicy.priorityOrder().clear());
    }

    @Test
    void everyPrioritySuffixStopsAtItsFirstAvailableState() {
        for (int first = 0; first < EXPECTED_PRIORITY.size(); first++) {
            List<ReplacementRepresentation> available = EXPECTED_PRIORITY.subList(first, 14);
            for (int repeat = 0; repeat < 3; repeat++) {
                var examined = new ArrayList<ReplacementRepresentation>();
                ReplacementResult result = policy.select(candidate -> {
                    examined.add(candidate);
                    return available.contains(candidate);
                });
                assertEquals(available.getFirst(), result.representation().orElseThrow());
                assertEquals(EXPECTED_PRIORITY.subList(0, first + 1), examined);
                assertEquals(result, policy.select(available::contains));
            }
        }
    }

    @Test
    void absentCandidateExaminesExactlyFourteenChoices() {
        var examined = new ArrayList<ReplacementRepresentation>();
        assertEquals(ReplacementResult.keepVisible(), policy.select(candidate -> {
            examined.add(candidate);
            return false;
        }));
        assertEquals(EXPECTED_PRIORITY, examined);
        assertThrows(NullPointerException.class, () -> policy.select(null));
    }

    @Test
    void selectsAvailableRepresentationInApprovedPriorityOrder() {
        ReplacementResult result = policy.select(List.of(TUFF, NETHERRACK, STONE)::contains);

        assertEquals(
                ReplacementRepresentation.STONE,
                result.representation().orElseThrow()
        );
    }

    @Test
    void everySupportedTerrainRepresentationCanBeSelected() {
        for (ReplacementRepresentation representation
                : ReplacementRepresentation.values()) {
            ReplacementResult result = policy.select(representation::equals);

            assertEquals(
                    ReplacementDecision.REPLACE,
                    result.decision(),
                    representation.name()
            );
            assertEquals(
                    representation,
                    result.representation().orElseThrow(),
                    representation.name()
            );
        }
    }

    @Test
    void keepsOriginalVisibleWhenNoSafeRepresentationIsAvailable() {
        ReplacementResult result = policy.select(candidate -> false);

        assertEquals(
                ReplacementDecision.KEEP_VISIBLE,
                result.decision()
        );
        assertTrue(result.representation().isEmpty());
    }

    @Test
    void nullPredicateIsRejected() {
        assertThrows(
                NullPointerException.class,
                () -> policy.select(null)
        );
    }
}

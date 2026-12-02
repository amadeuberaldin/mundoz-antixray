package com.amadeu.mundozantixray.domain.protection;

import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy.Face;

class AdjacencyExposurePolicyTest {
    private final AdjacencyExposurePolicy policy = new AdjacencyExposurePolicy();

    @ParameterizedTest @EnumSource(Face.class)
    void eachFaceExposesAndStopsImmediately(Face exposed) {
        var visited = new ArrayList<Face>();
        assertFalse(policy.shouldObfuscate(ProtectionDecision.PROTECTED, face -> {
            visited.add(face);
            return face == exposed;
        }));
        assertEquals(List.of(Face.values()).subList(0, exposed.ordinal() + 1), visited);
    }

    @Test void enclosedTargetExaminesExactlySixFaces() {
        var visited = new ArrayList<Face>();
        assertTrue(policy.shouldObfuscate(ProtectionDecision.PROTECTED, face -> {
            visited.add(face); return false;
        }));
        assertEquals(List.of(Face.NORTH, Face.SOUTH, Face.EAST, Face.WEST, Face.UP, Face.DOWN), visited);
    }

    @Test void unprotectedTargetNeverEvaluatesNeighbors() {
        assertFalse(policy.shouldObfuscate(ProtectionDecision.NOT_PROTECTED, face -> {
            fail("Unprotected target must not inspect neighbors"); return false;
        }));
    }

    @Test void multipleExposingFacesStopAtFirst() {
        var count = new AtomicInteger();
        assertFalse(policy.shouldObfuscate(ProtectionDecision.PROTECTED, face -> {
            count.incrementAndGet(); return true;
        }));
        assertEquals(1, count.get());
    }

    @Test void noExposureHistoryIsRetained() {
        for (int i = 0; i < 10; i++) {
            assertTrue(policy.shouldObfuscate(ProtectionDecision.PROTECTED, f -> false));
            assertFalse(policy.shouldObfuscate(ProtectionDecision.PROTECTED, f -> true));
            assertTrue(policy.shouldObfuscate(ProtectionDecision.PROTECTED, f -> false));
        }
    }

    @Test void missingFactsAreNotConvertedIntoHiddenDecisions() {
        var unavailable = new IllegalStateException("No supplied current fact");
        assertSame(unavailable, assertThrows(IllegalStateException.class,
                () -> policy.shouldObfuscate(ProtectionDecision.PROTECTED, f -> { throw unavailable; })));
        assertThrows(NullPointerException.class, () -> policy.shouldObfuscate(null, f -> false));
        assertThrows(NullPointerException.class, () -> policy.shouldObfuscate(ProtectionDecision.PROTECTED, null));
    }
    @ParameterizedTest @EnumSource(Face.class)
    void evidenceExposureWinsOverEarlierUnavailableFaces(Face exposed) {
        var visits = new AtomicInteger();
        assertEquals(AdjacencyExposurePolicy.Evaluation.EXPOSED,
                policy.evaluateEvidence(ProtectionDecision.PROTECTED, face -> {
                    visits.incrementAndGet();
                    return face == exposed ? AdjacencyExposurePolicy.Evidence.EXPOSING
                            : AdjacencyExposurePolicy.Evidence.UNAVAILABLE;
                }));
        assertEquals(exposed.ordinal() + 1, visits.get());
    }

    @Test void evidenceDistinguishesEnclosedUnknownAndUnprotected() {
        var visits = new AtomicInteger();
        assertEquals(AdjacencyExposurePolicy.Evaluation.INSUFFICIENT_EVIDENCE,
                policy.evaluateEvidence(ProtectionDecision.PROTECTED, f -> {
                    visits.incrementAndGet();
                    return f == Face.NORTH ? AdjacencyExposurePolicy.Evidence.UNAVAILABLE
                            : AdjacencyExposurePolicy.Evidence.NON_EXPOSING;
                }));
        assertEquals(6, visits.get());
        assertEquals(AdjacencyExposurePolicy.Evaluation.ENCLOSED,
                policy.evaluateEvidence(ProtectionDecision.PROTECTED, f -> AdjacencyExposurePolicy.Evidence.NON_EXPOSING));
        assertEquals(AdjacencyExposurePolicy.Evaluation.NOT_PROTECTED,
                policy.evaluateEvidence(ProtectionDecision.NOT_PROTECTED, f -> { fail(); return null; }));
        assertThrows(NullPointerException.class,
                () -> policy.evaluateEvidence(ProtectionDecision.PROTECTED, f -> null));
    }
}

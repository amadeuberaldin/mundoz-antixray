package com.amadeu.mundozantixray.domain.protection;

import com.amadeu.mundozantixray.domain.model.ProtectionDecision;

import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Function;

/** Stateless ADR 0012 eligibility, not replacement selection or output authorization. */
public final class AdjacencyExposurePolicy {
    public enum Face { NORTH, SOUTH, EAST, WEST, UP, DOWN }

    public enum Evidence { EXPOSING, NON_EXPOSING, UNAVAILABLE }
    public enum Evaluation { EXPOSED, ENCLOSED, INSUFFICIENT_EVIDENCE, NOT_PROTECTED }
    private static final Face[] FACES = Face.values();

    /** Current facts only. Missing evidence never establishes enclosure. */
    public Evaluation evaluateEvidence(ProtectionDecision protection, Function<Face, Evidence> neighbors) {
        Objects.requireNonNull(protection, "protection");
        Objects.requireNonNull(neighbors, "neighbors");
        if (protection != ProtectionDecision.PROTECTED) return Evaluation.NOT_PROTECTED;
        boolean unavailable = false;
        for (Face face : FACES) {
            Evidence evidence = Objects.requireNonNull(neighbors.apply(face), "neighbor evidence");
            if (evidence == Evidence.EXPOSING) return Evaluation.EXPOSED;
            unavailable |= evidence == Evidence.UNAVAILABLE;
        }
        return unavailable ? Evaluation.INSUFFICIENT_EVIDENCE : Evaluation.ENCLOSED;
    }

    /**
     * The predicate supplies current, available exposure facts for the requested face.
     * False means a known nonqualifying neighbor, never unavailable data. This policy
     * neither reads a world nor defines how a future caller handles unavailable facts.
     * Evaluates zero faces for unprotected targets, otherwise at most six, in enum
     * declaration order, stopping at the first qualifying neighbor.
     */
    public boolean shouldObfuscate(ProtectionDecision protection, Predicate<Face> exposes) {
        Objects.requireNonNull(protection, "protection");
        Objects.requireNonNull(exposes, "exposes");
        return protection == ProtectionDecision.PROTECTED
                && !exposes.test(Face.NORTH)
                && !exposes.test(Face.SOUTH)
                && !exposes.test(Face.EAST)
                && !exposes.test(Face.WEST)
                && !exposes.test(Face.UP)
                && !exposes.test(Face.DOWN);
    }
}

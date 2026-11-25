package com.amadeu.mundozantixray.domain.protection;

import com.amadeu.mundozantixray.domain.model.ProtectionDecision;

import java.util.Objects;
import java.util.function.Predicate;

/** Stateless ADR 0012 eligibility, not replacement selection or output authorization. */
public final class AdjacencyExposurePolicy {
    public enum Face { NORTH, SOUTH, EAST, WEST, UP, DOWN }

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

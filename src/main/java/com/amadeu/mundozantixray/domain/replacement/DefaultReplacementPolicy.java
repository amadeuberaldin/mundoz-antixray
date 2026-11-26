package com.amadeu.mundozantixray.domain.replacement;

import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

public final class DefaultReplacementPolicy
        implements ReplacementPolicy {

    private static final List<ReplacementRepresentation> PRIORITY = List.of(
            ReplacementRepresentation.STONE,
            ReplacementRepresentation.DEEPSLATE,
            ReplacementRepresentation.DEEPSLATE_X,
            ReplacementRepresentation.DEEPSLATE_Z,
            ReplacementRepresentation.NETHERRACK,
            ReplacementRepresentation.END_STONE,
            ReplacementRepresentation.TUFF,
            ReplacementRepresentation.BASALT,
            ReplacementRepresentation.BASALT_X,
            ReplacementRepresentation.BASALT_Z,
            ReplacementRepresentation.BLACKSTONE,
            ReplacementRepresentation.GRANITE,
            ReplacementRepresentation.DIORITE,
            ReplacementRepresentation.ANDESITE
    );

    @Override
    public ReplacementResult evaluate(
            ReplacementContext context
    ) {
        Objects.requireNonNull(
                context,
                "context"
        );

        return select(context.availableRepresentations()::contains);
    }

    /** Immutable material-first, concrete-state priority, also used by compatibility enumeration. */
    public static List<ReplacementRepresentation> priorityOrder() {
        return PRIORITY;
    }

    /**
     * Select once per section, without a target, player or world input.
     * Calls availability at most fourteen times, stopping at the first match.
     * This bounds predicate evaluations, not the work performed inside each predicate.
     */
    public ReplacementResult select(Predicate<ReplacementRepresentation> available) {
        Objects.requireNonNull(available, "available");
        for (ReplacementRepresentation representation : PRIORITY) {
            if (available.test(representation)) {
                return ReplacementResult.replaceWith(representation);
            }
        }

        return ReplacementResult.keepVisible();
    }
}

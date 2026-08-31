package com.amadeu.mundozantixray.application.reveal;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.application.replacement.ReplacementEvaluationService;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ObservationDecision;
import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import com.amadeu.mundozantixray.domain.model.ReplacementDecision;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.domain.model.RevealDecision;
import com.amadeu.mundozantixray.domain.protection.ProtectionPolicy;
import com.amadeu.mundozantixray.domain.replacement.ReplacementPolicy;
import com.amadeu.mundozantixray.domain.reveal.RevealPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RevealCoordinationServiceTest {
    private static final BlockIdentity BLOCK = BlockIdentity.DIAMOND_ORE;
    private static final List<ReplacementRepresentation> REPLACEMENTS =
            List.of(ReplacementRepresentation.DEEPSLATE);

    @Test
    void protectedObservedInformationKeepsAuthoritativeRepresentation() {
        AtomicInteger replacementCalls = new AtomicInteger();
        RevealCoordinationService service = service(
                ProtectionDecision.PROTECTED,
                context -> RevealDecision.REVEAL,
                context -> {
                    replacementCalls.incrementAndGet();
                    return ReplacementResult.replaceWith(ReplacementRepresentation.DEEPSLATE);
                }
        );

        assertEquals(
                ReplacementResult.keepVisible(),
                service.evaluate(BLOCK, ObservationDecision.OBSERVED, REPLACEMENTS)
        );
        assertEquals(
                ReplacementResult.keepVisible(),
                service.evaluate(BLOCK, ObservationDecision.OBSERVED, List.of())
        );
        assertEquals(0, replacementCalls.get());
    }

    @Test
    void protectedUnobservedInformationUsesExactAvailableReplacement() {
        RevealCoordinationService service = service(
                ProtectionDecision.PROTECTED,
                context -> RevealDecision.KEEP_HIDDEN,
                context -> ReplacementResult.replaceWith(
                        context.availableRepresentations().getFirst()
                )
        );

        ReplacementResult result = service.evaluate(
                BLOCK,
                ObservationDecision.NOT_OBSERVED,
                REPLACEMENTS
        );

        assertEquals(ReplacementDecision.REPLACE, result.decision());
        assertEquals(
                ReplacementRepresentation.DEEPSLATE,
                result.representation().orElseThrow()
        );
    }

    @Test
    void protectedUnobservedInformationFailsVisibleWithoutReplacement() {
        RevealCoordinationService service = service(
                ProtectionDecision.PROTECTED,
                context -> RevealDecision.KEEP_HIDDEN,
                context -> ReplacementResult.keepVisible()
        );

        assertEquals(
                ReplacementResult.keepVisible(),
                service.evaluate(BLOCK, ObservationDecision.NOT_OBSERVED, List.of())
        );
    }

    @Test
    void unprotectedInformationAlwaysKeepsAuthoritativeRepresentation() {
        AtomicInteger replacementCalls = new AtomicInteger();
        RevealCoordinationService service = service(
                ProtectionDecision.NOT_PROTECTED,
                context -> RevealDecision.KEEP_HIDDEN,
                context -> {
                    replacementCalls.incrementAndGet();
                    return ReplacementResult.replaceWith(ReplacementRepresentation.DEEPSLATE);
                }
        );

        for (ObservationDecision observationDecision : ObservationDecision.values()) {
            assertEquals(
                    ReplacementResult.keepVisible(),
                    service.evaluate(BLOCK, observationDecision, REPLACEMENTS)
            );
        }
        assertEquals(0, replacementCalls.get());
    }

    @Test
    void protectionIsEvaluatedExactlyOncePerCall() {
        AtomicInteger protectionCalls = new AtomicInteger();
        RevealCoordinationService service = service(
                block -> {
                    protectionCalls.incrementAndGet();
                    return ProtectionDecision.PROTECTED;
                },
                context -> RevealDecision.KEEP_HIDDEN,
                context -> ReplacementResult.keepVisible()
        );

        service.evaluate(BLOCK, ObservationDecision.NOT_OBSERVED, List.of());

        assertEquals(1, protectionCalls.get());
    }

    @Test
    void dependencyEvaluationFailuresFailVisible() {
        assertEquals(
                ReplacementResult.keepVisible(),
                service(
                        block -> { throw new IllegalStateException("protection failure"); },
                        context -> RevealDecision.KEEP_HIDDEN,
                        context -> ReplacementResult.keepVisible()
                ).evaluate(BLOCK, ObservationDecision.NOT_OBSERVED, REPLACEMENTS)
        );
        assertEquals(
                ReplacementResult.keepVisible(),
                service(
                        block -> ProtectionDecision.PROTECTED,
                        context -> { throw new IllegalStateException("reveal failure"); },
                        context -> ReplacementResult.keepVisible()
                ).evaluate(BLOCK, ObservationDecision.NOT_OBSERVED, REPLACEMENTS)
        );
        assertEquals(
                ReplacementResult.keepVisible(),
                service(
                        block -> ProtectionDecision.PROTECTED,
                        context -> RevealDecision.KEEP_HIDDEN,
                        context -> { throw new IllegalStateException("replacement failure"); }
                ).evaluate(BLOCK, ObservationDecision.NOT_OBSERVED, REPLACEMENTS)
        );
    }

    @Test
    void contractViolationsAreRejectedBeforeFailureContainment() {
        RevealCoordinationService service = service(
                ProtectionDecision.PROTECTED,
                context -> RevealDecision.KEEP_HIDDEN,
                context -> ReplacementResult.keepVisible()
        );

        assertThrows(
                NullPointerException.class,
                () -> service.evaluate(null, ObservationDecision.OBSERVED, REPLACEMENTS)
        );
        assertThrows(
                NullPointerException.class,
                () -> service.evaluate(BLOCK, null, REPLACEMENTS)
        );
        assertThrows(
                NullPointerException.class,
                () -> service.evaluate(BLOCK, ObservationDecision.OBSERVED, null)
        );
    }

    @Test
    void repeatedEvaluationsRetainNoObservationOrRepresentationState() {
        RevealCoordinationService service = service(
                ProtectionDecision.PROTECTED,
                context -> context.observationDecision() == ObservationDecision.OBSERVED
                        ? RevealDecision.REVEAL
                        : RevealDecision.KEEP_HIDDEN,
                context -> ReplacementResult.replaceWith(ReplacementRepresentation.DEEPSLATE)
        );

        assertEquals(
                ReplacementDecision.REPLACE,
                service.evaluate(BLOCK, ObservationDecision.NOT_OBSERVED, REPLACEMENTS).decision()
        );
        assertEquals(
                ReplacementResult.keepVisible(),
                service.evaluate(BLOCK, ObservationDecision.OBSERVED, REPLACEMENTS)
        );
        assertEquals(
                ReplacementResult.keepVisible(),
                service.evaluate(BLOCK, ObservationDecision.OBSERVED, REPLACEMENTS)
        );
        assertEquals(
                ReplacementDecision.REPLACE,
                service.evaluate(BLOCK, ObservationDecision.NOT_OBSERVED, REPLACEMENTS).decision()
        );
    }

    private static RevealCoordinationService service(
            ProtectionDecision protectionDecision,
            RevealPolicy revealPolicy,
            ReplacementPolicy replacementPolicy
    ) {
        return service(block -> protectionDecision, revealPolicy, replacementPolicy);
    }

    private static RevealCoordinationService service(
            ProtectionPolicy protectionPolicy,
            RevealPolicy revealPolicy,
            ReplacementPolicy replacementPolicy
    ) {
        return new RevealCoordinationService(
                new ProtectionEvaluationService(protectionPolicy),
                revealPolicy,
                new ReplacementEvaluationService(replacementPolicy)
        );
    }
}

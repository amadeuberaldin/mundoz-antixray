package com.amadeu.mundozantixray.application.reveal;

import com.amadeu.mundozantixray.application.protection.ProtectionEvaluationService;
import com.amadeu.mundozantixray.application.replacement.ReplacementEvaluationService;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ObservationDecision;
import com.amadeu.mundozantixray.domain.model.ProtectionDecision;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import com.amadeu.mundozantixray.domain.model.RevealDecision;
import com.amadeu.mundozantixray.domain.replacement.ReplacementContext;
import com.amadeu.mundozantixray.domain.reveal.RevealContext;
import com.amadeu.mundozantixray.domain.reveal.RevealPolicy;

import java.util.List;
import java.util.Objects;

public final class RevealCoordinationService {
    private final ProtectionEvaluationService protectionService;
    private final RevealPolicy revealPolicy;
    private final ReplacementEvaluationService replacementService;

    public RevealCoordinationService(
            ProtectionEvaluationService protectionService,
            RevealPolicy revealPolicy,
            ReplacementEvaluationService replacementService
    ) {
        this.protectionService = Objects.requireNonNull(protectionService, "protectionService");
        this.revealPolicy = Objects.requireNonNull(revealPolicy, "revealPolicy");
        this.replacementService = Objects.requireNonNull(replacementService, "replacementService");
    }

    public ReplacementResult evaluate(
            BlockIdentity block,
            ObservationDecision observationDecision,
            List<ReplacementRepresentation> availableRepresentations
    ) {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(observationDecision, "observationDecision");
        Objects.requireNonNull(availableRepresentations, "availableRepresentations");

        try {
            ProtectionDecision protectionDecision = protectionService.evaluate(block);
            RevealDecision revealDecision = revealPolicy.evaluate(
                    new RevealContext(protectionDecision, observationDecision)
            );

            if (revealDecision == RevealDecision.REVEAL
                    || protectionDecision == ProtectionDecision.NOT_PROTECTED) {
                return ReplacementResult.keepVisible();
            }

            return replacementService.evaluate(
                    new ReplacementContext(block, availableRepresentations)
            );
        } catch (RuntimeException ignored) {
            return ReplacementResult.keepVisible();
        }
    }
}

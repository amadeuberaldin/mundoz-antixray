package com.amadeu.mundozantixray.application.representation;

import com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;

/**
 * Holds the minimum disclosure state for one representation residency.
 */
public final class RepresentationDisclosureLifecycle {
    private final Set<AuthoritativeInformationSubject> visibilityCommitted =
            Collections.newSetFromMap(new IdentityHashMap<>());

    public ReplacementResult approve(
            AuthoritativeInformationSubject subject,
            ReplacementResult desiredRepresentation
    ) {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(desiredRepresentation, "desiredRepresentation");

        return visibilityCommitted.contains(subject)
                ? ReplacementResult.keepVisible()
                : desiredRepresentation;
    }

    /** Read-only, exact-subject query in this residency's existing commitment set. */
    public boolean isVisibilityCommitted(AuthoritativeInformationSubject subject) {
        return visibilityCommitted.contains(Objects.requireNonNull(subject, "subject"));
    }

    /**
     * Irrevocably commits this subject to authoritative visibility for the
     * current residency, whether the following output attempt succeeds or
     * fails.
     */
    public void commitVisibility(
            AuthoritativeInformationSubject subject
    ) {
        visibilityCommitted.add(
                Objects.requireNonNull(subject, "subject")
        );
    }
}

package com.amadeu.mundozantixray.application.representation;

import com.amadeu.mundozantixray.domain.model.AuthoritativeInformationSubject;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.model.ReplacementResult;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RepresentationDisclosureLifecycleTest {
    private static final ReplacementResult REPLACE =
            ReplacementResult.replaceWith(ReplacementRepresentation.STONE);
    private static final ReplacementResult KEEP_VISIBLE =
            ReplacementResult.keepVisible();

    @Test
    void commitmentQueryIsReadOnlyExactAndResidencyLocal() {
        var first = new RepresentationDisclosureLifecycle();
        var second = new RepresentationDisclosureLifecycle();
        var subject = AuthoritativeInformationSubject.create();
        var other = AuthoritativeInformationSubject.create();
        assertEquals(false, first.isVisibilityCommitted(subject));
        assertSame(REPLACE, first.approve(subject, REPLACE));
        first.commitVisibility(subject);
        assertEquals(true, first.isVisibilityCommitted(subject));
        assertEquals(false, first.isVisibilityCommitted(other));
        assertEquals(false, second.isVisibilityCommitted(subject));
        assertThrows(NullPointerException.class, () -> first.isVisibilityCommitted(null));
    }

    @Test
    void undisclosedSubjectPreservesDesiredReplacement() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subject =
                AuthoritativeInformationSubject.create();

        assertSame(REPLACE, lifecycle.approve(subject, REPLACE));
    }

    @Test
    void undisclosedSubjectPreservesDesiredVisibility() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subject =
                AuthoritativeInformationSubject.create();

        assertSame(KEEP_VISIBLE, lifecycle.approve(subject, KEEP_VISIBLE));
    }

    @Test
    void approvalAloneDoesNotCommitVisibility() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subject =
                AuthoritativeInformationSubject.create();

        assertSame(KEEP_VISIBLE, lifecycle.approve(subject, KEEP_VISIBLE));
        assertSame(REPLACE, lifecycle.approve(subject, REPLACE));
    }

    @Test
    void committedSubjectCannotReturnToReplacement() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subject =
                AuthoritativeInformationSubject.create();

        lifecycle.commitVisibility(subject);

        assertEquals(KEEP_VISIBLE, lifecycle.approve(subject, REPLACE));
        assertEquals(KEEP_VISIBLE, lifecycle.approve(subject, KEEP_VISIBLE));
    }

    @Test
    void sameResidencyResendCannotRehideCommittedInformation() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subject =
                AuthoritativeInformationSubject.create();

        assertSame(REPLACE, lifecycle.approve(subject, REPLACE));
        assertSame(KEEP_VISIBLE, lifecycle.approve(subject, KEEP_VISIBLE));
        lifecycle.commitVisibility(subject);

        assertEquals(KEEP_VISIBLE, lifecycle.approve(subject, REPLACE));
        assertEquals(KEEP_VISIBLE, lifecycle.approve(subject, REPLACE));
    }

    @Test
    void distinctOccurrenceDoesNotInheritDisclosure() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subjectA =
                AuthoritativeInformationSubject.create();
        AuthoritativeInformationSubject subjectB =
                AuthoritativeInformationSubject.create();

        assertNotSame(subjectA, subjectB);
        assertNotEquals(subjectA, subjectB);

        lifecycle.commitVisibility(subjectA);

        assertEquals(KEEP_VISIBLE, lifecycle.approve(subjectA, REPLACE));
        assertSame(REPLACE, lifecycle.approve(subjectB, REPLACE));
    }

    @Test
    void commitmentIsIdempotent() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subject =
                AuthoritativeInformationSubject.create();

        lifecycle.commitVisibility(subject);
        lifecycle.commitVisibility(subject);

        assertEquals(KEEP_VISIBLE, lifecycle.approve(subject, REPLACE));
    }

    @Test
    void repeatedApprovalIsDeterministicAndDoesNotRetainDesiredResults() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subject =
                AuthoritativeInformationSubject.create();

        assertSame(REPLACE, lifecycle.approve(subject, REPLACE));
        assertSame(REPLACE, lifecycle.approve(subject, REPLACE));
        assertSame(KEEP_VISIBLE, lifecycle.approve(subject, KEEP_VISIBLE));
        assertSame(REPLACE, lifecycle.approve(subject, REPLACE));
    }

    @Test
    void nullContractsAreRejected() {
        RepresentationDisclosureLifecycle lifecycle =
                new RepresentationDisclosureLifecycle();
        AuthoritativeInformationSubject subject =
                AuthoritativeInformationSubject.create();

        assertThrows(
                NullPointerException.class,
                () -> lifecycle.approve(null, REPLACE)
        );
        assertThrows(
                NullPointerException.class,
                () -> lifecycle.approve(subject, null)
        );
        assertThrows(
                NullPointerException.class,
                () -> lifecycle.commitVisibility(null)
        );
    }

    @Test
    void lifecycleRetainsOnlyCommittedSubjectSet() {
        Field[] fields = RepresentationDisclosureLifecycle.class.getDeclaredFields();

        assertEquals(1, fields.length);
        assertEquals(Set.class, fields[0].getType());
    }
}

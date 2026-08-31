package com.amadeu.mundozantixray.domain.model;

/**
 * Opaque identity for one authoritative information occurrence.
 *
 * Distinct instances are distinct subjects. Minecraft runtime infrastructure
 * will later decide when an occurrence continues and when a new subject must
 * be created.
 */
public final class AuthoritativeInformationSubject {
    private AuthoritativeInformationSubject() {
    }

    public static AuthoritativeInformationSubject create() {
        return new AuthoritativeInformationSubject();
    }
}

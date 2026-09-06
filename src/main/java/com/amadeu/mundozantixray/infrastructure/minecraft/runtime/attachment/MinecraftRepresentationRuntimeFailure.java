package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.AttachmentSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Shared server-thread failure transition; never replaces or reactivates ownership. */
final class MinecraftRepresentationRuntimeFailure {
    private static final Logger LOGGER = LoggerFactory.getLogger("mundoz_antixray");

    private MinecraftRepresentationRuntimeFailure() {
    }

    // A null root means no trustworthy root was available. Revoke attachment access first.
    static void failOwnership(
            MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root,
            String message,
            RuntimeException failure
    ) {
        AttachmentSnapshot snapshot = attachment.snapshot();
        if (snapshot.state() == State.STARTING
                || snapshot.state() == State.ACTIVE
                || snapshot.state() == State.STOPPING) {
            attachment.fail();
        }
        if (root != null && root.state() == MinecraftServerRepresentationRuntime.State.ACTIVE) {
            try {
                root.fail();
            } catch (RuntimeException cleanupFailure) {
                if (failure != null && failure != cleanupFailure) {
                    failure.addSuppressed(cleanupFailure);
                }
                LOGGER.error("Representation failure cleanup also failed", cleanupFailure);
            }
        }
        if (failure == null) {
            LOGGER.error(message);
        } else {
            LOGGER.error(message, failure);
        }
    }
}

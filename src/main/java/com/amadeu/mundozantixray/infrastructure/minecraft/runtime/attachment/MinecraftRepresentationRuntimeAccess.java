package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

/** Per-instance access mixed into an exact MinecraftServer. */
public interface MinecraftRepresentationRuntimeAccess {
    /** Dormant session-authority query. Foundation ACTIVE is not representation authority.
     * No production override or activation mechanism exists until Blocker 4. */
    default boolean mundozAntiXray$isV2RepresentationAuthority() {
        return false;
    }

    MinecraftRepresentationRuntimeAttachment
            mundozAntiXray$representationRuntimeAttachment();
}

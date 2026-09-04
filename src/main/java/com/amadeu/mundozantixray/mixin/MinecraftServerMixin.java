package com.amadeu.mundozantixray.mixin;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin implements MinecraftRepresentationRuntimeAccess {
    @Unique
    private final MinecraftRepresentationRuntimeAttachment
            mundozAntiXray$representationRuntimeAttachment =
            new MinecraftRepresentationRuntimeAttachment((MinecraftServer) (Object) this);

    @Override
    public final MinecraftRepresentationRuntimeAttachment
            mundozAntiXray$representationRuntimeAttachment() {
        return mundozAntiXray$representationRuntimeAttachment;
    }
}

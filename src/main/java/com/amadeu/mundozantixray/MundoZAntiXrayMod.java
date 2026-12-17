package com.amadeu.mundozantixray;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftServerRepresentationLifecycleCoordinator;
import net.fabricmc.api.ModInitializer;

public class MundoZAntiXrayMod implements ModInitializer {
    public static final String MOD_ID = "mundoz_antixray";

    @Override
    public void onInitialize() {
        MinecraftServerRepresentationLifecycleCoordinator.register();
        System.out.println("[MundoZ AntiXray] Inicializado.");
    }
}

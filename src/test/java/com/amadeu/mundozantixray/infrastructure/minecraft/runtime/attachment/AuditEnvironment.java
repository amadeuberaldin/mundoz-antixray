package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import java.util.List;

/**
 * Expected environment supplied by Gradle, independently of the
 * Minecraft and Fabric versions observed by transformation processes.
 */
final class AuditEnvironment {

    private AuditEnvironment() {
    }

    static String minecraftVersion() {
        return requiredProperty("audit.minecraft.version");
    }

    static String jomlArgument() {
        String value = requiredProperty("joml.nounsafe");

        if (!"true".equals(value)) {
            throw new AssertionError("Audit requires JOML NIO");
        }

        return "-Djoml.nounsafe=" + value;
    }

    static void verifyInstalled(String output) {
        List<String> expected = List.of(
                "Loading Minecraft " + minecraftVersion()
                        + " with Fabric Loader "
                        + requiredProperty("audit.loader.version"),
                "fabric-api " + requiredProperty("audit.fabric.version"),
                "mixinextras " + requiredProperty("audit.mixinextras.version"),
                requiredProperty("audit.mixin.version")
        );

        for (String version : expected) {
            if (!output.contains(version)) {
                throw new AssertionError(
                        "Installed environment changed: expected "
                                + version + "\nActual output:\n" + output
                );
            }
        }
    }

    private static String requiredProperty(String name) {
        String value = System.getProperty(name);

        if (value == null || value.isBlank()) {
            throw new AssertionError(
                    "Missing audit configuration: " + name
            );
        }

        return value;
    }
}

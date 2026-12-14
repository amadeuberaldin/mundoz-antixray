package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

/** Approved experimental operation limits, not measured capacity or external configuration. */
public final class MinecraftRevelationLimits {
    private MinecraftRevelationLimits() { }
    public static final int SERVER_POSITIONS = 8192;
    public static final int LEVEL_POSITIONS = 4096;
    public static final int CHUNK_POSITIONS = 512;
    public static final int EXAMINATIONS = 256;
    public static final int EVALUATIONS = 64;
    public static final int STATUS_CHECKS = 256;
    public static final int ATTEMPTS = 2;
    public static final int TIMEOUT_TICKS = 40;
    public static final double RADIUS_SQUARED = 20.0 * 20.0;
}

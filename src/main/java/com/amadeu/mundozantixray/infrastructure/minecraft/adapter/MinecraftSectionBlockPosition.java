package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

public record MinecraftSectionBlockPosition(int x, int y, int z) {
    private static final int SECTION_SIZE = 16;

    public MinecraftSectionBlockPosition {
        validateCoordinate("x", x);
        validateCoordinate("y", y);
        validateCoordinate("z", z);
    }

    private static void validateCoordinate(String name, int coordinate) {
        if (coordinate < 0 || coordinate >= SECTION_SIZE) {
            throw new IllegalArgumentException(
                    name + " must be between 0 and 15: " + coordinate
            );
        }
    }
}

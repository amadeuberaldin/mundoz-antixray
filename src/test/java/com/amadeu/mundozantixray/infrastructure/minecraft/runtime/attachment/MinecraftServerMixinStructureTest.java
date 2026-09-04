package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.mixin.MinecraftServerMixin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftServerMixinStructureTest {
    @Test
    void mixinImplementsOnlyRuntimeAccess() {
        assertArrayEquals(
                new Class<?>[]{MinecraftRepresentationRuntimeAccess.class},
                MinecraftServerMixin.class.getInterfaces()
        );
    }

    @Test
    void mixinOwnsOneFinalInstanceAttachmentFieldAndOnePlainAccessor() {
        Field[] fields = MinecraftServerMixin.class.getDeclaredFields();
        Method[] methods = MinecraftServerMixin.class.getDeclaredMethods();

        assertEquals(1, fields.length);
        assertEquals(MinecraftRepresentationRuntimeAttachment.class, fields[0].getType());
        assertTrue(Modifier.isPrivate(fields[0].getModifiers()));
        assertTrue(Modifier.isFinal(fields[0].getModifiers()));
        assertFalse(Modifier.isStatic(fields[0].getModifiers()));

        assertEquals(1, methods.length);
        assertEquals(
                "mundozAntiXray$representationRuntimeAttachment",
                methods[0].getName()
        );
        assertEquals(MinecraftRepresentationRuntimeAttachment.class,
                methods[0].getReturnType());
        assertEquals(0, methods[0].getParameterCount());
        assertTrue(Modifier.isFinal(methods[0].getModifiers()));
    }

    @Test
    void mixinDeclaresNoMinecraftMethodInterceptionAnnotations() {
        boolean interceptionPresent = Arrays.stream(MinecraftServerMixin.class
                        .getDeclaredMethods())
                .flatMap(method -> Arrays.stream(method.getDeclaredAnnotations()))
                .map(annotation -> annotation.annotationType().getName())
                .anyMatch(name -> name.contains(".injection.")
                        || name.contains("WrapOperation")
                        || name.contains("Modify"));

        assertFalse(interceptionPresent);
    }
}

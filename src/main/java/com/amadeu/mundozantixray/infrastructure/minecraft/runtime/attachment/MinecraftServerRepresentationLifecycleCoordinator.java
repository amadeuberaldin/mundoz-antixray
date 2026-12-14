package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.AttachmentSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/** Owns Fabric runtime lifecycle and the authority-gated correction tick callback. */
public final class MinecraftServerRepresentationLifecycleCoordinator {
    private static final Logger LOGGER = LoggerFactory.getLogger("mundoz_antixray");

    private final Map<MinecraftServer, MinecraftCorrectionTickDriver> correctionDrivers = new IdentityHashMap<>();

    private static boolean registered;

    public static synchronized void register() {
        if (registered) return;
        MinecraftServerRepresentationLifecycleCoordinator coordinator =
                new MinecraftServerRepresentationLifecycleCoordinator();
        ServerLifecycleEvents.SERVER_STARTING.register(coordinator::onServerStarting);
        ServerLevelEvents.LOAD.register(coordinator::onLevelLoad);
        ServerLifecycleEvents.SERVER_STARTED.register(coordinator::onServerStarted);
        ServerLevelEvents.UNLOAD.register(coordinator::onLevelUnload);
        ServerLifecycleEvents.SERVER_STOPPING.register(coordinator::onServerStopping);
        ServerLifecycleEvents.SERVER_STOPPED.register(coordinator::onServerStopped);
        ServerTickEvents.END_SERVER_TICK.register(coordinator::onEndServerTick);
        ServerChunkEvents.CHUNK_UNLOAD.register(coordinator::onChunkUnavailable);
        ServerChunkEvents.FULL_CHUNK_STATUS_CHANGE.register((level, chunk, oldStatus, newStatus) -> {
            if (!newStatus.isOrAfter(FullChunkStatus.FULL)) coordinator.onChunkUnavailable(level, chunk);
        });
        registered = true;
    }

    public void onEndServerTick(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        if (!server.isSameThread()) throw new IllegalStateException("Correction tick requires the server thread");
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        if (!access.mundozAntiXray$isV2RepresentationAuthority()) return;
        var snapshot = access.mundozAntiXray$representationRuntimeAttachment().snapshot();
        var root = snapshot.operationalRoot().orElse(null);
        if (root == null) {
            closeDriver(server);
            if (snapshot.state() == State.STOPPING || snapshot.state() == State.STOPPED) return;
            throw new IllegalStateException("Selected V2 correction ownership is unavailable");
        }
        if (root.server() != server) throw new IllegalStateException("Foreign correction root");
        var driver = correctionDrivers.get(server);
        if (driver != null && !driver.owns(root)) {
            closeDriver(server);
            throw new IllegalStateException("Correction root changed without lifecycle cleanup");
        }
        if (driver == null) {
            driver = new MinecraftCorrectionTickDriver(root);
            correctionDrivers.put(server, driver);
        }
        try {
            driver.tick();
            var revelation = root.existingRevelation();
            if (revelation != null) revelation.tick();
        }
        finally {
            if (access.mundozAntiXray$representationRuntimeAttachment().snapshot().operationalRoot().orElse(null) != root
                    || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE) closeDriver(server);
        }
    }

    public void onChunkUnavailable(ServerLevel level, LevelChunk chunk) {
        if (!(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()) return;
        var root = access.mundozAntiXray$representationRuntimeAttachment().snapshot().diagnosticRoot().orElse(null);
        if (root != null && root.existingRevelation() != null) root.existingRevelation().removeChunk(level, chunk);
    }

    private void closeDriver(MinecraftServer server) {
        var driver = correctionDrivers.remove(server);
        if (driver != null) driver.close();
    }

    public void onServerStarting(MinecraftServer server) {
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        AttachmentSnapshot snapshot = attachment.snapshot();
        if (snapshot.state() != State.INACTIVE) {
            throw new IllegalStateException(
                    "Representation ownership already started: " + snapshot.state()
            );
        }
        closeDriver(server);
        attachment.beginStarting(new MinecraftServerRepresentationRuntime(server));
    }

    public void onLevelLoad(MinecraftServer server, ServerLevel level) {
        requireLevelServer(server, level);
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        AttachmentSnapshot snapshot = attachment.snapshot();
        if (snapshot.state() == State.FAILED || snapshot.state() == State.STOPPING) {
            LOGGER.error("Ignoring level LOAD after representation ownership became {}",
                    snapshot.state());
            return;
        }
        if (snapshot.state() != State.STARTING && snapshot.state() != State.ACTIVE) {
            throw new IllegalStateException(
                    "Level LOAD is invalid in attachment state: " + snapshot.state()
            );
        }

        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot);
        try {
            root.registerLevel(level);
        } catch (RuntimeException registrationFailure) {
            failOwnership(attachment, root, "Exact ServerLevel registration failed",
                    registrationFailure);
        }
    }

    public void onServerStarted(MinecraftServer server) {
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        AttachmentSnapshot snapshot = attachment.snapshot();
        if (snapshot.state() == State.FAILED) {
            LOGGER.error("Representation ownership remains failed at SERVER_STARTED");
            return;
        }
        if (snapshot.state() != State.STARTING) {
            throw new IllegalStateException(
                    "SERVER_STARTED is invalid in attachment state: " + snapshot.state()
            );
        }

        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot);
        try {
            verifyExactLevelOwnership(server, root);
            attachment.activate();
        } catch (RuntimeException activationFailure) {
            failOwnership(attachment, root,
                    "Representation ownership startup validation failed", activationFailure);
        }
    }

    public void onLevelUnload(MinecraftServer server, ServerLevel level) {
        requireLevelServer(server, level);
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        var driver = correctionDrivers.get(server);
        if (driver != null) driver.removeLevel(level);
        AttachmentSnapshot snapshot = attachment.snapshot();
        if (snapshot.state() == State.STOPPING) {
            assertShutdownLevelCleanup(snapshot, level);
            return;
        }
        if (snapshot.state() == State.FAILED) {
            removeFailedOwnershipIfPresent(snapshot, level);
            return;
        }
        if (snapshot.state() != State.ACTIVE) {
            throw new IllegalStateException(
                    "Level UNLOAD is invalid in attachment state: " + snapshot.state()
            );
        }

        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot);
        try {
            root.removeLevel(level);
            if (!root.failedLevelRuntimes().isEmpty()) {
                throw new IllegalStateException("ServerLevel cleanup failed");
            }
        } catch (RuntimeException removalFailure) {
            failOwnership(attachment, root, "Exact ServerLevel removal failed",
                    removalFailure);
        }
    }

    public void onServerStopping(MinecraftServer server) {
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        closeDriver(server);
        AttachmentSnapshot snapshot = attachment.snapshot();
        if (snapshot.state() == State.STOPPED) {
            LOGGER.error("Duplicate SERVER_STOPPING after terminal detachment");
            return;
        }
        if (snapshot.state() == State.INACTIVE) {
            throw new IllegalStateException(
                    "SERVER_STOPPING is invalid in attachment state: " + snapshot.state()
            );
        }

        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot);
        if (snapshot.state() == State.STARTING) {
            failOwnership(attachment, root,
                    "SERVER_STOPPING arrived before startup validation", null);
            closeFailedRootIfOwnershipRemains(root);
            return;
        }
        if (snapshot.state() == State.ACTIVE) {
            attachment.beginStopping();
            closeRootAfterOperationalRevocation(attachment, root);
            return;
        }
        if (snapshot.state() == State.STOPPING) {
            LOGGER.error("Duplicate SERVER_STOPPING callback");
            return;
        }

        closeFailedRootIfOwnershipRemains(root);
    }

    public void onServerStopped(MinecraftServer server) {
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        closeDriver(server);
        AttachmentSnapshot snapshot = attachment.snapshot();
        if (snapshot.state() == State.STOPPED) {
            LOGGER.error("Duplicate SERVER_STOPPED callback");
            return;
        }
        if (snapshot.state() == State.INACTIVE) {
            throw new IllegalStateException("SERVER_STOPPED arrived before ownership startup");
        }

        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot);
        if (snapshot.state() == State.STARTING || snapshot.state() == State.ACTIVE) {
            LOGGER.error("SERVER_STOPPED arrived before SERVER_STOPPING; failing ownership");
            failOwnership(attachment, root, "Missed representation shutdown ordering", null);
            closeFailedRootIfOwnershipRemains(root);
        } else if (snapshot.state() == State.STOPPING) {
            if (root.state() == MinecraftServerRepresentationRuntime.State.ACTIVE
                    || !root.registeredLevels().isEmpty()) {
                LOGGER.error("SERVER_STOPPED found incomplete representation cleanup");
                closeRootAfterOperationalRevocation(attachment, root);
            }
        } else {
            closeFailedRootIfOwnershipRemains(root);
        }

        AttachmentSnapshot terminal = attachment.snapshot();
        MinecraftServerRepresentationRuntime terminalRoot = diagnosticRoot(terminal);
        if (terminalRoot.state() == MinecraftServerRepresentationRuntime.State.FAILED) {
            LOGGER.error("Detaching failed representation ownership with {} failed levels",
                    terminalRoot.failedLevelRuntimes().size());
        }
        attachment.stop();
    }

    private static void verifyExactLevelOwnership(
            MinecraftServer server,
            MinecraftServerRepresentationRuntime root
    ) {
        Map<ServerLevel, Boolean> currentLevels = new IdentityHashMap<>();
        for (ServerLevel level : server.getAllLevels()) {
            if (level == null || level.getServer() != server
                    || currentLevels.put(level, Boolean.TRUE) != null) {
                throw new IllegalStateException("Invalid exact ServerLevel inventory");
            }
        }

        List<ServerLevel> registeredLevels = root.registeredLevels();
        if (registeredLevels.size() != currentLevels.size()) {
            throw new IllegalStateException("Incomplete exact ServerLevel ownership");
        }
        for (ServerLevel level : registeredLevels) {
            if (!currentLevels.containsKey(level)) {
                throw new IllegalStateException("Unexpected exact ServerLevel ownership");
            }
        }
    }

    private static void assertShutdownLevelCleanup(
            AttachmentSnapshot snapshot,
            ServerLevel level
    ) {
        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot);
        if (containsIdentity(root.registeredLevels(), level)) {
            throw new IllegalStateException(
                    "ServerLevel UNLOAD preceded representation root cleanup"
            );
        }
    }

    private static void removeFailedOwnershipIfPresent(
            AttachmentSnapshot snapshot,
            ServerLevel level
    ) {
        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot);
        if (containsIdentity(root.registeredLevels(), level)) {
            root.removeLevel(level);
        }
    }

    private static void closeRootAfterOperationalRevocation(
            MinecraftRepresentationRuntimeAttachment attachment,
            MinecraftServerRepresentationRuntime root
    ) {
        try {
            root.close();
        } catch (RuntimeException cleanupFailure) {
            failOwnership(attachment, root, "Representation root cleanup failed",
                    cleanupFailure);
            return;
        }
        if (root.state() == MinecraftServerRepresentationRuntime.State.FAILED) {
            attachment.fail();
            LOGGER.error("Representation root cleanup retained failure diagnostics");
        }
    }

    private static void closeFailedRootIfOwnershipRemains(
            MinecraftServerRepresentationRuntime root
    ) {
        if (root.state() == MinecraftServerRepresentationRuntime.State.ACTIVE
                || !root.registeredLevels().isEmpty()) {
            root.close();
        }
    }

    private static MinecraftRepresentationRuntimeAttachment attachment(
            MinecraftServer server
    ) {
        MinecraftServer requiredServer = Objects.requireNonNull(server, "server");
        if (!requiredServer.isSameThread()) {
            throw new IllegalStateException("Lifecycle callback must run on the server thread");
        }
        if (!(requiredServer instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        return access.mundozAntiXray$representationRuntimeAttachment();
    }

    private static MinecraftServerRepresentationRuntime diagnosticRoot(
            AttachmentSnapshot snapshot
    ) {
        return snapshot.diagnosticRoot().orElseThrow(
                () -> new IllegalStateException("Representation root is absent")
        );
    }

    private static void requireLevelServer(MinecraftServer server, ServerLevel level) {
        Objects.requireNonNull(server, "server");
        ServerLevel requiredLevel = Objects.requireNonNull(level, "level");
        if (requiredLevel.getServer() != server) {
            throw new IllegalArgumentException("ServerLevel belongs to another server");
        }
    }

    private static boolean containsIdentity(List<ServerLevel> levels, ServerLevel expected) {
        for (ServerLevel level : levels) {
            if (level == expected) {
                return true;
            }
        }
        return false;
    }
}

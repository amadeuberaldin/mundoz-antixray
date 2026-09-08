package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.AttachmentSnapshot;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAttachment.State;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.util.Objects;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeFailure.failOwnership;

/**
 * Stateless lifecycle policy for exact Minecraft tracking-view membership changes.
 *
 * <p>Call additions/removals only for actual tracking-view membership changes,
 * before the corresponding Minecraft consumer. Readiness and resends are not
 * additions. The caller owns Minecraft consumer invocation; this adapter never
 * invokes it and its result grants no representation/output authority.</p>
 *
 * <p>Null inputs, absent server/accessor/attachment, a foreign-server root from
 * a broken accessor, and wrong-thread execution are contract failures that
 * propagate. Recoverable ownership failures revoke capability before returning. No work is scheduled or deferred.</p>
 */
public final class MinecraftRepresentationTrackingAdapter {
    public Result onTrackingAdded(ServerLevel level, ServerPlayer player, ChunkPos chunk) {
        return track(level, player, chunk, true);
    }

    public Result onTrackingRemoved(ServerLevel level, ServerPlayer player, ChunkPos chunk) {
        return track(level, player, chunk, false);
    }

    /** Runs the exact vanilla removal once, then tears down leftovers even on exceptional exit. */
    public void removePlayerWithCleanup(ServerLevel level, ServerPlayer player, Runnable removal) {
        Objects.requireNonNull(removal, "removal");
        RuntimeException originalFailure = null;
        try {
            removal.run();
        } catch (RuntimeException failure) {
            originalFailure = failure;
            throw failure;
        } finally {
            try {
                onPlayerRemoved(level, player);
            } catch (RuntimeException cleanupFailure) {
                if (originalFailure == null) throw cleanupFailure;
                if (cleanupFailure != originalFailure) originalFailure.addSuppressed(cleanupFailure);
            }
        }
    }

    /**
     * Defensive teardown after vanilla removal has had its tracking opportunity.
     * The supplied old level and player object remain authoritative even after
     * teleport/respawn. Empty ownership is normal; this never creates residency.
     */
    Result onPlayerRemoved(ServerLevel level, ServerPlayer player) {
        MinecraftServer server = trackingServer(level);
        Objects.requireNonNull(player, "player");
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        AttachmentSnapshot snapshot = attachment.snapshot();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot, server);

        try {
            if (snapshot.state() == State.INACTIVE) return Result.INACTIVE;
            if (snapshot.state() == State.STOPPED) return Result.OWNERSHIP_REVOKED;
            if (root == null) throw new IllegalStateException("Player cleanup root is unavailable");

            // Clean before health validation: failed levels retain teardown ownership.
            // Detached diagnostic children have already closed their residency maps.
            MinecraftServerLevelRepresentationRuntime runtime = root.findLevel(level).orElse(null);
            if (runtime != null) {
                if (runtime.level() != level) {
                    throw new IllegalStateException("Player cleanup runtime belongs to another exact level");
                }
                runtime.closeAllForPlayerIncarnation(player);
            }
            if (snapshot.state() == State.STOPPING || snapshot.state() == State.FAILED) {
                if ((snapshot.state() == State.FAILED
                        && root.state() == MinecraftServerRepresentationRuntime.State.ACTIVE)
                        || root.state() == MinecraftServerRepresentationRuntime.State.FAILED
                        || (runtime != null
                        && runtime.state() == MinecraftServerLevelRepresentationRuntime.State.FAILED)) {
                    failOwnership(attachment, root, "Player teardown retains failed ownership", null);
                }
                return Result.OWNERSHIP_REVOKED;
            }
            if (snapshot.state() != State.ACTIVE) {
                throw new IllegalStateException("Player removal preceded ownership activation");
            }
            requireActiveRoot(root);
            if (runtime == null) throw new IllegalStateException("Exact player cleanup level is absent");
            requireActiveLevel(runtime, level);
            if (attachment.snapshot().operationalRoot().orElse(null) != root) {
                throw new IllegalStateException("Player cleanup attachment lost operational ownership");
            }
            return Result.ACCEPTED;
        } catch (RuntimeException failure) {
            failOwnership(attachment, root, "Representation player cleanup failed", failure);
            return Result.OWNERSHIP_REVOKED;
        }
    }

    /**
     * Reports a vanilla consumer failure after a membership operation returned
     * normally. The whole difference may be partially applied, so revoke the
     * server's trustworthy ownership rather than compensating one residency.
     * No player/chunk lookup or current player-level relationship is needed.
     *
     * <p>The caller must preserve the original exception if reporting itself
     * fails. Contract failures still propagate; fatal errors are not caught.</p>
     */
    public void onMinecraftTrackingConsumerFailure(
            ServerLevel level,
            RuntimeException originalFailure
    ) {
        MinecraftServer server = trackingServer(level);
        Objects.requireNonNull(originalFailure, "originalFailure");
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        MinecraftServerRepresentationRuntime root = diagnosticRoot(attachment.snapshot(), server);
        failOwnership(attachment, root, "Minecraft tracking consumer failed; ownership revoked",
                originalFailure);
    }

    private static Result track(
            ServerLevel level,
            ServerPlayer player,
            ChunkPos chunk,
            boolean added
    ) {
        MinecraftServer server = trackingServer(level);
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(chunk, "chunk");
        MinecraftRepresentationRuntimeAttachment attachment = attachment(server);
        AttachmentSnapshot snapshot = attachment.snapshot();
        MinecraftServerRepresentationRuntime root = diagnosticRoot(snapshot, server);

        try {
            if (snapshot.state() == State.INACTIVE) {
                return Result.INACTIVE;
            }
            if (snapshot.state() == State.STOPPED) {
                return Result.OWNERSHIP_REVOKED;
            }
            if (root == null) {
                throw new IllegalStateException("Tracking root is unavailable");
            }
            if (!chunk.isValid()) {
                throw new IllegalArgumentException("Invalid tracking chunk: " + chunk);
            }
            if (snapshot.state() == State.STARTING) {
                throw new IllegalStateException("Tracking preceded ownership activation");
            }
            if (snapshot.state() == State.STOPPING || snapshot.state() == State.FAILED) {
                if (snapshot.state() == State.FAILED
                        && root.state() == MinecraftServerRepresentationRuntime.State.ACTIVE) {
                    failOwnership(attachment, root, "Tracking found a root after attachment failure", null);
                }
                if (!added) {
                    boolean failedLevel = removeDuringTeardown(root, level, player, chunk);
                    if (snapshot.state() == State.STOPPING
                            && (root.state() == MinecraftServerRepresentationRuntime.State.FAILED
                            || failedLevel)) {
                        failOwnership(attachment, root,
                                "Tracking teardown retains failed ownership", null);
                    }
                }
                return Result.OWNERSHIP_REVOKED;
            }

            if (player.level() != level) {
                throw new IllegalArgumentException("Tracking player belongs to another exact level");
            }
            if (snapshot.operationalRoot().orElse(null) != root) {
                throw new IllegalStateException("Operational tracking root is unavailable");
            }
            requireActiveRoot(root);
            MinecraftServerLevelRepresentationRuntime levelRuntime = root.findLevel(level)
                    .orElseThrow(() -> new IllegalStateException("Exact tracking level is absent"));
            requireActiveLevel(levelRuntime, level);

            if (added) {
                MinecraftRepresentationResidency residency = levelRuntime.beginResidency(player, chunk);
                if (residency.state() != MinecraftRepresentationResidency.State.OPEN_PROTECTED
                        || residency.protectedState().isEmpty()
                        || levelRuntime.findResidency(player, chunk).orElse(null) != residency) {
                    throw new IllegalStateException("Tracking entry did not establish exact residency");
                }
            } else {
                levelRuntime.findResidency(player, chunk)
                        .orElseThrow(() -> new IllegalStateException("Exact tracking residency is absent"));
                levelRuntime.endResidency(player, chunk);
            }
            requireActiveRoot(root);
            requireActiveLevel(levelRuntime, level);
            if (attachment.snapshot().operationalRoot().orElse(null) != root) {
                throw new IllegalStateException("Tracking attachment lost operational ownership");
            }
            return Result.ACCEPTED;
        } catch (RuntimeException failure) {
            failOwnership(attachment, root, "Representation tracking ownership failed", failure);
            return Result.OWNERSHIP_REVOKED;
        }
    }

    private static MinecraftServer trackingServer(ServerLevel level) {
        Objects.requireNonNull(level, "level");
        MinecraftServer server = Objects.requireNonNull(level.getServer(), "level.server");
        if (!server.isSameThread()) {
            throw new IllegalStateException("Tracking callback must run on the server thread");
        }
        return server;
    }

    private static MinecraftRepresentationRuntimeAttachment attachment(MinecraftServer server) {
        if (!(server instanceof MinecraftRepresentationRuntimeAccess access)) {
            throw new IllegalStateException("MinecraftServer runtime accessor is unavailable");
        }
        return Objects.requireNonNull(
                access.mundozAntiXray$representationRuntimeAttachment(), "attachment"
        );
    }

    private static MinecraftServerRepresentationRuntime diagnosticRoot(
            AttachmentSnapshot snapshot,
            MinecraftServer server
    ) {
        MinecraftServerRepresentationRuntime root = snapshot.diagnosticRoot().orElse(null);
        // Never fail or traverse a foreign server's ownership supplied by a broken accessor.
        if (root != null && root.server() != server) {
            throw new IllegalStateException("Tracking accessor supplied another server's ownership");
        }
        return root;
    }

    private static boolean removeDuringTeardown(
            MinecraftServerRepresentationRuntime root,
            ServerLevel level,
            ServerPlayer player,
            ChunkPos chunk
    ) {
        // The supplied old level remains authoritative even if the player has since moved.
        MinecraftServerLevelRepresentationRuntime levelRuntime = root.findLevel(level).orElse(null);
        if (levelRuntime == null) {
            return false;
        }
        if (levelRuntime.level() != level) {
            throw new IllegalStateException("Teardown runtime belongs to another exact level");
        }
        if (levelRuntime.findResidency(player, chunk).isPresent()) {
            levelRuntime.endResidency(player, chunk);
        }
        return levelRuntime.state() == MinecraftServerLevelRepresentationRuntime.State.FAILED;
    }

    private static void requireActiveRoot(MinecraftServerRepresentationRuntime root) {
        if (root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE) {
            throw new IllegalStateException("Tracking root is not ACTIVE: " + root.state());
        }
    }

    private static void requireActiveLevel(
            MinecraftServerLevelRepresentationRuntime runtime,
            ServerLevel level
    ) {
        if (runtime.level() != level
                || runtime.state() != MinecraftServerLevelRepresentationRuntime.State.ACTIVE) {
            throw new IllegalStateException("Exact tracking level is not ACTIVE");
        }
    }

    public enum Result {
        /** The requested membership operation completed with healthy operational ownership. */
        ACCEPTED,
        /** Ownership is deliberately INACTIVE; no residency work was performed. */
        INACTIVE,
        /** Ownership failed or has been revoked for teardown; never an output decision. */
        OWNERSHIP_REVOKED
    }
}

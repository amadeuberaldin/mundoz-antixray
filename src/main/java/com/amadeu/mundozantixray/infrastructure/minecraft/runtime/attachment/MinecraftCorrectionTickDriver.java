package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment;

import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerLevelRepresentationRuntime;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.function.Function;

/** One exact server's level rotation. Existing services own all correction selection.
 * Limits are experimental operation counts, not validated latency or CPU guarantees. */
final class MinecraftCorrectionTickDriver implements AutoCloseable {
    static final int LEVEL_TURNS = 2;
    static final MinecraftCorrectionService.StepBudget BUDGET =
            new MinecraftCorrectionService.StepBudget(4, 16, 4, 32, 16, 1, 2, 8);
    static final MinecraftCorrectionService.ServicePolicy POLICY =
            new MinecraftCorrectionService.ServicePolicy((now, work) ->
                    work.summary().timing().map(t -> t.deadline()).orElseGet(() -> Math.addExact(now, 20)), 4, 1);

    private final MinecraftServerRepresentationRuntime root;
    private final Function<MinecraftServerLevelRepresentationRuntime, MinecraftCorrectionService.CorrectionHandoff> deliveries;
    // Runtime keys use exact identity (the final runtime type has Object equality).
    private final LinkedHashMap<MinecraftServerLevelRepresentationRuntime, MinecraftCorrectionService> services = new LinkedHashMap<>();
    private long now;
    private Integer lastServerTick;
    private boolean running, closed;

    MinecraftCorrectionTickDriver(MinecraftServerRepresentationRuntime root) {
        this(root, MinecraftAuthoritativeCorrectionDelivery::new);
    }

    MinecraftCorrectionTickDriver(MinecraftServerRepresentationRuntime root,
            Function<MinecraftServerLevelRepresentationRuntime, MinecraftCorrectionService.CorrectionHandoff> deliveries) {
        this.root = Objects.requireNonNull(root);
        this.deliveries = Objects.requireNonNull(deliveries);
    }

    boolean owns(MinecraftServerRepresentationRuntime expected) { return root == expected; }

    void tick() {
        requireOwner();
        if (running) throw new IllegalStateException("Nested correction driver tick");
        int stamp = root.server().getTickCount();
        if (lastServerTick != null && lastServerTick == stamp) return;
        lastServerTick = stamp; // Vanilla tick identity only deduplicates; it is not service time.
        long time = now;
        now = Math.incrementExact(now);
        running = true;
        try {
            // Membership snapshots contain only levels/runtimes; no iterator survives handoff.
            services.keySet().removeIf(runtime -> root.findLevel(runtime.level()).orElse(null) != runtime);
            for (ServerLevel level : root.registeredLevels()) {
                var runtime = root.findActiveLevel(level).orElseThrow(() ->
                        new IllegalStateException("Registered correction level is not active"));
                services.computeIfAbsent(runtime, this::service);
            }
            var turns = new ArrayList<MinecraftServerLevelRepresentationRuntime>(LEVEL_TURNS);
            int count = Math.min(LEVEL_TURNS, services.size());
            for (int i = 0; i < count; i++) {
                var selected = services.pollFirstEntry();
                services.putLast(selected.getKey(), selected.getValue());
                turns.add(selected.getKey());
            }
            for (var runtime : turns) {
                if (closed) return;
                requireOwner();
                if (root.findLevel(runtime.level()).orElse(null) != runtime) {
                    services.remove(runtime);
                    continue;
                }
                var readiness = new MinecraftCorrectionReadiness(runtime);
                readiness.healthy();
                try {
                    services.get(runtime).step(time, BUDGET);
                } catch (HandoffFailure failure) {
                    // Service has already restored the failed claim. Only delivery
                    // exceptions with still-healthy ownership are recoverable here.
                    requireOwner();
                    readiness.healthy();
                    LoggerFactory.getLogger("mundoz_antixray").warn(
                            "Correction handoff failed; retained work will retry on a later level turn", failure.getCause());
                }
            }
        } finally { running = false; }
    }

    private MinecraftCorrectionService service(MinecraftServerLevelRepresentationRuntime runtime) {
        var delivery = Objects.requireNonNull(deliveries.apply(runtime));
        return new MinecraftCorrectionService(runtime, POLICY, (work, completion) -> {
            try { return delivery.begin(work, completion); }
            catch (RuntimeException failure) {
                // Structural failures revoke ownership in the existing adapters.
                // Never classify a service/claim failure outside this boundary as retryable.
                requireOwner();
                new MinecraftCorrectionReadiness(runtime).healthy();
                throw new HandoffFailure(failure);
            }
        });
    }

    void removeLevel(ServerLevel level) {
        services.keySet().removeIf(runtime -> runtime.level() == level);
    }

    @Override public void close() { closed = true; services.clear(); }

    private void requireOwner() {
        if (closed || !root.server().isSameThread()
                || !(root.server() instanceof MinecraftRepresentationRuntimeAccess access)
                || access.mundozAntiXray$representationRuntimeAttachment().snapshot().operationalRoot().orElse(null) != root
                || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE) {
            throw new IllegalStateException("Exact correction driver ownership is unavailable");
        }
    }

    private static final class HandoffFailure extends RuntimeException {
        HandoffFailure(RuntimeException cause) { super(cause); }
    }
}

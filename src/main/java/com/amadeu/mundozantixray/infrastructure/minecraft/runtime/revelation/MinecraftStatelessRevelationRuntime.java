package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftExposureBlockClassifier;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftLocalRevelationEvaluator.Evaluation;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.attachment.MinecraftRepresentationRuntimeAccess;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftServerRepresentationRuntime;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TreeMap;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftRevelationLimits.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation.MinecraftStatelessRevelationDelivery.Status.*;

/** Server-thread operational ownership, serviced only by the existing end-server-tick callback. */
public final class MinecraftStatelessRevelationRuntime implements AutoCloseable {
    private static final MinecraftExposureBlockClassifier EXPOSURE = new MinecraftExposureBlockClassifier();
    private final MinecraftServerRepresentationRuntime root;
    private final MinecraftPendingRevelationWork.Capacity capacity = new MinecraftPendingRevelationWork.Capacity(SERVER_POSITIONS);
    private final LinkedHashMap<ServerLevel, LevelWork> levels = new LinkedHashMap<>();
    private final LinkedHashSet<Job> polling = new LinkedHashSet<>();
    private final TreeMap<Long, LinkedHashSet<Job>> deadlines = new TreeMap<>();
    private final MinecraftProximityRevelationEligibility proximity = new MinecraftProximityRevelationEligibility();
    private final MinecraftStatelessRevelationDelivery delivery = new MinecraftStatelessRevelationDelivery(EVALUATIONS, true);
    private Integer lastTick;
    private long now;
    private boolean closed, running;
    private long admissionFailures, failedAttempts, timeouts;
    private int lastExaminations, lastEvaluations, lastStatusChecks, lastExpirations;

    public MinecraftStatelessRevelationRuntime(MinecraftServerRepresentationRuntime root) { this.root = root; }

    /** Called only following a successful native storage operation. Rejections do not allocate runtime ownership. */
    public static MinecraftMutationRevelationAdmission.Result admitCurrent(LevelChunk source, BlockPos position,
            BlockState oldState, BlockState newState, boolean piston) {
        try {
            if (!(source.getLevel() instanceof ServerLevel level)
                    || !(level.getServer() instanceof MinecraftRepresentationRuntimeAccess access)
                    || !access.mundozAntiXray$isV2RepresentationAuthority()) return MinecraftMutationRevelationAdmission.Result.DISABLED;
            if (piston) return MinecraftMutationRevelationAdmission.Result.PISTON;
            if (!EXPOSURE.createsExposure(oldState, newState)) return MinecraftMutationRevelationAdmission.Result.IRRELEVANT;
            var root = access.mundozAntiXray$representationRuntimeAttachment().snapshot().operationalRoot().orElse(null);
            if (root == null || level.getServer().getLevel(level.dimension()) != level || root.findActiveLevel(level).isEmpty()) return MinecraftMutationRevelationAdmission.Result.UNOBSERVED;
            var runtime = root.revelation();
            var work = runtime.levels.computeIfAbsent(level, runtime::newLevel);
            var result = work.admission.admit(source, position, oldState, newState, false);
            if (result.status() == MinecraftMutationRevelationAdmission.Status.FAILED) runtime.admissionFailures++;
            return result;
        } catch (RuntimeException failure) {
            return MinecraftMutationRevelationAdmission.Result.failed(failure);
        }
    }

    private LevelWork newLevel(ServerLevel level) {
        return new LevelWork(level);
    }

    private void requireOwner() {
        if (closed || root.existingRevelation() != this || !root.server().isSameThread()
                || !(root.server() instanceof MinecraftRepresentationRuntimeAccess access)
                || !access.mundozAntiXray$isV2RepresentationAuthority()
                || access.mundozAntiXray$representationRuntimeAttachment().snapshot().operationalRoot().orElse(null) != root
                || root.state() != MinecraftServerRepresentationRuntime.State.ACTIVE) {
            throw new IllegalStateException("Stateless revelation ownership unavailable");
        }
    }

    public void tick() {
        requireOwner();
        int stamp = root.server().getTickCount();
        if (lastTick != null && lastTick == stamp) return;
        if (running) throw new IllegalStateException("Nested revelation tick");
        if (lastTick != null) now += Integer.toUnsignedLong(stamp - lastTick);
        lastTick = stamp;
        running = true;
        lastExaminations = lastEvaluations = lastStatusChecks = lastExpirations = 0;
        try {
            if (capacity.used == 0) return;
            // Only due entries, never an all-attempt scan. At most 64 attempts start per
            // tick; retained claims also cap overdue cleanup at 8192 after a skipped tick.
            while (!deadlines.isEmpty() && deadlines.firstKey() <= now) {
                var bucket = deadlines.pollFirstEntry().getValue();
                for (var job : bucket) {
                    job.deadline = -1;
                    if (job.attempt == null) continue;
                    lastExpirations++;
                    var outcome = job.attempt.outcome();
                    boolean missing = outcome.status() == PENDING;
                    if (missing) { timeouts++; job.attempt.cancel(); }
                    settle(job, outcome, missing);
                }
            }
            // Poll independently of eligibility. A stalled attempt cannot block a level.
            int pollTurns = Math.min(STATUS_CHECKS, polling.size());
            for (int i = 0; i < pollTurns && !polling.isEmpty(); i++) {
                var job = polling.removeFirst();
                polling.addLast(job);
                lastStatusChecks++;
                if (!validLevel(job.level)) { removeLevel(job.level.level); continue; }
                if (!job.level.pending.current(job.claim)) { discard(job); continue; }
                var outcome = job.attempt.outcome();
                if (outcome.status() != PENDING) settle(job, outcome, false);
            }
            int idleTurns = 0;
            while (capacity.used > 0 && lastExaminations < EXAMINATIONS && lastEvaluations < EVALUATIONS && !levels.isEmpty()) {
                var level = rotateLevel();
                if (!validLevel(level)) { lastExaminations++; removeLevel(level.level); continue; }
                if (level.serviceTick != now) {
                    level.serviceTick = now;
                    level.pendingTurns = level.pending.chunkCount();
                    level.jobTurns = level.jobs.size();
                }
                if (level.pendingTurns == 0 && level.jobTurns == 0) {
                    lastExaminations++;
                    if (++idleTurns >= levels.size()) break;
                    continue;
                }
                idleTurns = 0;
                level.retryTurn = !level.retryTurn;
                boolean retry = level.jobTurns > 0 && (level.retryTurn || level.pendingTurns == 0);
                var job = retry ? rotateJob(level) : null;
                if (retry) level.jobTurns--; else level.pendingTurns--;
                if (job != null) {
                    if (!level.pending.current(job.claim)) { lastExaminations++; discard(job); continue; }
                    if (job.attempt == null && job.servicedAt != now) service(job, false);
                    else lastExaminations++;
                } else if (!retry) {
                    var selection = level.pending.select(proximity, 1, EXAMINATIONS - lastExaminations,
                            EVALUATIONS - lastEvaluations);
                    lastExaminations += Math.max(1, selection.examined());
                    if (selection.claim() != null) {
                        job = new Job(level, selection.claim());
                        level.jobs.add(job);
                        service(job, true); // Selection just proved proximity; no repeated distance checks.
                    }
                }
            }
        } finally { running = false; }
    }

    private boolean validLevel(LevelWork level) {
        return level.level.getServer() == root.server() && root.server().getLevel(level.level.dimension()) == level.level
                && root.findActiveLevel(level.level).isPresent();
    }

    private LevelWork rotateLevel() {
        var entry = levels.pollFirstEntry();
        levels.putLast(entry.getKey(), entry.getValue());
        return entry.getValue();
    }

    private static Job rotateJob(LevelWork level) {
        if (level.jobs.isEmpty()) return null;
        var first = level.jobs.removeFirst();
        level.jobs.addLast(first);
        return first;
    }

    private void service(Job job, boolean alreadyEligible) {
        job.servicedAt = now;
        var claim = job.claim;
        var positions = new ArrayList<BlockPos>();
        var indices = new int[claim.size()];
        var players = alreadyEligible ? null : proximity.trackers(job.level.level, claim.owner().getPos());
        if (!alreadyEligible) {
            lastExaminations++;
            if (!proximity.nearSection(job.level.level, players, claim.owner().getPos(), claim.sectionY())) return;
        }
        for (int i = 0; i < claim.size() && lastEvaluations + positions.size() < EVALUATIONS; i++) {
            if (!claim.unsettled(i)) continue;
            if (!alreadyEligible) {
                if (lastExaminations == EXAMINATIONS) break;
                lastExaminations++;
                if (!proximity.nearCandidate(job.level.level, players, claim.position(i))) continue;
            }
            indices[positions.size()] = i;
            positions.add(BlockPos.of(claim.position(i)));
        }
        if (positions.isEmpty()) return;
        lastEvaluations += positions.size(); // Conservative charge even if recipients vanish before evaluation.
        job.indices = indices;
        job.selected = positions.size();
        try {
            job.attempt = delivery.evaluateAndDeliver(job.level.level, claim.owner(), positions);
            MinecraftStatelessRevelationDelivery.Outcome outcome = null;
            if (lastStatusChecks < STATUS_CHECKS) {
                lastStatusChecks++;
                outcome = job.attempt.outcome();
            }
            if (outcome != null && outcome.status() != PENDING) settle(job, outcome, false);
            else {
                polling.add(job);
                job.deadline = now + TIMEOUT_TICKS;
                deadlines.computeIfAbsent(job.deadline, ignored -> new LinkedHashSet<>()).add(job);
            }
        } catch (RuntimeException failure) {
            // No native mutation is in progress. A failed synchronous delivery is bounded
            // like a failed attempt; do not poison legacy ownership or disclose a chunk.
            boolean[] done = new boolean[claim.size()];
            failedAttempts++;
            for (int i = 0; i < job.selected; i++) {
                int index = indices[i];
                done[index] = ++job.failures[index] >= ATTEMPTS;
            }
            job.level.pending.settle(claim, done);
            clearAttempt(job);
            if (!claim.active()) job.level.jobs.remove(job);
        }
    }

    private void settle(Job job, MinecraftStatelessRevelationDelivery.Outcome outcome, boolean timedOut) {
        if (!job.level.pending.current(job.claim)) { discard(job); return; }
        boolean[] done = new boolean[job.claim.size()];
        boolean failure = timedOut || outcome.status() == DELIVERY_FAILED
                || (!outcome.deliveredPositives() && outcome.handoffs() > 0);
        if (failure) failedAttempts++;
        // Evaluation order is the supplied distinct position order. Missing entries
        // (e.g. no recipients) are retained, never fabricated as enclosed or delivered.
        List<MinecraftStatelessRevelationDelivery.TargetEvaluation> evaluated = outcome.evaluations();
        for (int i = 0; i < evaluated.size(); i++) {
            int index = job.indices[i];
            Evaluation evidence = evaluated.get(i).evaluation();
            if (evidence == Evaluation.NOT_PROTECTED || evidence == Evaluation.ENCLOSED
                    || (evidence == Evaluation.EXPOSED && outcome.deliveredPositives())) done[index] = true;
            else if (evidence == Evaluation.EXPOSED && failure) done[index] = ++job.failures[index] >= ATTEMPTS;
        }
        job.level.pending.settle(job.claim, done);
        clearAttempt(job);
        if (!job.claim.active()) job.level.jobs.remove(job);
    }

    private void clearAttempt(Job job) {
        polling.remove(job);
        if (job.deadline >= 0) {
            var bucket = deadlines.get(job.deadline);
            if (bucket != null) { bucket.remove(job); if (bucket.isEmpty()) deadlines.remove(job.deadline); }
        }
        if (job.attempt != null) job.attempt.cancel();
        job.attempt = null;
        job.deadline = -1;
        job.indices = null;
        job.selected = 0;
    }

    private void discard(Job job) {
        clearAttempt(job);
        if (job.claim.active()) job.level.pending.removeChunk(job.claim.owner());
        job.level.jobs.remove(job);
    }

    public void removeChunk(ServerLevel level, LevelChunk owner) {
        if (!root.server().isSameThread()) throw new IllegalStateException("Cleanup requires server thread");
        var work = levels.get(level);
        if (work == null) return;
        cancelChunkJobs(work, owner);
        work.pending.removeChunk(owner);
    }

    private void cancelChunkJobs(LevelWork work, LevelChunk owner) {
        var iterator = work.jobs.iterator();
        while (iterator.hasNext()) {
            var job = iterator.next();
            if (!job.claim.active() || job.claim.owner() == owner) { clearAttempt(job); iterator.remove(); }
        }
    }

    public void removeLevel(ServerLevel level) {
        if (!root.server().isSameThread()) throw new IllegalStateException("Cleanup requires server thread");
        var work = levels.remove(level);
        if (work == null) return;
        for (var job : work.jobs) clearAttempt(job);
        work.jobs.clear();
        work.pending.close();
    }

    @Override public void close() {
        if (!root.server().isSameThread()) throw new IllegalStateException("Cleanup requires server thread");
        while (!levels.isEmpty()) removeLevel(levels.firstEntry().getKey());
        deadlines.clear();
        closed = true;
    }

    public record Counters(int retained, long rejected, long admissionFailures, long failedAttempts, long timeouts,
                           int examinations, int evaluations, int statusChecks, int expirations) { }
    public Counters counters() {
        return new Counters(capacity.used, capacity.rejected, admissionFailures, failedAttempts, timeouts,
                lastExaminations, lastEvaluations, lastStatusChecks, lastExpirations);
    }

    private final class LevelWork {
        final ServerLevel level;
        final MinecraftPendingRevelationWork pending;
        final MinecraftMutationRevelationAdmission admission;
        final LinkedHashSet<Job> jobs = new LinkedHashSet<>();
        boolean retryTurn;
        long serviceTick = -1;
        int pendingTurns, jobTurns;
        LevelWork(ServerLevel level) {
            this.level = level;
            this.pending = new MinecraftPendingRevelationWork(level, LEVEL_POSITIONS, 6,
                    EVALUATIONS, CHUNK_POSITIONS, capacity, owner -> cancelChunkJobs(this, owner));
            admission = new MinecraftMutationRevelationAdmission(pending);
        }
    }

    private static final class Job {
        final LevelWork level;
        final MinecraftPendingRevelationWork.Claim claim;
        final byte[] failures;
        MinecraftStatelessRevelationDelivery.Attempt attempt;
        long deadline = -1;
        long servicedAt = -1;
        int[] indices;
        int selected;
        Job(LevelWork level, MinecraftPendingRevelationWork.Claim claim) {
            this.level = level;
            this.claim = claim;
            failures = new byte[claim.size()];
        }
    }
}

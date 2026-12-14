package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.revelation;

import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.Arrays;
import java.util.Objects;
import java.util.LinkedHashSet;
import java.util.Optional;

/**
 * Server-thread pending evaluations for one exact level. No world facts,
 * recipient history, scheduler or delivery authorization. Lifecycle callers must remove
 * unloaded chunks and close on level removal/shutdown; no hooks are registered here.
 */
public final class MinecraftPendingRevelationWork implements AutoCloseable {
    public enum Admission { ADDED, DUPLICATE, CAPACITY_EXHAUSTED, UNAVAILABLE, STALE_OWNER, NOT_PROTECTED }
    public enum Completion { COMPLETED, RESTORED, STALE }

    private final ServerLevel level;
    private final MinecraftServer server;
    private final int capacity, admissionLimit, claimLimit, minY, height;
    private final Long2ObjectLinkedOpenHashMap<ChunkWork> chunks = new Long2ObjectLinkedOpenHashMap<>();
    private int retained;
    private int claimed;
    private final Capacity shared;
    private final int chunkLimit;
    private final java.util.function.Consumer<LevelChunk> discarded;

    /** One server's reservation counter; no candidate storage or recovery policy. */
    static final class Capacity {
        final int limit;
        int used;
        long rejected;
        Capacity(int limit) { this.limit = limit; }
    }
    private boolean closed;

    /** Limits are supplied by the caller, not production defaults; zero capacity disables admission. */
    public MinecraftPendingRevelationWork(ServerLevel level, int capacity, int admissionLimit, int claimLimit) {
        this(level, capacity, admissionLimit, claimLimit, Integer.MAX_VALUE, new Capacity(capacity), ignored -> { });
    }

    MinecraftPendingRevelationWork(ServerLevel level, int capacity, int admissionLimit, int claimLimit,
            int chunkLimit, Capacity shared, java.util.function.Consumer<LevelChunk> discarded) {
        this.discarded = Objects.requireNonNull(discarded);
        this.shared = Objects.requireNonNull(shared);
        this.chunkLimit = chunkLimit;
        this.level = Objects.requireNonNull(level, "level");
        server = Objects.requireNonNull(level.getServer(), "server");
        requireThread();
        if (capacity < 0 || admissionLimit <= 0 || claimLimit <= 0 || chunkLimit <= 0 || shared.limit < 0) {
            throw new IllegalArgumentException("Invalid pending-work limits");
        }
        minY = level.getMinY();
        height = level.getHeight();
        if (height <= 0 || (height & 15) != 0 || (minY & 15) != 0) {
            throw new IllegalArgumentException("Invalid level build height");
        }
        this.capacity = capacity;
        this.admissionLimit = admissionLimit;
        this.claimLimit = claimLimit;
    }

    /**
     * One chunk resolution for the whole batch, at most admissionLimit positions. The
     * input array is never retained. Each outcome corresponds to its input position;
     * exhausted/unavailable entries remain the caller's responsibility. Structural
     * validation completes before admission, so malformed batches do not partially enter.
     */
    public Admission[] admit(LevelChunk owner, long[] positions) {
        requireOpen();
        Objects.requireNonNull(positions, "positions");
        if (positions.length > admissionLimit) throw new IllegalArgumentException("Admission batch exceeds limit");
        long key = validateOwner(owner);
        for (long position : positions) {
            if (ChunkPos.pack(BlockPos.getX(position) >> 4, BlockPos.getZ(position) >> 4) != key
                    || outsideHeight(BlockPos.getY(position))) {
                throw new IllegalArgumentException("Candidate outside supplied chunk/build height");
            }
        }
        var outcomes = new Admission[positions.length];
        if (positions.length == 0) return outcomes;
        Admission unavailable = availability(owner);
        if (unavailable != null) {
            Arrays.fill(outcomes, unavailable);
            return outcomes;
        }
        ChunkWork work = chunks.get(key);
        if (work != null && work.owner != owner) {
            discard(key, work); // A validated replacement cannot inherit old pending/claimed work.
            work = null;
        }
        for (int i = 0; i < positions.length; i++) {
            long position = positions[i];
            int sectionY = BlockPos.getY(position) >> 4;
            var pending = work == null ? null : work.sections.get(sectionY);
            if (pending != null && pending.contains(position)) {
                outcomes[i] = Admission.DUPLICATE;
            } else if (retained == capacity || shared.used == shared.limit
                    || (work != null && work.retained == chunkLimit)) {
                shared.rejected++;
                outcomes[i] = Admission.CAPACITY_EXHAUSTED;
            } else {
                if (work == null) {
                    work = new ChunkWork(owner);
                    chunks.put(key, work);
                }
                if (pending == null) {
                    pending = new LongLinkedOpenHashSet(2);
                    work.sections.put(sectionY, pending);
                }
                pending.add(position);
                adjust(1);
                work.retained++;
                outcomes[i] = Admission.ADDED;
            }
        }
        return outcomes;
    }

    ServerLevel level() { return level; }

    int admissionLimit() { return admissionLimit; }

    /** Storage query only, not proof of live ownership. Enables spatial selection without terrain scans. */
    public boolean hasPending(long chunkKey, int sectionY) {
        requireOpen();
        var work = chunks.get(chunkKey);
        return work != null && work.sections.containsKey(sectionY);
    }

    /**
     * Claims only the requested existing section in current pending order (initially
     * insertion order), with no membership scan. At most min(visitBudget, claimLimit)
     * positions move to an independent private primitive
     * array. Claimed entries remain charged to capacity. No iterator escapes this call.
     */
    public Optional<Claim> claim(LevelChunk owner, int sectionY, int visitBudget) {
        requireOpen();
        long key = validateOwner(owner);
        if (visitBudget < 0 || sectionY < (minY >> 4)
                || (long) sectionY >= ((long) minY + height) / 16) {
            throw new IllegalArgumentException("Invalid claim budget/section");
        }
        if (visitBudget == 0) return Optional.empty();
        if (availability(owner) != null) return Optional.empty();
        var work = chunks.get(key);
        if (work == null) return Optional.empty();
        if (work.owner != owner) {
            discard(key, work);
            return Optional.empty();
        }
        var pending = work.sections.get(sectionY);
        if (pending == null) return Optional.empty();
        int count = Math.min(pending.size(), Math.min(visitBudget, claimLimit));
        long[] positions = new long[count];
        for (int i = 0; i < count; i++) positions[i] = pending.removeFirstLong();
        if (pending.isEmpty()) work.sections.remove(sectionY);
        return Optional.of(newClaim(work, key, sectionY, positions));
    }

    /**
     * Rotate existing storage, not a second work index. Visit each chunk at most once
     * per turn and one rotating section within it; rejected candidates move to the tail.
     * No live iterator or player reference survives the call. Selected positions remain
     * pending until the complete bounded selection is ready, including on exceptions.
     */
    Optional<Claim> claimEligible(MinecraftProximityRevelationEligibility eligibility,
            int groupBudget, int candidateBudget) {
        return Optional.ofNullable(select(eligibility, groupBudget, candidateBudget, claimLimit).claim());
    }

    record Selection(Claim claim, int examined) { }

    Selection select(MinecraftProximityRevelationEligibility eligibility, int groupBudget,
            int examinationBudget, int selectionLimit) {
        requireOpen();
        if (groupBudget < 0 || examinationBudget < 0 || selectionLimit < 0) throw new IllegalArgumentException("Negative budget");
        int examined = 0;
        int turns = Math.min(groupBudget, chunks.size());
        for (int turn = 0; turn < turns && examined < examinationBudget && selectionLimit > 0; turn++) {
            long key = chunks.firstLongKey();
            var work = chunks.getAndMoveToLast(key);
            examined++; // Every visited group, including unavailable/claimed-only groups, is bounded.
            if (validateOwner(work.owner) != key) throw new IllegalArgumentException("Pending chunk coordinates changed");
            Admission unavailable = availability(work.owner);
            if (unavailable != null) { discard(key, work); continue; }
            if (work.sections.isEmpty()) continue;
            int sectionY = work.sections.firstIntKey();
            var pending = work.sections.getAndMoveToLast(sectionY);
            var players = eligibility.trackers(level, work.owner.getPos());
            if (!eligibility.nearSection(level, players, work.owner.getPos(), sectionY)) continue;
            int visits = Math.min(pending.size(), examinationBudget - examined);
            int maximumClaim = Math.min(visits, Math.min(claimLimit, selectionLimit));
            long[] selected = null;
            int count = 0;
            for (int i = 0; i < visits && count < maximumClaim; i++) {
                long position = pending.firstLong();
                examined++;
                if (eligibility.nearCandidate(level, players, position)) {
                    if (selected == null) selected = new long[maximumClaim];
                    selected[count++] = position;
                }
                pending.addAndMoveToLast(position);
            }
            if (count == 0) continue;
            long[] positions = count == selected.length ? selected : Arrays.copyOf(selected, count);
            for (long position : positions) pending.remove(position);
            if (pending.isEmpty()) work.sections.remove(sectionY);
            return new Selection(newClaim(work, key, sectionY, positions), examined);
        }
        return new Selection(null, examined);
    }

    private Claim newClaim(ChunkWork work, long key, int sectionY, long[] positions) {
        var claim = new Claim(work.owner, key, sectionY, positions);
        work.claims.add(claim);
        claimed += positions.length;
        return claim;
    }

    boolean current(Claim claim) {
        requireThread();
        var work = chunks.get(claim.chunkKey);
        return !closed && claim.active() && work != null && work.claims.contains(claim)
                && availability(claim.owner) == null;
    }

    /** Selective terminal settlement; newer pending/claimed arrivals are untouched. */
    void settle(Claim claim, boolean[] finished) {
        requireThread();
        var work = chunks.get(claim.chunkKey);
        if (closed || work == null || !work.claims.contains(claim)) return;
        if (finished.length != claim.size()) throw new IllegalArgumentException("Settlement length");
        for (int i = 0; i < finished.length; i++) if (finished[i] && !claim.settled[i]) {
            claim.settled[i] = true;
            claim.remaining--;
            claimed--;
            work.retained--;
            adjust(-1);
        }
        if (claim.remaining == 0) { work.claims.remove(claim); claim.release(); }
        if (work.retained == 0) chunks.remove(claim.chunkKey);
    }

    /**
     * Success settles this claim only, never newer arrivals. Failure restores its reserved
     * entries, merging newer duplicates. Unavailable FULL data also restores rather than
     * accepting success. A replaced owner cancels its obsolete work. Completion means
     * evaluation work was settled by the caller, not that any client received a packet.
     */
    public Completion complete(Claim claim, boolean successful) {
        requireThread();
        Objects.requireNonNull(claim);
        var work = chunks.get(claim.chunkKey);
        if (closed || work == null || !work.claims.contains(claim)) return Completion.STALE;
        Admission unavailable = availability(claim.owner);
        if (unavailable == Admission.STALE_OWNER) { discard(claim.chunkKey, work); return Completion.STALE; }
        if (successful && unavailable == null) {
            boolean[] all = new boolean[claim.size()];
            Arrays.fill(all, true);
            settle(claim, all);
            return Completion.COMPLETED;
        }
        var pending = work.sections.computeIfAbsent(claim.sectionY, ignored -> new LongLinkedOpenHashSet(2));
        for (int i = 0; i < claim.size(); i++) if (!claim.settled[i]) {
            if (!pending.add(claim.position(i))) { adjust(-1); work.retained--; }
        }
        claimed -= claim.remaining;
        work.claims.remove(claim);
        claim.release();
        return Completion.RESTORED;
    }

    /** Exact-owner cleanup: a late old-chunk notification cannot remove replacement work. */
    public boolean removeChunk(LevelChunk owner) {
        requireThread();
        long key = validateOwner(owner);
        var work = chunks.get(key);
        if (work == null || work.owner != owner) return false;
        discard(key, work);
        return true;
    }

    public int retainedSize() { requireThread(); return retained; }
    public int pendingSize() { requireThread(); return retained - claimed; }
    public int chunkCount() { requireThread(); return chunks.size(); }

    /** Idempotent level-removal/shutdown boundary; future admission is rejected. */
    @Override public void close() {
        requireThread();
        closed = true;
        for (var work : chunks.values()) for (var claim : work.claims) claim.release();
        chunks.clear();
        adjust(-retained);
        claimed = 0;
    }

    private void discard(long key, ChunkWork work) {
        discarded.accept(work.owner);
        for (var claim : work.claims) { claimed -= claim.remaining; claim.release(); }
        adjust(-work.retained);
        chunks.remove(key);
    }

    private void adjust(int delta) { retained += delta; shared.used += delta; }

    private long validateOwner(LevelChunk owner) {
        Objects.requireNonNull(owner, "owner");
        ChunkPos pos = Objects.requireNonNull(owner.getPos(), "chunk position");
        if (owner.getLevel() != level || !pos.isValid()
                || owner.getMinY() != minY || owner.getHeight() != height) {
            throw new IllegalArgumentException("Foreign or malformed chunk ownership");
        }
        return pos.pack();
    }

    /** One non-loading lookup, never neighbor or block-state access. */
    private Admission availability(LevelChunk owner) {
        ChunkPos pos = owner.getPos();
        LevelChunk current = level.getChunkSource().getChunkNow(pos.x(), pos.z());
        if (current != null && current != owner) return Admission.STALE_OWNER;
        return current == null || !owner.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                ? Admission.UNAVAILABLE : null;
    }

    private boolean outsideHeight(int y) { return y < minY || (long) y >= (long) minY + height; }
    private void requireOpen() {
        requireThread();
        if (closed) throw new IllegalStateException("Pending level ownership has ended");
    }
    private void requireThread() {
        if (level.getServer() != server || !server.isSameThread()) {
            throw new IllegalStateException("Pending work requires its exact server thread");
        }
    }

    private static final class ChunkWork {
        final LevelChunk owner;
        final Int2ObjectLinkedOpenHashMap<LongLinkedOpenHashSet> sections = new Int2ObjectLinkedOpenHashMap<>(2);
        final LinkedHashSet<Claim> claims = new LinkedHashSet<>();
        int retained;
        ChunkWork(LevelChunk owner) { this.owner = owner; }
    }

    /** Opaque one-use claim. Indexed reads expose no mutable array; terminal cleanup releases its data. */
    public static final class Claim {
        private LevelChunk owner;
        private final long chunkKey;
        private final int sectionY;
        private long[] positions;
        private boolean[] settled;
        private int remaining;
        private Claim(LevelChunk owner, long chunkKey, int sectionY, long[] positions) {
            this.owner = owner;
            this.chunkKey = chunkKey;
            this.sectionY = sectionY;
            this.positions = positions;
            this.settled = new boolean[positions.length];
            this.remaining = positions.length;
        }
        boolean active() { return positions != null; }
        boolean unsettled(int index) { requireActive(); return !settled[index]; }
        LevelChunk owner() { requireActive(); return owner; }
        int sectionY() { return sectionY; }
        public int size() { requireActive(); return positions.length; }
        public long position(int index) { requireActive(); return positions[index]; }
        private void requireActive() {
            if (positions == null) throw new IllegalStateException("Claim ownership has ended");
        }
        private void release() { owner = null; positions = null; settled = null; remaining = 0; }
    }
}

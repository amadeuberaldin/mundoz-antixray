package com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership;

import com.amadeu.mundozantixray.application.representation.RepresentationDisclosureLifecycle;
import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftProtectedSectionCandidate;
import com.amadeu.mundozantixray.infrastructure.minecraft.adapter.MinecraftSectionBlockPosition;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingFailure;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.binding.MinecraftResidencySubjectBinder.BindingFailureReason;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver;
import com.amadeu.mundozantixray.infrastructure.minecraft.runtime.mutation.MinecraftServerLevelAuthoritativeMutationObserver.ObservationResult;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.amadeu.mundozantixray.infrastructure.minecraft.runtime.ownership.MinecraftRepresentationResidency.CorrectionObligation.Scope.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MinecraftServerRepresentationRuntimeTest {
    private static final ChunkPos CHUNK = new ChunkPos(2, -3);
    private static final ChunkPos OTHER_CHUNK = new ChunkPos(3, -3);
    private static final int SECTION_Y = 4;
    private static final MinecraftProtectedSectionCandidate DIAMOND =
            new MinecraftProtectedSectionCandidate(
                    new MinecraftSectionBlockPosition(1, 2, 3),
                    BlockIdentity.DIAMOND_ORE
            );

    static {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void baselinePublicationRequiresExactOwnerComponentsAndAnActiveAttempt() {
        Fixture f = fixture();
        ServerPlayer player = player(f.level, UUID.randomUUID());
        var residency = f.levelRuntime.beginResidency(player, CHUNK);
        var components = residency.protectedState().orElseThrow();
        assertFalse(residency.baselineComplete());
        assertThrows(IllegalStateException.class, () ->
                f.levelRuntime.publishBaseline(player, residency, components));
        assertTrue(f.levelRuntime.beginBaseline(player, residency, components));
        assertFalse(f.levelRuntime.beginBaseline(player, residency, components));
        fixture().levelRuntime.endBaseline(player, residency);
        assertFalse(f.levelRuntime.beginBaseline(player, residency, components));
        var other = f.levelRuntime.beginResidency(player(f.level, UUID.randomUUID()), CHUNK);
        assertThrows(IllegalStateException.class, () ->
                f.levelRuntime.publishBaseline(player, residency, other.protectedState().orElseThrow()));
        f.levelRuntime.publishBaseline(player, residency, components);
        assertTrue(residency.baselineComplete());
        assertThrows(IllegalStateException.class, () ->
                f.levelRuntime.publishBaseline(player, residency, components));
        f.levelRuntime.endBaseline(player, residency);
        f.levelRuntime.endResidency(player, CHUNK);
        assertFalse(residency.baselineComplete());
        var fresh = f.levelRuntime.beginResidency(player, CHUNK);
        assertFalse(fresh.baselineComplete());
        assertThrows(IllegalStateException.class, () ->
                f.levelRuntime.publishBaseline(player, residency, components));
    }

    @Test
    void baselinePublicationCannotReopenVisibleOnlyOrUseAnotherOwner() {
        Fixture f = fixture();
        ServerPlayer player = player(f.level, UUID.randomUUID());
        var residency = f.levelRuntime.beginResidency(player, CHUNK);
        var components = residency.protectedState().orElseThrow();
        assertTrue(f.levelRuntime.beginBaseline(player, residency, components));
        var other = fixture();
        assertThrows(IllegalArgumentException.class, () ->
                other.levelRuntime.publishBaseline(player, residency, components));
        f.levelRuntime.invalidateAndPoisonChunk(CHUNK);
        assertThrows(IllegalStateException.class, () ->
                f.levelRuntime.publishBaseline(player, residency, components));
        assertFalse(residency.baselineComplete());
        assertTrue(residency.protectedState().isEmpty());
    }

    @Test
    void rootAndLevelOwnershipUseExactMinecraftIdentity() {
        Fixture fixture = fixture();
        ServerLevel equalLookingLevel = level(fixture.server);
        MinecraftServer otherServer = server();
        ServerLevel foreignLevel = level(otherServer);

        assertSame(fixture.levelRuntime, fixture.root.findLevel(fixture.level).orElseThrow());
        assertTrue(fixture.root.findLevel(equalLookingLevel).isEmpty());
        assertThrows(IllegalStateException.class, () -> fixture.root.registerLevel(fixture.level));
        assertThrows(IllegalArgumentException.class, () -> fixture.root.registerLevel(foreignLevel));
    }

    @Test
    void sameResidencyIsFoundAndDuplicateBeginCannotReplaceIt() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency =
                fixture.levelRuntime.beginResidency(player, CHUNK);

        assertSame(
                residency,
                fixture.levelRuntime.findResidency(player, CHUNK).orElseThrow()
        );
        assertThrows(
                IllegalStateException.class,
                () -> fixture.levelRuntime.beginResidency(player, CHUNK)
        );
        assertSame(
                residency,
                fixture.levelRuntime.findResidency(player, CHUNK).orElseThrow()
        );
    }

    @Test
    void exitRemovesResidencyAndReentryCreatesFreshProtectedState() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency first =
                fixture.levelRuntime.beginResidency(player, CHUNK);
        MinecraftResidencySubjectBinder firstBinder = binder(first);
        RepresentationDisclosureLifecycle firstDisclosure = disclosure(first);

        fixture.levelRuntime.endResidency(player, CHUNK);

        assertEquals(MinecraftRepresentationResidency.State.CLOSED, first.state());
        assertTrue(first.protectedState().isEmpty());
        assertTrue(fixture.levelRuntime.findResidency(player, CHUNK).isEmpty());
        assertThrows(
                IllegalStateException.class,
                () -> fixture.levelRuntime.endResidency(player, CHUNK)
        );

        MinecraftRepresentationResidency second =
                fixture.levelRuntime.beginResidency(player, CHUNK);
        assertNotSame(first, second);
        assertNotSame(firstBinder, binder(second));
        assertNotSame(firstDisclosure, disclosure(second));
    }

    @Test
    void playerIdentityDoesNotReuseOwnershipForSameUuid() {
        Fixture fixture = fixture();
        UUID uuid = UUID.randomUUID();
        ServerPlayer oldIncarnation = player(fixture.level, uuid);
        ServerPlayer newIncarnation = player(fixture.level, uuid);
        MinecraftRepresentationResidency oldResidency =
                fixture.levelRuntime.beginResidency(oldIncarnation, CHUNK);

        assertTrue(fixture.levelRuntime.findResidency(newIncarnation, CHUNK).isEmpty());
        MinecraftRepresentationResidency newResidency =
                fixture.levelRuntime.beginResidency(newIncarnation, CHUNK);

        assertNotSame(oldResidency, newResidency);
        assertNotSame(binder(oldResidency), binder(newResidency));
        assertNotSame(disclosure(oldResidency), disclosure(newResidency));
    }

    @Test
    void samePlayerObjectHasIndependentLevelOwnership() {
        Fixture fixture = fixture();
        ServerLevel destination = level(fixture.server);
        MinecraftServerLevelRepresentationRuntime destinationRuntime =
                fixture.root.registerLevel(destination);
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency oldResidency =
                fixture.levelRuntime.beginResidency(player, CHUNK);
        when(player.level()).thenReturn(destination);

        assertTrue(destinationRuntime.findResidency(player, CHUNK).isEmpty());
        MinecraftRepresentationResidency destinationResidency =
                destinationRuntime.beginResidency(player, CHUNK);

        assertNotSame(oldResidency, destinationResidency);
        assertNotSame(binder(oldResidency), binder(destinationResidency));
    }

    @Test
    void pendingWithoutOutputClosesWithoutCreatingTrackerInterest() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency =
                fixture.levelRuntime.beginResidency(player, CHUNK);

        fixture.levelRuntime.endResidency(player, CHUNK);

        assertEquals(MinecraftRepresentationResidency.State.CLOSED, residency.state());
        assertEquals(ENDED, residency.correctionObligation().scope());
        assertEquals(
                ObservationResult.UNWATCHED,
                observeDiamondDeparture(fixture, absolutePosition())
        );
    }

    @Test
    void normalExitReleasesBinderInterestExactlyOnce() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency =
                fixture.levelRuntime.beginResidency(player, CHUNK);
        bindDiamond(residency);

        fixture.levelRuntime.endResidency(player, CHUNK);

        assertEquals(
                ObservationResult.UNWATCHED,
                observeDiamondDeparture(fixture, absolutePosition())
        );
        fixture.root.closeAllForPlayerIncarnation(player);
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.ACTIVE,
                fixture.levelRuntime.state());
    }

    @Test
    void defensivePlayerCleanupIsIdentityScopedAndIdempotent() {
        Fixture fixture = fixture();
        ServerPlayer first = player(fixture.level, UUID.randomUUID());
        ServerPlayer second = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency firstResidency =
                fixture.levelRuntime.beginResidency(first, CHUNK);
        MinecraftRepresentationResidency secondResidency =
                fixture.levelRuntime.beginResidency(second, CHUNK);

        fixture.root.closeAllForPlayerIncarnation(first);
        fixture.root.closeAllForPlayerIncarnation(first);

        assertEquals(MinecraftRepresentationResidency.State.CLOSED,
                firstResidency.state());
        assertSame(secondResidency,
                fixture.levelRuntime.findResidency(second, CHUNK).orElseThrow());
    }

    @Test
    void visibleOnlyPoisoningDiscardsProtectedStateWithoutRecovery() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency =
                fixture.levelRuntime.beginResidency(player, CHUNK);
        MinecraftResidencySubjectBinder binder = binder(residency);
        bindDiamond(residency);

        fixture.levelRuntime.invalidateAndPoisonChunk(CHUNK);

        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY,
                residency.state());
        assertTrue(residency.protectedState().isEmpty());
        assertEquals(MinecraftResidencySubjectBinder.State.CLOSED, binder.state());
        assertSame(residency,
                fixture.levelRuntime.findResidency(player, CHUNK).orElseThrow());
        assertThrows(
                IllegalStateException.class,
                () -> fixture.levelRuntime.beginResidency(player, CHUNK)
        );
    }

    @Test
    void chunkPoisoningAffectsAllPlayersOnlyForThatChunk() {
        Fixture fixture = fixture();
        ServerPlayer first = player(fixture.level, UUID.randomUUID());
        ServerPlayer second = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency firstAffected =
                fixture.levelRuntime.beginResidency(first, CHUNK);
        MinecraftRepresentationResidency secondAffected =
                fixture.levelRuntime.beginResidency(second, CHUNK);
        MinecraftRepresentationResidency unaffected =
                fixture.levelRuntime.beginResidency(first, OTHER_CHUNK);

        fixture.levelRuntime.invalidateAndPoisonChunk(CHUNK);

        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY,
                firstAffected.state());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY,
                secondAffected.state());
        assertEquals(MinecraftRepresentationResidency.State.OPEN_PROTECTED,
                unaffected.state());
        assertTrue(unaffected.protectedState().isPresent());

        fixture.levelRuntime.endResidency(first, CHUNK);
        assertEquals(MinecraftRepresentationResidency.State.CLOSED,
                firstAffected.state());
        assertTrue(fixture.levelRuntime.findResidency(first, CHUNK).isEmpty());
        assertSame(secondAffected,
                fixture.levelRuntime.findResidency(second, CHUNK).orElseThrow());
    }

    @Test
    void alreadyInvalidatedPathPoisonsWithoutAttemptingRecovery() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency =
                fixture.levelRuntime.beginResidency(player, CHUNK);
        bindDiamond(residency);
        observer(fixture).invalidateChunk(CHUNK);

        fixture.levelRuntime.poisonAlreadyInvalidatedChunk(CHUNK);

        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY,
                residency.state());
        assertTrue(residency.protectedState().isEmpty());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.ACTIVE,
                fixture.levelRuntime.state());
    }

    @Test
    void levelFailureRemovesProtectedCapabilityAndObserverLookup() {
        Fixture fixture = fixture();
        ServerPlayer first = player(fixture.level, UUID.randomUUID());
        ServerPlayer second = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency firstResidency =
                fixture.levelRuntime.beginResidency(first, CHUNK);
        MinecraftRepresentationResidency secondResidency =
                fixture.levelRuntime.beginResidency(second, OTHER_CHUNK);

        fixture.levelRuntime.fail();

        assertEquals(MinecraftServerLevelRepresentationRuntime.State.FAILED,
                fixture.levelRuntime.state());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY,
                firstResidency.state());
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY,
                secondResidency.state());
        assertTrue(firstResidency.protectedState().isEmpty());
        assertTrue(secondResidency.protectedState().isEmpty());
        assertTrue(fixture.levelRuntime.activeMutationObserver().isEmpty());
        assertTrue(fixture.root.findActiveLevel(fixture.level).isEmpty());
    }

    @Test
    void binderFailureDuringCleanupEscalatesToLevelFailure() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency =
                fixture.levelRuntime.beginResidency(player, CHUNK);
        MinecraftResidencySubjectBinder binder = binder(residency);
        bindDiamond(residency);
        observer(fixture).invalidateChunk(CHUNK);
        BindingFailure failure = (BindingFailure) binder.bindCompleteInventory(
                SECTION_Y,
                List.of(DIAMOND)
        );
        assertEquals(BindingFailureReason.TRACKER_INVALIDATED, failure.reason());

        fixture.levelRuntime.endResidency(player, CHUNK);

        assertEquals(MinecraftServerLevelRepresentationRuntime.State.FAILED,
                fixture.levelRuntime.state());
        assertTrue(fixture.root.findActiveLevel(fixture.level).isEmpty());
    }

    @Test
    void cleanupFailureIsDistinctFromSuccessfulVisibleOnlyCleanup() {
        Fixture fixture = fixture();
        ServerPlayer visiblePlayer = player(fixture.level, UUID.randomUUID());
        ServerPlayer failedPlayer = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency visible = fixture.levelRuntime.beginResidency(visiblePlayer, OTHER_CHUNK);
        MinecraftRepresentationResidency failed = fixture.levelRuntime.beginResidency(failedPlayer, CHUNK);
        fixture.levelRuntime.invalidateAndPoisonChunk(OTHER_CHUNK);
        failBinder(failed, fixture);
        fixture.levelRuntime.poisonAlreadyInvalidatedChunk(CHUNK);
        assertEquals(MinecraftRepresentationResidency.State.VISIBLE_ONLY, visible.state());
        assertTrue(visible.cleanupFailure().isEmpty());
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, failed.state());
        assertTrue(failed.protectedState().isEmpty());
        assertEquals(WHOLE_CHUNK, failed.correctionObligation().scope());
        assertEquals(1, failed.cleanupFailure().orElseThrow().cleanupAttempts());
        fixture.levelRuntime.endResidency(failedPlayer, CHUNK);
        assertEquals(ENDED, failed.correctionObligation().scope());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.FAILED, fixture.levelRuntime.state());
        assertEquals(1, fixture.levelRuntime.failedResidencyCleanups().size());
    }

    @Test
    void exactExitFailureLeavesNormalLookupButRetainsDiagnosticWithoutRetry() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency = fixture.levelRuntime.beginResidency(player, CHUNK);
        failBinder(residency, fixture);
        fixture.levelRuntime.endResidency(player, CHUNK);
        assertTrue(fixture.levelRuntime.findResidency(player, CHUNK).isEmpty());
        assertEquals(MinecraftRepresentationResidency.State.CLEANUP_FAILED, residency.state());
        assertEquals(ENDED, residency.correctionObligation().scope());
        assertEquals(1, residency.cleanupFailure().orElseThrow().cleanupAttempts());
        assertSame(residency, fixture.levelRuntime.failedResidencyCleanups().getFirst().residency());
        fixture.levelRuntime.fail();
        fixture.levelRuntime.closeAllForPlayerIncarnation(player);
        fixture.levelRuntime.close();
        fixture.levelRuntime.close();
        assertEquals(1, residency.cleanupFailure().orElseThrow().cleanupAttempts());
        assertEquals(1, fixture.levelRuntime.failedResidencyCleanups().size());
    }

    @Test
    void rootShutdownRetainsFailedChildAndCleanupDiagnostic() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency = fixture.levelRuntime.beginResidency(player, CHUNK);
        failBinder(residency, fixture);
        fixture.levelRuntime.endResidency(player, CHUNK);
        fixture.root.close();
        fixture.root.close();
        assertEquals(MinecraftServerRepresentationRuntime.State.FAILED, fixture.root.state());
        assertEquals(1, fixture.root.failedLevelRuntimes().size());
        assertSame(fixture.levelRuntime, fixture.root.failedLevelRuntimes().getFirst());
        assertEquals(1, fixture.levelRuntime.failedResidencyCleanups().size());
        assertEquals(1, residency.cleanupFailure().orElseThrow().cleanupAttempts());
    }

    @Test
    void levelAndRootShutdownCloseChildrenBeforeObserver() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        MinecraftRepresentationResidency residency =
                fixture.levelRuntime.beginResidency(player, CHUNK);
        MinecraftResidencySubjectBinder binder = binder(residency);
        MinecraftServerLevelAuthoritativeMutationObserver observer = observer(fixture);
        bindDiamond(residency);

        fixture.root.close();
        fixture.root.close();

        assertEquals(MinecraftResidencySubjectBinder.State.CLOSED, binder.state());
        assertEquals(MinecraftRepresentationResidency.State.CLOSED, residency.state());
        assertEquals(ENDED, residency.correctionObligation().scope());
        assertEquals(MinecraftServerLevelAuthoritativeMutationObserver.State.CLOSED,
                observer.state());
        assertEquals(MinecraftServerLevelRepresentationRuntime.State.CLOSED,
                fixture.levelRuntime.state());
        assertEquals(MinecraftServerRepresentationRuntime.State.CLOSED,
                fixture.root.state());
        assertTrue(fixture.root.findLevel(fixture.level).isEmpty());
    }

    @Test
    void wrongThreadRejectsLifecycleMutation() {
        Fixture fixture = fixture();
        ServerPlayer player = player(fixture.level, UUID.randomUUID());
        when(fixture.server.isSameThread()).thenReturn(false);

        assertThrows(
                IllegalStateException.class,
                () -> fixture.levelRuntime.beginResidency(player, CHUNK)
        );
        assertThrows(
                IllegalStateException.class,
                () -> fixture.root.findLevel(fixture.level)
        );
    }

    @Test
    void wrongLevelPlayerCannotBeginResidency() {
        Fixture fixture = fixture();
        ServerLevel otherLevel = level(fixture.server);
        ServerPlayer player = player(otherLevel, UUID.randomUUID());

        assertThrows(
                IllegalArgumentException.class,
                () -> fixture.levelRuntime.beginResidency(player, CHUNK)
        );
    }

    private static Fixture fixture() {
        MinecraftServer server = server();
        ServerLevel level = level(server);
        MinecraftServerRepresentationRuntime root =
                new MinecraftServerRepresentationRuntime(server);
        MinecraftServerLevelRepresentationRuntime levelRuntime =
                root.registerLevel(level);
        return new Fixture(server, level, root, levelRuntime);
    }

    private static MinecraftServer server() {
        MinecraftServer server = mock(MinecraftServer.class);
        when(server.isSameThread()).thenReturn(true);
        return server;
    }

    private static ServerLevel level(MinecraftServer server) {
        ServerLevel level = mock(ServerLevel.class);
        when(level.getServer()).thenReturn(server);
        return level;
    }

    private static ServerPlayer player(ServerLevel level, UUID uuid) {
        ServerPlayer player = mock(ServerPlayer.class);
        when(player.level()).thenReturn(level);
        when(player.getUUID()).thenReturn(uuid);
        return player;
    }

    private static MinecraftServerLevelAuthoritativeMutationObserver observer(
            Fixture fixture
    ) {
        return fixture.levelRuntime.activeMutationObserver().orElseThrow();
    }

    private static MinecraftResidencySubjectBinder binder(
            MinecraftRepresentationResidency residency
    ) {
        return residency.protectedState().orElseThrow().subjectBinder();
    }

    private static RepresentationDisclosureLifecycle disclosure(
            MinecraftRepresentationResidency residency
    ) {
        return residency.protectedState().orElseThrow().disclosureLifecycle();
    }

    private static void bindDiamond(MinecraftRepresentationResidency residency) {
        binder(residency).bindCompleteInventory(SECTION_Y, List.of(DIAMOND));
    }

    private static void failBinder(
            MinecraftRepresentationResidency residency,
            Fixture fixture
    ) {
        MinecraftResidencySubjectBinder binder = binder(residency);
        bindDiamond(residency);
        observer(fixture).invalidateChunk(CHUNK);
        BindingFailure failure = (BindingFailure) binder.bindCompleteInventory(
                SECTION_Y,
                List.of(DIAMOND)
        );
        assertEquals(BindingFailureReason.TRACKER_INVALIDATED, failure.reason());
    }

    private static BlockPos absolutePosition() {
        return new BlockPos(
                CHUNK.getBlockX(DIAMOND.position().x()),
                SECTION_Y * 16 + DIAMOND.position().y(),
                CHUNK.getBlockZ(DIAMOND.position().z())
        );
    }

    private static ObservationResult observeDiamondDeparture(
            Fixture fixture,
            BlockPos position
    ) {
        LevelChunk chunk = mock(LevelChunk.class);
        when(chunk.getLevel()).thenReturn(fixture.level);
        when(chunk.getPos()).thenReturn(CHUNK);
        return observer(fixture).observeTransition(
                chunk,
                position,
                Blocks.DIAMOND_ORE.defaultBlockState(),
                Blocks.AIR.defaultBlockState()
        );
    }

    private record Fixture(
            MinecraftServer server,
            ServerLevel level,
            MinecraftServerRepresentationRuntime root,
            MinecraftServerLevelRepresentationRuntime levelRuntime
    ) {
    }
}

package com.amadeu.mundozantixray.infrastructure.minecraft.adapter;

import com.amadeu.mundozantixray.domain.model.BlockIdentity;
import com.amadeu.mundozantixray.domain.model.ReplacementRepresentation;
import com.amadeu.mundozantixray.domain.protection.AdjacencyExposurePolicy.Face;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMapper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.Locale;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static com.amadeu.mundozantixray.infrastructure.minecraft.adapter.PreparedMinecraftSectionRepresentation.Outcome.*;

class MinecraftAdjacencySectionPreparerTest {
    static { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
    final MinecraftServer server = mock(MinecraftServer.class);
    final ServerLevel level = mock(ServerLevel.class);
    final ServerChunkCache cache = mock(ServerChunkCache.class);
    final MinecraftSectionRepresentationWriter writer = new MinecraftSectionRepresentationWriter(new MinecraftDesiredBlockStateMapper());
    final MinecraftSectionReplacementCandidateSource candidates = spy(new MinecraftSectionReplacementCandidateSource());
    final MinecraftAdjacencySectionPreparer preparer = new MinecraftAdjacencySectionPreparer(writer, candidates);
    final LevelChunkSection[] sections = {section(Blocks.STONE.defaultBlockState()),
            section(Blocks.STONE.defaultBlockState()), section(Blocks.STONE.defaultBlockState())};
    final LevelChunk chunk;

    MinecraftAdjacencySectionPreparerTest() {
        when(server.isSameThread()).thenReturn(true);
        when(level.getServer()).thenReturn(server);
        when(level.getChunkSource()).thenReturn(cache);
        when(level.getMinY()).thenReturn(-16);
        when(level.getHeight()).thenReturn(48);
        chunk = chunk(-1, -1, sections);
    }
    @AfterEach void releaseMocks() { org.mockito.Mockito.framework().clearInlineMocks(); }

    LevelChunk chunk(int x, int z, LevelChunkSection[] data) {
        LevelChunk result = mock(LevelChunk.class);
        when(result.getLevel()).thenReturn(level);
        when(result.getPos()).thenReturn(new ChunkPos(x, z));
        when(result.getMinY()).thenReturn(-16);
        when(result.getHeight()).thenReturn(48);
        when(result.getSections()).thenReturn(data);
        when(result.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        when(cache.getChunkNow(x, z)).thenReturn(result);
        return result;
    }
    void ore(int x, int y, int z) { sections[1].setBlockState(x, y, z, Blocks.DIAMOND_ORE.defaultBlockState(), false); }
    MinecraftSerializedSection prepare() { sections[1].recalcBlockCounts(); return preparer.prepare(level, chunk, 1); }
    LevelChunkSection decode(MinecraftSerializedSection result) {
        var copy = sections[1].copy();
        var buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(result.serializedBytes()));
        try { copy.read(buf); assertEquals(0, buf.readableBytes()); return copy; }
        finally { buf.release(); }
    }
    static LevelChunkSection section(BlockState fill) {
        var states = new PalettedContainer<>(fill, Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY));
        IdMapper<Holder<Biome>> ids = new IdMapper<>();
        Holder<Biome> biome = Holder.direct(mock(Biome.class)); ids.add(biome);
        return new LevelChunkSection(states, new PalettedContainer<>(biome, Strategy.createForBiomes(ids)));
    }

    @ParameterizedTest @EnumSource(value = BlockIdentity.class, names = {
            "COAL_ORE", "DEEPSLATE_COAL_ORE",
            "COPPER_ORE", "DEEPSLATE_COPPER_ORE",
            "REDSTONE_ORE", "DEEPSLATE_REDSTONE_ORE",
            "LAPIS_ORE", "DEEPSLATE_LAPIS_ORE",
            "NETHER_QUARTZ_ORE"})
    void excludedOresRemainAuthoritative(BlockIdentity identity) {
        BlockState ore = BuiltInRegistries.BLOCK.getValue(Identifier.parse("minecraft:" + identity.name().toLowerCase(Locale.ROOT))).defaultBlockState();
        sections[1].setBlockState(8, 8, 8, ore, false);
        var result = prepare();
        assertEquals(writer.prepareAuthoritative(sections[1]).outcome(), result.outcome());
        assertSame(ore, decode(result).getBlockState(8, 8, 8));
        assertSame(ore, sections[1].getBlockState(8, 8, 8));
        verifyNoInteractions(candidates);
    }

    @ParameterizedTest @EnumSource(value = BlockIdentity.class, names = {
            "DIAMOND_ORE", "DEEPSLATE_DIAMOND_ORE",
            "ANCIENT_DEBRIS", "IRON_ORE",
            "DEEPSLATE_IRON_ORE", "GOLD_ORE",
            "DEEPSLATE_GOLD_ORE", "NETHER_GOLD_ORE",
            "EMERALD_ORE", "DEEPSLATE_EMERALD_ORE"})
    void allTenOresTransformWithoutChangingWorld(BlockIdentity identity) {
        BlockState ore = BuiltInRegistries.BLOCK.getValue(Identifier.parse("minecraft:" + identity.name().toLowerCase(Locale.ROOT))).defaultBlockState();
        sections[1].setBlockState(8, 8, 8, ore, false);
        sections[1].recalcBlockCounts();
        byte[] before = writer.prepareAuthoritative(sections[1]).serializedBytes();
        var result = prepare();
        assertEquals(TRANSFORMED, result.outcome());
        assertSame(Blocks.STONE.defaultBlockState(), decode(result).getBlockState(8, 8, 8));
        assertArrayEquals(before, writer.prepareAuthoritative(sections[1]).serializedBytes());
        assertEquals(before.length, result.serializedBytes().length);
    }

    @ParameterizedTest @EnumSource(ReplacementRepresentation.class)
    void exactFourteenReplacementStates(ReplacementRepresentation representation) {
        BlockState state = ReplacementRepresentationMapper.map(representation);
        sections[1] = section(state); ore(8, 8, 8);
        var result = prepare();
        assertEquals(TRANSFORMED, result.outcome());
        assertSame(state, decode(result).getBlockState(8, 8, 8));
        verify(candidates, times(1)).selectFrom(sections[1]);
    }

    static Stream<BlockState> exposing() {
        var classifier = new MinecraftExposureBlockClassifier();
        return BuiltInRegistries.BLOCK.stream().map(Block::defaultBlockState).filter(classifier::exposes);
    }
    @ParameterizedTest @MethodSource("exposing")
    void approvedExposurePreserves(BlockState neighbor) {
        ore(8,8,8); sections[1].setBlockState(8,8,7,neighbor,false);
        assertEquals(AUTHORITATIVE, prepare().outcome());
    }
    @ParameterizedTest @ValueSource(ints = {0,1,7,8,15})
    void fluidLevelsDoNotConfuseWaterWithLava(int value) {
        ore(8,8,8);
        sections[1].setBlockState(8,8,7,Blocks.LAVA.defaultBlockState().setValue(BlockStateProperties.LEVEL,value),false);
        assertEquals(TRANSFORMED, prepare().outcome());
        sections[1].setBlockState(8,8,7,Blocks.WATER.defaultBlockState().setValue(BlockStateProperties.LEVEL,value),false);
        assertEquals(AUTHORITATIVE, prepare().outcome());
    }
    @ParameterizedTest @EnumSource(Face.class)
    void allDirectionsAndEarlyExposure(Face face) {
        ore(8,8,8);
        int x=8,y=8,z=8;
        switch(face) { case NORTH -> z--; case SOUTH -> z++; case EAST -> x++; case WEST -> x--; case UP -> y++; case DOWN -> y--; }
        sections[1].setBlockState(x,y,z,Blocks.TINTED_GLASS.defaultBlockState(),false);
        assertEquals(AUTHORITATIVE, prepare().outcome());
        verify(cache, times(1)).getChunkNow(-1,-1); verifyNoMoreInteractions(cache);
    }
    @Test void noTargetsOrNoCandidateNeverCopies() {
        sections[1] = spy(sections[1]);
        assertEquals(AUTHORITATIVE, prepare().outcome());
        verify(sections[1],never()).copy(); verifyNoInteractions(candidates);
        sections[1] = spy(section(Blocks.DIAMOND_ORE.defaultBlockState()));
        assertEquals(AUTHORITATIVE, prepare().outcome());
        verify(sections[1],never()).copy(); verify(candidates).selectFrom(sections[1]);
    }
    @Test void lazyCopyAndAuthoritativeReadsAfterPrivateChanges() {
        ore(8,8,8); ore(9,8,8);
        sections[1] = spy(sections[1]);
        LevelChunkSection privateCopy = spy(sections[1].copy());
        clearInvocations(sections[1]);
        doReturn(privateCopy).when(sections[1]).copy();
        var result = prepare();
        verify(sections[1],times(1)).copy(); verify(privateCopy,times(1)).recalcBlockCounts();
        verify(privateCopy,never()).getBlockState(anyInt(),anyInt(),anyInt());
        verify(sections[1],never()).setBlockState(anyInt(),anyInt(),anyInt(),any(),anyBoolean());
        assertEquals(TRANSFORMED,result.outcome());
        verify(sections[1],times(4096+12)).getBlockState(anyInt(),anyInt(),anyInt());
        verify(candidates,times(1)).selectFrom(sections[1]);
    }
    @Test void exposedTargetsHaveNoCopyAndOnlyOneNeighborReadEach() {
        ore(8,8,8); sections[1].setBlockState(8,8,7,Blocks.AIR.defaultBlockState(),false);
        sections[1] = spy(sections[1]);
        assertEquals(AUTHORITATIVE,prepare().outcome());
        verify(sections[1],never()).copy();
        verify(sections[1],times(4097)).getBlockState(anyInt(),anyInt(),anyInt());
    }
    @Test void missingEvidencePreservesOnlyAffectedOre() {
        ore(0,8,8); ore(8,8,8);
        var decoded=decode(prepare());
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(),decoded.getBlockState(0,8,8));
        assertSame(Blocks.STONE.defaultBlockState(),decoded.getBlockState(8,8,8));
    }
    @Test void unavailableThenKnownExposurePreserves() {
        ore(8,8,0); sections[1].setBlockState(8,8,1,Blocks.GLASS.defaultBlockState(),false);
        assertEquals(AUTHORITATIVE,prepare().outcome());
    }
    @Test void negativeCornerNeverLoadsDiagonalAndResolvesEachNeighborOnce() {
        ore(0,8,0); ore(0,9,0);
        chunk(-2,-1,new LevelChunkSection[]{sections[0], section(Blocks.STONE.defaultBlockState()),sections[2]});
        chunk(-1,-2,new LevelChunkSection[]{sections[0], section(Blocks.STONE.defaultBlockState()),sections[2]});
        assertEquals(TRANSFORMED,prepare().outcome());
        verify(cache).getChunkNow(-1,-1); verify(cache).getChunkNow(-2,-1); verify(cache).getChunkNow(-1,-2);
        verifyNoMoreInteractions(cache);
    }
    @ParameterizedTest @ValueSource(booleans = {false,true})
    void verticalBoundaryReadsAdjacentAuthoritativeSection(boolean up) {
        ore(8,up?15:0,8);
        sections[up?2:0].setBlockState(8,up?0:15,8,Blocks.AIR.defaultBlockState(),false);
        assertEquals(AUTHORITATIVE,prepare().outcome());
    }
    @ParameterizedTest @ValueSource(booleans = {false,true})
    void knownWorldHeightBoundaryIsNonExposing(boolean top) {
        int i=top?2:0; sections[i].setBlockState(8,top?15:0,8,Blocks.DIAMOND_ORE.defaultBlockState(),false);
        sections[i].recalcBlockCounts();
        assertEquals(TRANSFORMED,preparer.prepare(level,chunk,i).outcome());
        verify(cache).getChunkNow(-1,-1); verifyNoMoreInteractions(cache);
    }
    @Test void inaccessibleNeighborIsUnavailableNotSolid() {
        ore(15,8,8);
        var other=chunk(0,-1,new LevelChunkSection[]{sections[0],section(Blocks.STONE.defaultBlockState()),sections[2]});
        when(other.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        assertEquals(AUTHORITATIVE,prepare().outcome());
    }
    @Test void freshCallsDoNotRetainNeighborOrDiscoveryHistory() {
        ore(15,8,8); assertEquals(AUTHORITATIVE,prepare().outcome());
        chunk(0,-1,new LevelChunkSection[]{sections[0],section(Blocks.STONE.defaultBlockState()),sections[2]});
        assertEquals(TRANSFORMED,prepare().outcome());
        sections[1].setBlockState(14,8,8,Blocks.AIR.defaultBlockState(),false);
        assertEquals(AUTHORITATIVE,prepare().outcome());
        sections[1].setBlockState(14,8,8,Blocks.STONE.defaultBlockState(),false);
        assertEquals(TRANSFORMED,prepare().outcome());
    }
    @Test void wrongThreadRejectedBeforeWorldAccess() {
        when(server.isSameThread()).thenReturn(false);
        assertThrows(IllegalStateException.class,this::prepare); verifyNoInteractions(cache,candidates);
    }
    @Test void invalidIndexOrShapeRejected() {
        assertThrows(IllegalArgumentException.class,()->preparer.prepare(level,chunk,-1));
        assertThrows(IllegalArgumentException.class,()->preparer.prepare(level,chunk,3));
        when(chunk.getHeight()).thenReturn(16);
        assertThrows(IllegalArgumentException.class,this::prepare);
    }
    @Test void replacedSourceAndForeignNeighborRejected() {
        when(cache.getChunkNow(-1,-1)).thenReturn(mock(LevelChunk.class));
        assertThrows(IllegalArgumentException.class,this::prepare);
        when(cache.getChunkNow(-1,-1)).thenReturn(chunk);
        ore(15,8,8);
        var other=chunk(0,-1,sections); when(other.getPos()).thenReturn(new ChunkPos(1,-1));
        assertThrows(IllegalArgumentException.class,this::prepare);
    }
    @Test void nullNeighborSectionIsStructuralNotFallback() {
        ore(15,8,8); chunk(0,-1,new LevelChunkSection[]{sections[0],null,sections[2]});
        assertThrows(NullPointerException.class,this::prepare);
    }
    @Test void copyFailureFallsBackButAliasedCopyIsRejected() {
        ore(8,8,8); sections[1]=spy(sections[1]);
        doThrow(new IllegalStateException("copy failed")).when(sections[1]).copy();
        assertEquals(AUTHORITATIVE,prepare().outcome());
        doReturn(sections[1]).when(sections[1]).copy();
        assertThrows(IllegalStateException.class,this::prepare);
    }
    @Test void authoritativeReadFailureAndFatalCopyFailurePropagate() {
        ore(8,8,8); sections[1]=spy(sections[1]);
        var error=new AssertionError("fatal"); doThrow(error).when(sections[1]).copy();
        assertSame(error,assertThrows(AssertionError.class,this::prepare));
        var failure=new IllegalStateException("read failed");
        doThrow(failure).when(sections[1]).getBlockState(8,8,7);
        assertSame(failure,assertThrows(IllegalStateException.class,this::prepare));
    }
    @ParameterizedTest @EnumSource(value=Face.class,names={"NORTH","SOUTH","EAST","WEST"})
    void horizontalFacesReadExactNeighbor(Face face) {
        int x=8,z=8,cx=-1,cz=-1,nx=8,nz=8;
        switch(face) {
            case NORTH -> { z=0; cz--; nz=15; }
            case SOUTH -> { z=15; cz++; nz=0; }
            case EAST -> { x=15; cx++; nx=0; }
            case WEST -> { x=0; cx--; nx=15; }
            default -> throw new AssertionError();
        }
        ore(x,8,z);
        var adjacent=section(Blocks.STONE.defaultBlockState());
        adjacent.setBlockState(nx,8,nz,Blocks.GLASS.defaultBlockState(),false);
        chunk(cx,cz,new LevelChunkSection[]{sections[0],adjacent,sections[2]});
        assertEquals(AUTHORITATIVE,prepare().outcome());
        verify(cache).getChunkNow(-1,-1); verify(cache).getChunkNow(cx,cz); verifyNoMoreInteractions(cache);
    }
    @Test void waterloggedBlockTypeControlsExposure() {
        ore(8,8,8);
        sections[1].setBlockState(8,8,7,Blocks.OAK_SLAB.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED,true),false);
        assertEquals(TRANSFORMED,prepare().outcome());
        sections[1].setBlockState(8,8,7,Blocks.GLASS_PANE.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED,true),false);
        assertEquals(AUTHORITATIVE,prepare().outcome());
    }
    @Test void wrongSourceLevelInaccessibleSourceAndMalformedNeighborReject() {
        when(chunk.getLevel()).thenReturn(mock(ServerLevel.class));
        assertThrows(IllegalArgumentException.class,this::prepare);
        when(chunk.getLevel()).thenReturn(level);
        when(chunk.getFullStatus()).thenReturn(FullChunkStatus.INACCESSIBLE);
        assertThrows(IllegalArgumentException.class,this::prepare);
        when(chunk.getFullStatus()).thenReturn(FullChunkStatus.FULL);
        ore(15,8,8); var other=chunk(0,-1,sections); when(other.getHeight()).thenReturn(16);
        assertThrows(IllegalArgumentException.class,this::prepare);
    }
    @Test void privateMutationFailureFallsBackWithoutChangingWorld() {
        ore(8,8,8); sections[1]=spy(sections[1]);
        var copy=spy(sections[1].copy());
        doReturn(copy).when(sections[1]).copy();
        doThrow(new IllegalStateException("private set")).when(copy)
                .setBlockState(anyInt(),anyInt(),anyInt(),any(),anyBoolean());
        assertEquals(AUTHORITATIVE,prepare().outcome());
        assertSame(Blocks.DIAMOND_ORE.defaultBlockState(),sections[1].getBlockState(8,8,8));
    }
    @Test void usesOnlyNonLoadingWorldOperations() {
        ore(0,8,0); prepare();
        var allowed=java.util.Set.of("getServer","getChunkSource","getMinY","getHeight");
        assertTrue(mockingDetails(level).getInvocations().stream()
                .allMatch(call->allowed.contains(call.getMethod().getName())));
        assertTrue(mockingDetails(cache).getInvocations().stream()
                .allMatch(call->call.getMethod().getName().equals("getChunkNow")));
        assertTrue(mockingDetails(server).getInvocations().stream()
                .allMatch(call->call.getMethod().getName().equals("isSameThread")));
    }
}

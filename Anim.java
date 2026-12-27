package dev.fakebase;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.*;

/** Gleitende Blöcke (Kolben, Sand) und Deckel von Behältern. */
final class Anim {
    private record Slide(BlockPos pos, BlockState end, int[] left, BlockPos owner) {} // owner = Kolben oder null

    private static final List<Slide> slides = new ArrayList<>();
    private static final List<BlockPos> lids = new ArrayList<>();

    /** Lässt state in Richtung dir nach pos gleiten; extending=false bewegt entgegen dir. */
    static void slide(ClientLevel level, BlockPos pos, BlockState state, Direction dir, boolean extending, boolean source,
            BlockPos owner) {
        BlockPos p = pos.immutable();
        BlockState moving = Blocks.MOVING_PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, dir);
        FakeBase.set(p, moving);
        level.setBlockEntity(MovingPistonBlock.newMovingBlockEntity(p, moving, state, dir, extending, source));
        slides.add(new Slide(p, state, new int[]{3}, owner));
    }

    /** Beendet die Bewegungen eines Kolbens sofort. true = er war noch unterwegs. */
    static boolean finishOf(ClientLevel level, BlockPos owner) {
        List<Slide> mine = new ArrayList<>();
        for (Slide s : slides) if (owner.equals(s.owner())) mine.add(s);
        slides.removeAll(mine);
        mine.forEach(s -> finish(level, s));
        return !mine.isEmpty();
    }

    private static void finish(ClientLevel level, Slide s) {
        if (level.getBlockState(s.pos()).is(Blocks.MOVING_PISTON)) FakeBase.set(s.pos(), s.end());
    }

    static void open(ClientLevel level, BlockPos pos, BlockState state) {
        close(level);
        Block b = state.getBlock();
        if (!(b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock)) return;
        lids.add(pos.immutable());
        if (b instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE)
            lids.add(pos.relative(ChestBlock.getConnectedDirection(state)));
        lids.forEach(p -> lid(level, p, true));
        sound(level, pos, b instanceof BarrelBlock ? SoundEvents.BARREL_OPEN
                : b instanceof ShulkerBoxBlock ? SoundEvents.SHULKER_BOX_OPEN : SoundEvents.CHEST_OPEN);
    }

    private static void close(ClientLevel level) {
        if (lids.isEmpty()) return;
        BlockPos first = lids.get(0);
        Block b = level.getBlockState(first).getBlock();
        lids.forEach(p -> lid(level, p, false));
        lids.clear();
        if (b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock)
            sound(level, first, b instanceof BarrelBlock ? SoundEvents.BARREL_CLOSE
                    : b instanceof ShulkerBoxBlock ? SoundEvents.SHULKER_BOX_CLOSE : SoundEvents.CHEST_CLOSE);
    }

    private static void lid(ClientLevel level, BlockPos p, boolean open) {
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof BarrelBlock) FakeBase.set(p, s.setValue(BlockStateProperties.OPEN, open));
        else if (s.getBlock() instanceof ChestBlock || s.getBlock() instanceof ShulkerBoxBlock)
            level.blockEvent(p, s.getBlock(), 1, open ? 1 : 0);
    }

    private static void sound(ClientLevel level, BlockPos p, SoundEvent sound) {
        level.playLocalSound(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, sound, SoundSource.BLOCKS, 0.5f, 1, false);
    }

    static void tick(Minecraft mc, ClientLevel level) {
        if (mc.screen == null) close(level);
        List<Slide> done = new ArrayList<>();
        for (Slide s : slides) if (--s.left()[0] <= 0) done.add(s);
        slides.removeAll(done);
        done.forEach(s -> finish(level, s));
    }

    static void clear() {
        slides.clear();
        lids.clear();
    }
}

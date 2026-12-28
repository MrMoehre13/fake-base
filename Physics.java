package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;

import java.util.*;

/** Fließendes Wasser und Lava sowie fallende Blöcke, nur lokal. */
final class Physics {
    private static final Set<BlockPos> touched = new HashSet<>();
    private static final Map<BlockPos, Integer> due = new HashMap<>();

    static void changed(BlockPos pos) {
        touched.add(pos.immutable());
    }

    static void clear() {
        touched.clear();
        due.clear();
    }

    /** building = die Basis baut sich noch auf, dann bleibt alles wie gespeichert. */
    static void tick(ClientLevel level, boolean building) {
        if (building) { touched.clear(); return; }
        List<BlockPos> now = new ArrayList<>();
        var it = due.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            e.setValue(e.getValue() - 1);
            if (e.getValue() <= 0) {
                now.add(e.getKey());
                it.remove();
            }
        }
        for (BlockPos p : now) {
            if (level.getBlockState(p).getBlock() instanceof FallingBlock) fall(level, p);
            else flow(level, p);
        }
        List<BlockPos> changes = new ArrayList<>(touched);
        touched.clear();
        for (BlockPos c : changes) {
            wake(level, c);
            for (Direction d : Direction.values()) wake(level, c.relative(d));
        }
    }

    private static void wake(ClientLevel level, BlockPos p) {
        if (!FakeBase.inside(p) || react(level, p)) return;
        BlockState s = level.getBlockState(p);
        if (bubbles(level, p, s)) return;
        if (s.getBlock() instanceof FallingBlock) due.putIfAbsent(p.immutable(), 1);
        else if (!s.getFluidState().isEmpty())
            due.putIfAbsent(p.immutable(), s.getFluidState().is(FluidTags.LAVA) ? 30 : 5);
    }

    /** Wasserquellen über Seelensand oder Magma werden zu Blasensäulen (für Stasiskammern). */
    private static boolean bubbles(ClientLevel level, BlockPos p, BlockState s) {
        boolean water = s.is(Blocks.WATER) && s.getFluidState().isSource(), column = s.is(Blocks.BUBBLE_COLUMN);
        if (!water && !column) return false;
        BlockState below = level.getBlockState(p.below());
        BlockState wanted = below.is(Blocks.BUBBLE_COLUMN) ? below
                : below.is(Blocks.SOUL_SAND) || below.is(Blocks.MAGMA_BLOCK)
                ? Blocks.BUBBLE_COLUMN.defaultBlockState()
                .setValue(BlockStateProperties.DRAG, below.is(Blocks.MAGMA_BLOCK)) : null;
        if (wanted == null) {
            if (!column) return false;
            FakeBase.set(p, Blocks.WATER.defaultBlockState());
            return true;
        }
        if (wanted == s) return false;
        FakeBase.set(p, wanted);
        return true;
    }

    private static void fall(ClientLevel level, BlockPos p) {
        BlockPos below = p.below();
        BlockState s = level.getBlockState(p), t = level.getBlockState(below);
        if (!FakeBase.inside(below) || !(t.isAir() || t.canBeReplaced() || !t.getFluidState().isEmpty()
                && t.getCollisionShape(level, below).isEmpty())) return;
        FakeBase.set(p, Blocks.AIR.defaultBlockState());
        Anim.slide(level, below, s, Direction.DOWN, true, false, null);
    }

    private static boolean same(BlockState s, boolean lava) {
        return s.getFluidState().is(lava ? FluidTags.LAVA : FluidTags.WATER);
    }

    /** Lava neben oder unter Wasser wird zu Obsidian (Quelle) oder Bruchstein. */
    private static boolean react(ClientLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (!s.is(Blocks.LAVA)) return false;
        for (Direction d : Direction.values()) {
            if (d == Direction.DOWN || !same(level.getBlockState(p.relative(d)), false)) continue;
            FakeBase.set(p, (s.getFluidState().isSource() ? Blocks.OBSIDIAN : Blocks.COBBLESTONE).defaultBlockState());
            fizz(level, p);
            return true;
        }
        return false;
    }

    private static void fizz(ClientLevel level, BlockPos p) {
        level.playLocalSound(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.5f, 2f, false);
    }

    /** Kann Flüssigkeit diesen Block füllen? Staub, Fackeln, Pflanzen usw. werden weggespült. */
    private static boolean open(ClientLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (!FakeBase.inside(p) || !s.getFluidState().isEmpty()) return false;
        return s.isAir() || s.canBeReplaced() || s.getBlock() instanceof DiodeBlock
                || s.getPistonPushReaction() == PushReaction.DESTROY && s.getCollisionShape(level, p).isEmpty();
    }

    private static boolean passable(ClientLevel level, BlockPos p, boolean lava) {
        BlockState s = level.getBlockState(p);
        return open(level, p) || same(s, lava) && !s.getFluidState().isSource();
    }

    private static boolean hole(ClientLevel level, BlockPos p, boolean lava) {
        return open(level, p.below()) || same(level.getBlockState(p.below()), lava);
    }

    /** Abstand zum nächsten Loch, damit die Flüssigkeit wie in Vanilla dorthin fließt. */
    private static int search(ClientLevel level, BlockPos p, int depth, Direction back, boolean lava) {
        int best = 1000;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = p.relative(d);
            if (d == back || !passable(level, n, lava)) continue;
            if (hole(level, n, lava)) return depth;
            if (depth < (lava ? 2 : 4)) best = Math.min(best, search(level, n, depth + 1, d.getOpposite(), lava));
        }
        return best;
    }

    private static BlockState liquid(boolean lava, int value) {
        return (lava ? Blocks.LAVA : Blocks.WATER).defaultBlockState().setValue(BlockStateProperties.LEVEL, value);
    }

    private static void flow(ClientLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.getFluidState().isEmpty() || react(level, p)) return;
        boolean lava = s.getFluidState().is(FluidTags.LAVA), source = s.getFluidState().isSource();
        Block block = lava ? Blocks.LAVA : Blocks.WATER;
        int drop = lava ? 2 : 1, best = 0, sources = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockState n = level.getBlockState(p.relative(d));
            if (!same(n, lava)) continue;
            best = Math.max(best, n.getFluidState().getAmount());
            if (n.getFluidState().isSource()) sources++;
        }
        BlockPos below = p.below();
        BlockState under = level.getBlockState(below);
        // Fließende Blöcke zuerst neu berechnen: unendliche Quelle, fallend, schwächer oder weg
        if (!source && s.is(block)) {
            BlockState next;
            if (!lava && sources >= 2 && (under.isRedstoneConductor(level, below)
                    || same(under, false) && under.getFluidState().isSource())) next = liquid(false, 0);
            else if (same(level.getBlockState(p.above()), lava)) next = liquid(lava, 8);
            else if (best > drop) next = liquid(lava, 8 - (best - drop));
            else next = Blocks.AIR.defaultBlockState();
            if (next != s) {
                FakeBase.set(p, next);
                return;
            }
        }
        if (lava && same(under, false) && FakeBase.inside(below)) {
            FakeBase.set(below, Blocks.STONE.defaultBlockState());
            fizz(level, below);
            return;
        }
        if (open(level, below)) {
            FakeBase.set(below, liquid(lava, 8));
            if (sources < 3) return;
        } else if (!source && same(under, lava)) return;

        int amount = s.getFluidState().getAmount() - drop;
        if (amount <= 0) return;
        Map<Direction, Integer> ways = new EnumMap<>(Direction.class);
        int shortest = 1000;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = p.relative(d);
            if (!passable(level, n, lava)) continue;
            int distance = hole(level, n, lava) ? 0 : search(level, n, 1, d.getOpposite(), lava);
            ways.put(d, distance);
            shortest = Math.min(shortest, distance);
        }
        for (var way : ways.entrySet()) {
            if (way.getValue() != shortest) continue;
            BlockPos n = p.relative(way.getKey());
            BlockState t = level.getBlockState(n);
            if (open(level, n) || same(t, lava) && t.getFluidState().getAmount() < amount)
                FakeBase.set(n, liquid(lava, 8 - amount));
        }
    }
}

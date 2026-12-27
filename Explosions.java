package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** TNT und Explosionen, nur lokal und ohne Schaden. */
final class Explosions {
    private static final Map<PrimedTnt, Integer> primed = new LinkedHashMap<>(); // Wert = restliche Ticks

    /** Ersetzt den TNT-Block an pos durch gezündetes TNT. */
    static void prime(ClientLevel level, BlockPos pos, int fuse) {
        FakeBase.set(pos, Blocks.AIR.defaultBlockState());
        PrimedTnt tnt = new PrimedTnt(level, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, null);
        tnt.setId(FakeBase.fakeId());
        tnt.setFuse(fuse);
        level.addEntity(tnt);
        primed.put(tnt, fuse);
        level.playLocalSound(tnt.getX(), tnt.getY(), tnt.getZ(), SoundEvents.TNT_PRIMED,
                SoundSource.BLOCKS, 1, 1, false);
    }

    static void tick(ClientLevel level, LocalPlayer player) {
        List<PrimedTnt> ready = new ArrayList<>();
        var it = primed.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            e.setValue(e.getValue() - 1);
            if (e.getValue() <= 0) {
                ready.add(e.getKey());
                it.remove();
            } else e.getKey().setFuse(e.getValue() + 1); // die Entity soll sich nicht selbst entfernen
        }
        for (PrimedTnt tnt : ready) {
            level.removeEntity(tnt.getId(), Entity.RemovalReason.DISCARDED);
            explode(level, player, tnt.position().add(0, 0.06, 0), 4);
        }
    }

    static void explode(ClientLevel level, LocalPlayer player, Vec3 center, float power) {
        var random = level.getRandom();
        level.addParticle(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 0, 0, 0);
        level.playLocalSound(center.x, center.y, center.z, SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.BLOCKS, 4, 1, false);
        // Strahlen wie in Vanilla: feste Blöcke und Wasser schirmen ab
        Set<BlockPos> hit = new HashSet<>();
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
            if (x != 0 && x != 15 && y != 0 && y != 15 && z != 0 && z != 15) continue;
            Vec3 step = new Vec3(x / 7.5 - 1, y / 7.5 - 1, z / 7.5 - 1).normalize().scale(0.3);
            Vec3 at = center;
            for (float force = power * (0.7f + random.nextFloat() * 0.6f); force > 0; force -= 0.225f) {
                BlockPos pos = BlockPos.containing(at);
                BlockState s = level.getBlockState(pos);
                if (!s.isAir() || !s.getFluidState().isEmpty())
                    force -= (Math.max(s.getBlock().getExplosionResistance(),
                            s.getFluidState().getExplosionResistance()) + 0.3f) * 0.3f;
                if (force > 0 && !s.isAir() && s.getFluidState().isEmpty() && FakeBase.inside(pos)) hit.add(pos);
                at = at.add(step);
            }
        }
        for (BlockPos pos : hit) {
            BlockState s = level.getBlockState(pos);
            if (s.isAir()) continue;
            if (s.is(Blocks.TNT)) {
                prime(level, pos, 10 + random.nextInt(20));
                continue;
            }
            Container box = FakeBase.chests.remove(pos);
            boolean shulker = s.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock;
            if (box != null && !shulker)
                for (int i = 0; i < box.getContainerSize(); i++) Drops.spawn(level, pos, box.getItem(i));
            FakeBase.set(pos, Blocks.AIR.defaultBlockState());
            Drops.spawn(level, pos, shulker ? Drops.shulker(s, box) : Drops.loot(s));
            if (s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                BlockPos other = s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                        ? pos.above() : pos.below();
                if (level.getBlockState(other).is(s.getBlock())) FakeBase.set(other, Blocks.AIR.defaultBlockState());
            }
        }
        Survival.explosion(level, player, center, power);
        // Spieler und gezündetes TNT wegschleudern
        push(player, center, power);
        primed.keySet().forEach(t -> push(t, center, power));
    }

    private static void push(Entity e, Vec3 center, float power) {
        Vec3 away = e.position().add(0, e.getBbHeight() / 2, 0).subtract(center);
        double reach = power * 2, distance = away.length();
        if (distance >= reach || distance < 0.01) return;
        e.setDeltaMovement(e.getDeltaMovement().add(away.normalize().scale((reach - distance) / reach)));
    }

    static void clear(ClientLevel level) {
        if (level != null)
            primed.keySet().forEach(t -> level.removeEntity(t.getId(), Entity.RemovalReason.DISCARDED));
        primed.clear();
    }
}

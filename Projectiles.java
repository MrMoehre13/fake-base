package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Sichtbare Enderperlen und Windkugeln mit eigener Flugbahn. */
final class Projectiles {
    private static final class Shot {
        Entity entity;
        Vec3 pos, velocity;
        boolean pearl;
        ItemStack potion; // null bei Perle und Windkugel
        int age;
    }

    private static final class Cloud {
        Vec3 pos;
        ItemStack potion;
        int left = 600, wait = 10;
    }

    private static final List<Cloud> clouds = new ArrayList<>();

    static void potion(ClientLevel level, LocalPlayer p, ItemStack stack) {
        var entity = (stack.is(Items.LINGERING_POTION) ? EntityType.LINGERING_POTION : EntityType.SPLASH_POTION)
                .create(level, EntitySpawnReason.COMMAND);
        if (entity == null) return;
        entity.setItem(stack.copyWithCount(1));
        Shot shot = new Shot();
        shot.entity = entity;
        shot.potion = stack.copyWithCount(1);
        shot.velocity = Vec3.directionFromRotation(p.getXRot() - 20, p.getYRot()).scale(0.6);
        shot.pos = p.getEyePosition().add(0, -0.1, 0);
        entity.setId(FakeBase.fakeId());
        entity.setNoGravity(true);
        entity.snapTo(shot.pos.x, shot.pos.y, shot.pos.z, p.getYRot(), p.getXRot());
        level.addEntity(entity);
        shots.add(shot);
        Sounds.play(level, shot.pos, "entity.splash_potion.throw", 0.6f, 1);
    }

    private static int color(ItemStack stack) {
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        return contents == null ? 0x385DC6 : contents.getColor();
    }

    private static void splash(ClientLevel level, LocalPlayer p, ItemStack stack, Vec3 at) {
        level.levelEvent(2002, BlockPos.containing(at), color(stack)); // Splitter, Farbe und Klirren
        if (stack.is(Items.LINGERING_POTION)) {
            Cloud cloud = new Cloud();
            cloud.pos = at;
            cloud.potion = stack;
            clouds.add(cloud);
            return;
        }
        double distance = p.position().distanceTo(at);
        if (distance < 4) Effects.potion(level, p, stack, (float) (1 - distance / 4));
    }

    private static void clouds(ClientLevel level, LocalPlayer p) {
        var it = clouds.iterator();
        while (it.hasNext()) {
            Cloud c = it.next();
            double radius = 3.0 * c.left / 600;
            var particle = ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF000000 | color(c.potion));
            for (int i = 0; i < 6; i++) {
                double angle = level.getRandom().nextDouble() * Math.PI * 2;
                double out = Math.sqrt(level.getRandom().nextDouble()) * radius;
                level.addParticle(particle, c.pos.x + Math.cos(angle) * out, c.pos.y + 0.1,
                        c.pos.z + Math.sin(angle) * out, 0, 0, 0);
            }
            if (c.wait > 0) c.wait--;
            else if (p.position().distanceTo(c.pos) <= radius) {
                Effects.potion(level, p, c.potion, 0.25f);
                c.wait = 20;
            }
            if (--c.left <= 0) it.remove();
        }
    }

    private static final List<Shot> shots = new ArrayList<>();

    static void shoot(ClientLevel level, LocalPlayer p, boolean pearl) {
        Entity entity = (pearl ? EntityType.ENDER_PEARL : EntityType.WIND_CHARGE).create(level, EntitySpawnReason.COMMAND);
        if (entity == null) return;
        Shot shot = new Shot();
        shot.entity = entity;
        shot.pearl = pearl;
        shot.velocity = p.getLookAngle().scale(1.5);
        shot.pos = p.getEyePosition().add(0, -0.1, 0);
        entity.setId(FakeBase.fakeId());
        entity.setNoGravity(true);
        entity.snapTo(shot.pos.x, shot.pos.y, shot.pos.z, p.getYRot(), p.getXRot());
        level.addEntity(entity);
        shots.add(shot);
        Sounds.play(level, shot.pos, pearl ? "entity.ender_pearl.throw" : "entity.wind_charge.throw", 0.6f, 1);
    }

    private static final class Rocket {
        FireworkRocketEntity entity;
        boolean boosting;
        int left;
    }

    private static final List<Rocket> rockets = new ArrayList<>();

    /** Mit from = null an den gleitenden Spieler gehängt, sonst Start vom Boden. */
    static void firework(ClientLevel level, LocalPlayer p, ItemStack stack, Vec3 from) {
        Fireworks data = stack.get(DataComponents.FIREWORKS);
        Rocket rocket = new Rocket();
        rocket.boosting = from == null;
        // die Vanilla-Entity zeigt die Rakete und beschleunigt beim Gleiten selbst
        rocket.entity = from == null ? new FireworkRocketEntity(level, stack.copyWithCount(1), p)
                : new FireworkRocketEntity(level, from.x, from.y, from.z, stack.copyWithCount(1));
        rocket.left = 10 * (1 + (data == null ? 1 : data.flightDuration()))
                + level.getRandom().nextInt(6) + level.getRandom().nextInt(7);
        rocket.entity.setId(FakeBase.fakeId());
        level.addEntity(rocket.entity);
        rockets.add(rocket);
        Sounds.play(level, p.position(), "entity.firework_rocket.launch", 3, 1);
    }

    private static void rockets(ClientLevel level, LocalPlayer p) {
        var it = rockets.iterator();
        while (it.hasNext()) {
            Rocket rocket = it.next();
            if (--rocket.left > 0 && !rocket.entity.isRemoved()) continue;
            it.remove();
            FireworkRocketEntity e = rocket.entity;
            Fireworks data = e.getItem().get(DataComponents.FIREWORKS);
            level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
            if (data == null || data.explosions().isEmpty()) continue;
            Vec3 at = rocket.boosting ? p.position() : e.position();
            level.createFireworks(at.x, at.y, at.z, 0, 0, 0, data.explosions());
            // Raketen mit Sternen verletzen beim Gleiten, wie in Vanilla
            if (rocket.boosting) Survival.hurt(level, p, 5 + 2 * data.explosions().size());
        }
    }

    static void tick(ClientLevel level, LocalPlayer p) {
        rockets(level, p);
        clouds(level, p);
        var it = shots.iterator();
        while (it.hasNext()) {
            Shot shot = it.next();
            Vec3 next = shot.pos.add(shot.velocity);
            BlockHitResult hit = level.clip(new ClipContext(shot.pos, next, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, p));
            boolean landed = hit.getType() != HitResult.Type.MISS;
            BlockPos here = BlockPos.containing(shot.pos);
            boolean wet = shot.pearl && !level.getFluidState(here).isEmpty();
            // Stasiskammer: die Falltür schließt sich um die Perle
            if (shot.pearl && level.getBlockState(here).getCollisionShape(level, here).toAabbs().stream()
                    .anyMatch(box -> box.move(here).contains(shot.pos))) {
                level.removeEntity(shot.entity.getId(), Entity.RemovalReason.DISCARDED);
                it.remove();
                teleport(level, p, shot.pos);
                continue;
            }
            // Pearl-Catch: die Windkugel trifft eine fliegende Perle
            if (!shot.pearl && shot.potion == null) {
                Shot caught = null;
                for (Shot other : shots)
                    if (other.pearl && new AABB(other.pos, other.pos).inflate(0.7).clip(shot.pos, next).isPresent())
                        caught = other;
                if (caught != null) {
                    level.removeEntity(shot.entity.getId(), Entity.RemovalReason.DISCARDED);
                    it.remove();
                    burst(level, p, caught.pos.subtract(shot.velocity.normalize().scale(0.3)));
                    continue;
                }
            }
            if (wet) swim(level, shot, here);
            else shot.age++;
            if (!landed && shot.age < 100 && FakeBase.near(next)) {
                shot.pos = next;
                if (shot.pearl && !wet) shot.velocity = shot.velocity.scale(0.99).add(0, -0.03, 0);
                else if (!shot.pearl && shot.potion != null) shot.velocity = shot.velocity.scale(0.99).add(0, -0.05, 0);
                shot.entity.setDeltaMovement(Vec3.ZERO);
                shot.entity.setPos(next.x, next.y, next.z);
                continue;
            }
            level.removeEntity(shot.entity.getId(), Entity.RemovalReason.DISCARDED);
            it.remove();
            if (!landed) continue;
            if (shot.potion != null) splash(level, p, shot.potion, hit.getLocation());
            else if (shot.pearl) land(level, p, hit);
            else burst(level, p, hit.getLocation());
        }
    }

    private static void land(ClientLevel level, LocalPlayer p, BlockHitResult hit) {
        Direction face = hit.getDirection();
        Vec3 at = hit.getLocation().add(face.getStepX() * 0.31,
                face == Direction.DOWN ? -1.81 : face.getStepY() * 0.01, face.getStepZ() * 0.31);
        if (!FakeBase.inside(BlockPos.containing(at))) return;
        teleport(level, p, at);
    }

    /** Wasser bremst die Perle, Blasensäulen heben sie an oder ziehen sie runter. */
    private static void swim(ClientLevel level, Shot shot, BlockPos here) {
        Vec3 v = shot.velocity.scale(0.8).add(0, -0.03, 0);
        BlockState s = level.getBlockState(here);
        if (s.is(Blocks.BUBBLE_COLUMN)) {
            boolean surface = level.getBlockState(here.above()).isAir();
            double y = s.getValue(BlockStateProperties.DRAG) ? Math.max(-0.3, v.y - 0.03)
                    : surface ? Math.min(1.8, v.y + 0.1) : Math.min(0.7, v.y + 0.09);
            v = new Vec3(v.x, y, v.z);
        }
        shot.velocity = v;
    }

    private static void teleport(ClientLevel level, LocalPlayer p, Vec3 at) {
        if (!FakeBase.inside(BlockPos.containing(at))) return;
        p.snapTo(at.x, at.y, at.z, p.getYRot(), p.getXRot());
        p.setDeltaMovement(Vec3.ZERO);
        Survival.reset(p);
        for (int i = 0; i < 32; i++)
            level.addParticle(ParticleTypes.PORTAL, at.x, at.y + level.getRandom().nextDouble() * 2, at.z,
                    level.getRandom().nextGaussian(), 0, level.getRandom().nextGaussian());
        Sounds.play(level, at, "entity.player.teleport", 1, 1);
        Survival.hurt(level, p, 5);
    }

    private static void burst(ClientLevel level, LocalPlayer p, Vec3 at) {
        level.addParticle(ParticleTypes.GUST_EMITTER_SMALL, at.x, at.y, at.z, 0, 0, 0);
        Sounds.play(level, at, "entity.wind_charge.wind_burst", 1, 1);
        for (Shot other : shots) { // Perlen werden mitgerissen
            double d = other.pos.distanceTo(at);
            if (other.pearl && d < 3.5)
                other.velocity = other.velocity.add(other.pos.subtract(at).normalize().scale(1.2 * (1 - d / 3.5)));
        }
        trigger(level, at);
        double distance = p.position().distanceTo(at);
        if (distance >= 3) return;
        Vec3 away = p.getEyePosition().subtract(at).normalize().scale(1.2 * (1 - distance / 3));
        p.setDeltaMovement(p.getDeltaMovement().multiply(1, 0, 1).add(away));
        Survival.boosted(p.getY());
    }

    /** Wie in Vanilla: Türen, Falltüren, Zauntore, Hebel, Knöpfe, Glocken und Kerzen reagieren. */
    private static void trigger(ClientLevel level, Vec3 at) {
        BlockPos center = BlockPos.containing(at);
        Set<BlockPos> done = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-2, -2, -2), center.offset(2, 2, 2))) {
            if (!FakeBase.inside(pos) || Vec3.atCenterOf(pos).distanceTo(at) > 2.2) continue;
            BlockState s = level.getBlockState(pos);
            Block b = s.getBlock();
            String id = b.getDescriptionId();
            if ((b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock)
                    && !id.contains("iron") && !s.getValue(BlockStateProperties.POWERED)) {
                BlockPos base = b instanceof DoorBlock
                        && s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                        ? pos.below() : pos.immutable();
                if (!done.add(base)) continue;
                BlockState next = level.getBlockState(base).cycle(BlockStateProperties.OPEN);
                FakeBase.set(base, next);
                if (b instanceof DoorBlock && level.getBlockState(base.above()).is(b))
                    FakeBase.set(base.above(), level.getBlockState(base.above())
                            .setValue(BlockStateProperties.OPEN, next.getValue(BlockStateProperties.OPEN)));
                Sounds.door(level, base, next, next.getValue(BlockStateProperties.OPEN));
            } else if (b instanceof LeverBlock) {
                FakeBase.set(pos, s.cycle(BlockStateProperties.POWERED));
                Redstone.click(level, pos, 0.6f);
            } else if (b instanceof ButtonBlock || b instanceof BellBlock) {
                Redstone.use(level, pos.immutable(), s);
            } else if (id.contains("candle") && s.hasProperty(BlockStateProperties.LIT)
                    && s.getValue(BlockStateProperties.LIT)) {
                FakeBase.set(pos, s.setValue(BlockStateProperties.LIT, false));
                Sounds.block(level, pos, "block.candle.extinguish", 1, 1);
            }
        }
    }

    static void clear(ClientLevel level) {
        if (level != null)
            shots.forEach(s -> level.removeEntity(s.entity.getId(), Entity.RemovalReason.DISCARDED));
        shots.clear();
        if (level != null)
            rockets.forEach(r -> level.removeEntity(r.entity.getId(), Entity.RemovalReason.DISCARDED));
        rockets.clear();
        clouds.clear();
    }
}

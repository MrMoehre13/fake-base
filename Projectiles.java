package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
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
        int age;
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

    static void tick(ClientLevel level, LocalPlayer p) {
        var it = shots.iterator();
        while (it.hasNext()) {
            Shot shot = it.next();
            Vec3 next = shot.pos.add(shot.velocity);
            BlockHitResult hit = level.clip(new ClipContext(shot.pos, next, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, p));
            boolean landed = hit.getType() != HitResult.Type.MISS;
            if (!landed && ++shot.age < 100 && FakeBase.near(next)) {
                shot.pos = next;
                if (shot.pearl) shot.velocity = shot.velocity.scale(0.99).add(0, -0.03, 0);
                shot.entity.setDeltaMovement(Vec3.ZERO);
                shot.entity.setPos(next.x, next.y, next.z);
                continue;
            }
            level.removeEntity(shot.entity.getId(), Entity.RemovalReason.DISCARDED);
            it.remove();
            if (!landed) continue;
            if (shot.pearl) land(level, p, hit);
            else burst(level, p, hit.getLocation());
        }
    }

    private static void land(ClientLevel level, LocalPlayer p, BlockHitResult hit) {
        Direction face = hit.getDirection();
        Vec3 at = hit.getLocation().add(face.getStepX() * 0.31,
                face == Direction.DOWN ? -1.81 : face.getStepY() * 0.01, face.getStepZ() * 0.31);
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
        double distance = p.position().distanceTo(at);
        if (distance >= 3) return;
        Vec3 away = p.getEyePosition().subtract(at).normalize().scale(1.2 * (1 - distance / 3));
        p.setDeltaMovement(p.getDeltaMovement().multiply(1, 0, 1).add(away));
        Survival.boosted(p.getY());
    }

    static void clear(ClientLevel level) {
        if (level != null)
            shots.forEach(s -> level.removeEntity(s.entity.getId(), Entity.RemovalReason.DISCARDED));
        shots.clear();
    }
}

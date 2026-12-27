package dev.fakebase;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Bogen, Armbrust, Schild und die Flugbahn der Pfeile. */
final class Combat {
    private static final class Arrow {
        Entity entity;
        ItemStack item;
        Vec3 pos, velocity;
        float yaw, pitch;
        double damage;
        boolean stuck, pickup;
        int age;
    }

    private static final List<Arrow> arrows = new ArrayList<>();
    private static InteractionHand drawing;
    private static ItemStack weapon = ItemStack.EMPTY;
    private static int ticks;
    private static boolean waitRelease;

    static boolean use(ClientLevel level, LocalPlayer p, InteractionHand hand) {
        ItemStack stack = p.getItemInHand(hand);
        if (stack.is(Items.SHIELD)) {
            p.startUsingItem(hand);
            return true;
        }
        if (!stack.is(Items.BOW) && !stack.is(Items.CROSSBOW)) return false;
        if (drawing != null || waitRelease) return true;
        ChargedProjectiles loaded = stack.get(DataComponents.CHARGED_PROJECTILES);
        if (stack.is(Items.CROSSBOW) && loaded != null && !loaded.isEmpty()) {
            List<ItemStack> items = loaded.getItems();
            for (int i = 0; i < items.size(); i++) // Mehrfachschuss: -10, 0, +10 Grad
                shoot(level, p, items.get(i), p.getYRot() + (items.size() == 1 ? 0 : (i - 1) * 10), 3.15, 2,
                        !p.isCreative() && i == items.size() / 2);
            stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
            Sounds.play(level, p.position(), "item.crossbow.shoot", 1, 1);
            waitRelease = true;
            return true;
        }
        if (!p.isCreative() && ammo(p).isEmpty()) return true;
        drawing = hand;
        weapon = stack;
        ticks = 0;
        p.startUsingItem(hand);
        return true;
    }

    private static ItemStack ammo(LocalPlayer p) {
        if (p.getOffhandItem().is(ItemTags.ARROWS)) return p.getOffhandItem();
        var inventory = p.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++)
            if (inventory.getItem(i).is(ItemTags.ARROWS)) return inventory.getItem(i);
        return ItemStack.EMPTY;
    }

    private static int enchantment(ItemStack stack, String name) {
        var enchantments = stack.getEnchantments();
        for (var e : enchantments.keySet())
            if (e.getRegisteredName().equals("minecraft:" + name)) return enchantments.getLevel(e);
        return 0;
    }

    private static void draw(Minecraft mc, ClientLevel level, LocalPlayer p) {
        if (!mc.options.keyUse.isDown()) waitRelease = false;
        if (drawing == null) return;
        ItemStack stack = p.getItemInHand(drawing);
        if (stack != weapon || mc.screen != null) {
            drawing = null;
            p.stopUsingItem();
            return;
        }
        boolean crossbow = stack.is(Items.CROSSBOW);
        ItemStack ammo = ammo(p);
        ItemStack one = ammo.isEmpty() ? new ItemStack(Items.ARROW) : ammo.copyWithCount(1);
        if (mc.options.keyUse.isDown()) {
            if (++ticks < (crossbow ? 25 - 5 * enchantment(stack, "quick_charge") : Integer.MAX_VALUE)) return;
            List<ItemStack> load = new ArrayList<>();
            for (int i = 0; i < (enchantment(stack, "multishot") > 0 ? 3 : 1); i++) load.add(one.copy());
            stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(load));
            if (!p.isCreative()) ammo.shrink(1);
            Sounds.play(level, p.position(), "item.crossbow.loading_end", 1, 1);
            waitRelease = true;
        } else if (!crossbow) {
            float power = ticks / 20f;
            power = Math.min(1, (power * power + 2 * power) / 3);
            if (power >= 0.1f) {
                int bonus = enchantment(stack, "power");
                boolean free = p.isCreative() || enchantment(stack, "infinity") > 0 && one.is(Items.ARROW);
                shoot(level, p, one, p.getYRot(), power * 3, 2 + (bonus > 0 ? 0.5 * bonus + 0.5 : 0), !free);
                if (!free) ammo.shrink(1);
                Sounds.play(level, p.position(), "entity.arrow.shoot", 1, 1);
            }
        }
        drawing = null;
        p.stopUsingItem();
    }

    private static void shoot(ClientLevel level, LocalPlayer p, ItemStack item, float yaw, double speed,
            double damage, boolean pickup) {
        Entity entity = (item.is(Items.SPECTRAL_ARROW) ? EntityType.SPECTRAL_ARROW : EntityType.ARROW)
                .create(level, EntitySpawnReason.COMMAND);
        if (entity == null) return;
        Arrow a = new Arrow();
        a.entity = entity;
        a.item = item.copyWithCount(1);
        a.pos = p.getEyePosition().add(0, -0.1, 0);
        a.velocity = Vec3.directionFromRotation(p.getXRot(), yaw).scale(speed);
        a.damage = damage;
        a.pickup = pickup;
        entity.setId(FakeBase.fakeId());
        entity.setNoGravity(true);
        entity.noPhysics = true;
        entity.snapTo(a.pos.x, a.pos.y, a.pos.z, 0, 0);
        aim(a);
        level.addEntity(entity);
        arrows.add(a);
    }

    private static void aim(Arrow a) {
        if (!a.stuck) {
            a.yaw = (float) Math.toDegrees(Math.atan2(a.velocity.x, a.velocity.z));
            a.pitch = (float) Math.toDegrees(Math.atan2(a.velocity.y, a.velocity.horizontalDistance()));
        }
        a.entity.setYRot(a.yaw);
        a.entity.setXRot(a.pitch);
        a.entity.yRotO = a.yaw;
        a.entity.xRotO = a.pitch;
    }

    private static void arrows(ClientLevel level, LocalPlayer p) {
        var it = arrows.iterator();
        while (it.hasNext()) {
            Arrow a = it.next();
            boolean gone = ++a.age > 1200;
            if (!a.stuck) {
                Vec3 next = a.pos.add(a.velocity);
                BlockHitResult hit = level.clip(new ClipContext(a.pos, next, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, p));
                if (hit.getType() != HitResult.Type.MISS) next = hit.getLocation();
                if (a.age > 4 && p.getBoundingBox().inflate(0.3).clip(a.pos, next).isPresent()) { // eigener Pfeil
                    float damage = (float) Math.ceil(a.velocity.length() * a.damage);
                    if (!block(level, p, a.pos, damage)) {
                        Survival.hurt(level, p, damage * (1 - Math.min(20, p.getArmorValue()) / 25f));
                        Effects.potion(level, p, a.item, 0.125f);
                    }
                    gone = true;
                } else if (FakeBase.shootCrystal(level, p, a.pos, next) || !FakeBase.near(next)) gone = true;
                a.pos = next;
                if (hit.getType() != HitResult.Type.MISS) {
                    aim(a);
                    a.stuck = true;
                    Sounds.play(level, next, "entity.arrow.hit", 1, 1);
                } else a.velocity = a.velocity.scale(0.99).add(0, -0.05, 0);
            } else if (a.age > 20 && p.getBoundingBox().inflate(1, 0.5, 1).contains(a.pos)) {
                if (a.pickup) p.getInventory().add(a.item.copy());
                gone = true;
            }
            if (gone) {
                level.removeEntity(a.entity.getId(), Entity.RemovalReason.DISCARDED);
                it.remove();
                continue;
            }
            a.entity.setDeltaMovement(a.stuck ? Vec3.ZERO : a.velocity);
            a.entity.setPos(a.pos.x, a.pos.y, a.pos.z);
            aim(a);
        }
    }

    /** true = der Schild hat den Schaden von source abgefangen. */
    static boolean block(ClientLevel level, LocalPlayer p, Vec3 source, float damage) {
        if (!p.isUsingItem() || !p.getUseItem().is(Items.SHIELD) || p.getTicksUsingItem() < 5) return false;
        Vec3 look = p.getLookAngle(), to = source.subtract(p.position());
        if (look.x * to.x + look.z * to.z <= 0) return false; // nur von vorne
        ItemStack shield = p.getUseItem();
        if (!p.isCreative() && damage >= 3) {
            shield.setDamageValue(shield.getDamageValue() + 1 + (int) damage);
            if (shield.getDamageValue() >= shield.getMaxDamage()) {
                shield.shrink(1);
                p.stopUsingItem();
                Sounds.play(level, p.position(), "item.shield.break", 1, 1);
            }
        }
        Sounds.play(level, p.position(), "item.shield.block", 1, 1);
        return true;
    }

    static void tick(Minecraft mc, ClientLevel level, LocalPlayer p) {
        draw(mc, level, p);
        arrows(level, p);
    }

    static void clear(ClientLevel level) {
        if (level != null)
            arrows.forEach(a -> level.removeEntity(a.entity.getId(), Entity.RemovalReason.DISCARDED));
        arrows.clear();
        drawing = null;
        waitRelease = false;
    }
}

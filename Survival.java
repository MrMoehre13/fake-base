package dev.fakebase;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Eigenes Leben, Hunger und Schaden in der Simulation. Echter Schaden beendet Fake Base sofort. */
public final class Survival {
    private static float realHealth, realSaturation, realAbsorption, health, exhaustion;
    private static int realFood, air, invulnerable, clock, eatTicks, lungeWait, windAge;
    private static double glideSpeed;
    private static double fall, lastY;
    private static double windY = Double.NaN; // Fallschaden zählt nach einem Windstoß erst unterhalb davon
    private static Vec3 lastPos = Vec3.ZERO;
    private static boolean wasGround = true, attackDown, dead;
    private static InteractionHand eating;
    private static ItemStack eatingStack = ItemStack.EMPTY;

    static void start(LocalPlayer p) {
        realHealth = health = p.getHealth();
        realFood = p.getFoodData().getFoodLevel();
        realSaturation = p.getFoodData().getSaturationLevel();
        realAbsorption = p.getAbsorptionAmount();
        air = p.getMaxAirSupply();
        exhaustion = 0;
        invulnerable = eatTicks = lungeWait = 0;
        eating = null;
        dead = false;
        Effects.start(p);
        Armor.start(p);
        reset(p);
    }

    static void stop(LocalPlayer p) {
        p.stopUsingItem();
        eating = null;
        Effects.stop(p);
        Armor.stop(p);
        p.setHealth(realHealth);
        p.getFoodData().setFoodLevel(realFood);
        p.getFoodData().setSaturation(realSaturation);
        p.setAbsorptionAmount(realAbsorption);
        p.setAirSupply(p.getMaxAirSupply());
    }

    /** Fallhöhe vergessen (Teleport, Start). */
    static void reset(LocalPlayer p) {
        fall = 0;
        windY = Double.NaN;
        lastY = p.getY();
        lastPos = p.position();
        wasGround = true;
    }

    /** Vom Server. true = Paket verwerfen und das Fake-Leben behalten. */
    public static boolean serverHealth(float h, int food, float saturation) {
        if (h < realHealth) {
            FakeBase.disable(Minecraft.getInstance(), "Echter Schaden");
            return false;
        }
        realHealth = h;
        realFood = food;
        realSaturation = saturation;
        return true;
    }

    static float health() {
        return health;
    }

    static void heal(LocalPlayer p, float amount) {
        health = Math.min(p.getMaxHealth(), health + amount);
    }

    static boolean isDead() {
        return dead;
    }

    static void boosted(double y) {
        windAge = 0; // direkt nach dem Stoß steht man noch am Boden
        windY = y;
        fall = 0;
    }

    static void exhaust(float amount) {
        exhaustion += amount;
    }

    static void hurt(ClientLevel level, LocalPlayer p, float amount) {
        if (p.isCreative() || dead || amount <= 0 || invulnerable > 0) return;
        invulnerable = 10;
        amount *= Math.max(0, 1 - 0.2f * Effects.level(p, "resistance"));
        float soaked = Math.min(p.getAbsorptionAmount(), amount);
        p.setAbsorptionAmount(p.getAbsorptionAmount() - soaked);
        health -= amount - soaked;
        p.animateHurt(0);
        Sounds.play(level, p.position(), "entity.player.hurt", 1, 1);
        if (health <= 0) pop(level, p);
        p.setHealth(health);
    }

    private static void pop(ClientLevel level, LocalPlayer p) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = p.getItemInHand(hand);
            if (!stack.is(Items.TOTEM_OF_UNDYING)) continue;
            ItemStack shown = stack.copyWithCount(1);
            stack.shrink(1);
            health = 1;
            exhaustion = 0;
            Effects.clear(p);
            Effects.give(p, MobEffects.REGENERATION, 900, 1);
            Effects.give(p, MobEffects.ABSORPTION, 100, 1);
            Effects.give(p, MobEffects.FIRE_RESISTANCE, 800, 0);
            Minecraft.getInstance().gameRenderer.displayItemActivation(shown);
            for (int i = 0; i < 60; i++)
                level.addParticle(ParticleTypes.TOTEM_OF_UNDYING, p.getX(), p.getY() + 1, p.getZ(),
                        level.getRandom().nextGaussian() * 0.3, level.getRandom().nextGaussian() * 0.3,
                        level.getRandom().nextGaussian() * 0.3);
            Sounds.play(level, p.position(), "item.totem.use", 1, 1);
            return;
        }
        health = 1; // nie auf 0 setzen, sonst erscheint der echte Todesbildschirm
        dead = true;
    }

    /** Essen dauert wie in Vanilla, solange die rechte Maustaste gehalten wird. */
    static void eat(LocalPlayer p, InteractionHand hand) {
        ItemStack stack = p.getItemInHand(hand);
        FoodProperties food = stack.get(DataComponents.FOOD);
        boolean drink = stack.is(Items.POTION) || stack.is(Items.MILK_BUCKET);
        if (eating != null || food == null && !drink) return;
        if (food != null && !(p.getFoodData().needsFood() || food.canAlwaysEat())) return;
        eating = hand;
        eatingStack = stack;
        eatTicks = 0;
        p.startUsingItem(hand);
    }

    private static void eating(Minecraft mc, ClientLevel level, LocalPlayer p) {
        if (eating == null) return;
        ItemStack stack = p.getItemInHand(eating);
        if (stack != eatingStack || stack.isEmpty() || !mc.options.keyUse.isDown()) {
            p.stopUsingItem();
            eating = null;
            return;
        }
        if (++eatTicks < Math.max(16, stack.getUseDuration(p))) return;
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food != null) p.getFoodData().eat(food);
        if (stack.is(Items.GOLDEN_APPLE)) {
            Effects.give(p, MobEffects.REGENERATION, 100, 1);
            Effects.give(p, MobEffects.ABSORPTION, 2400, 0);
        } else if (stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
            Effects.give(p, MobEffects.REGENERATION, 400, 1);
            Effects.give(p, MobEffects.ABSORPTION, 2400, 3);
            Effects.give(p, MobEffects.RESISTANCE, 6000, 0);
            Effects.give(p, MobEffects.FIRE_RESISTANCE, 6000, 0);
        }
        if (stack.is(Items.POTION) || stack.is(Items.MILK_BUCKET)) {
            boolean milk = stack.is(Items.MILK_BUCKET);
            if (milk) Effects.clear(p);
            else Effects.potion(level, p, stack, 1);
            if (!p.isCreative()) { // leere Flasche oder Eimer bleibt
                ItemStack rest = new ItemStack(milk ? Items.BUCKET : Items.GLASS_BOTTLE);
                stack.shrink(1);
                if (stack.isEmpty()) p.setItemInHand(eating, rest);
                else p.getInventory().add(rest);
            }
        } else {
            Sounds.play(level, p.position(), "entity.player.burp", 0.5f, 1);
            if (!p.isCreative()) stack.shrink(1);
        }
        p.stopUsingItem();
        eating = null;
    }

    /** Speer mit Lunge: Stoß nach vorn, kostet Hunger. */
    private static void lunge(Minecraft mc, ClientLevel level, LocalPlayer p) {
        if (lungeWait > 0) lungeWait--;
        boolean down = mc.screen == null && mc.options.keyAttack.isDown();
        boolean clicked = down && !attackDown;
        attackDown = down;
        if (!clicked || lungeWait > 0 || p.isInWater() || p.isFallFlying()) return;
        if (!p.isCreative() && p.getFoodData().getFoodLevel() <= 6) return;
        int power = 0;
        var enchantments = p.getMainHandItem().getEnchantments();
        for (Holder<Enchantment> e : enchantments.keySet())
            if (e.getRegisteredName().equals("minecraft:lunge")) power = enchantments.getLevel(e);
        if (power == 0) return;
        Vec3 look = p.getLookAngle();
        Vec3 ahead = new Vec3(look.x, 0, look.z).normalize().scale(0.5 * power);
        p.setDeltaMovement(p.getDeltaMovement().add(ahead.x, 0.05, ahead.z));
        exhaust(4f * power);
        lungeWait = 20;
        Sounds.play(level, p.position(), "item.spear.lunge_" + Math.min(3, power), 1, 1);
    }

    private static int enchantment(LocalPlayer p, EquipmentSlot slot, String name) {
        var enchantments = p.getItemBySlot(slot).getEnchantments();
        for (Holder<Enchantment> e : enchantments.keySet())
            if (e.getRegisteredName().equals("minecraft:" + name)) return enchantments.getLevel(e);
        return 0;
    }

    static void tick(Minecraft mc, ClientLevel level, LocalPlayer p) {
        clock++;
        if (invulnerable > 0) invulnerable--;
        eating(mc, level, p);
        lunge(mc, level, p);
        Combat.tick(mc, level, p);
        Effects.tick(level, p);
        Armor.tick(p);
        if (p.isCreative()) return;
        movement(level, p);
        environment(level, p);
        hunger(level, p);
        p.setHealth(health);
    }

    private static void movement(ClientLevel level, LocalPlayer p) {
        double y = p.getY();
        boolean ground = p.onGround();
        double walked = p.position().subtract(lastPos).horizontalDistance();
        if (p.isSprinting() && walked < 2) exhaust((float) walked * 0.1f);
        if (wasGround && !ground && p.getDeltaMovement().y > 0) exhaust(p.isSprinting() ? 0.2f : 0.05f);
        boolean soft = p.isInWater() || p.onClimbable() || p.getAbilities().flying
                || p.isFallFlying() && p.getDeltaMovement().y > -0.5;
        var in = level.getBlockState(p.blockPosition());
        boolean caught = in.is(Blocks.COBWEB) || in.is(Blocks.POWDER_SNOW) || in.is(Blocks.SWEET_BERRY_BUSH);
        soft |= caught || Effects.level(p, "slow_falling") > 0 || Effects.level(p, "levitation") > 0;
        windAge++;
        if (soft) {
            fall = 0;
            windY = Double.NaN;
        } else if (y < lastY) fall += lastY - y;
        else if (y > lastY && !ground) fall = 0;
        if (ground && windAge > 5) {
            double height = Double.isNaN(windY) ? fall : Math.min(fall, Math.max(0, windY - y));
            var under = level.getBlockState(p.blockPosition().below());
            if (height > 0.75) Farming.trample(level, p);
            if (height > 3 && !soft && !(under.is(Blocks.SLIME_BLOCK) && !p.isCrouching())) {
                float damage = (float) Math.ceil(height - 3);
                if (under.is(Blocks.HAY_BLOCK) || under.is(Blocks.HONEY_BLOCK)) damage *= 0.2f;
                Sounds.play(level, p.position(), "entity.player.big_fall", 1, 1);
                damage -= Effects.level(p, "jump_boost");
                hurt(level, p, damage * (1 - 0.12f * enchantment(p, EquipmentSlot.FEET, "feather_falling")));
            }
            fall = 0;
            windY = Double.NaN;
        }
        // Mit der Elytra gegen eine Wand
        double speed = p.getDeltaMovement().horizontalDistance();
        if (p.isFallFlying() && p.horizontalCollision) hurt(level, p, (float) ((glideSpeed - speed) * 10 - 3));
        glideSpeed = p.isFallFlying() ? speed : 0;
        wasGround = ground;
        lastY = y;
        lastPos = p.position();
    }

    private static void environment(ClientLevel level, LocalPlayer p) {
        if (p.isEyeInFluid(FluidTags.WATER) && Effects.level(p, "water_breathing") == 0) {
            if (--air <= -20) {
                air = 0;
                hurt(level, p, 2);
            }
        } else air = Math.min(p.getMaxAirSupply(), air + 4);
        p.setAirSupply(air);
        if (p.isInWall() && clock % 10 == 0) hurt(level, p, 1);
        boolean fireproof = Effects.level(p, "fire_resistance") > 0;
        if (!fireproof && p.isInLava() && clock % 10 == 0) hurt(level, p, 4);
        if (clock % 10 != 0) return;
        var in = level.getBlockState(p.blockPosition());
        if (!fireproof && (in.is(Blocks.FIRE) || in.is(Blocks.SOUL_FIRE))) hurt(level, p, 1);
        if (!fireproof && p.onGround() && !p.isCrouching() && level.getBlockState(p.blockPosition().below()).is(Blocks.MAGMA_BLOCK))
            hurt(level, p, 1);
        for (BlockPos pos : BlockPos.betweenClosed(p.getBoundingBox().inflate(0.01)))
            if (level.getBlockState(pos).is(Blocks.CACTUS)) {
                hurt(level, p, 1);
                break;
            }
    }

    private static void hunger(ClientLevel level, LocalPlayer p) {
        var food = p.getFoodData();
        if (exhaustion >= 4) {
            exhaustion -= 4;
            if (food.getSaturationLevel() > 0) food.setSaturation(Math.max(0, food.getSaturationLevel() - 1));
            else food.setFoodLevel(Math.max(0, food.getFoodLevel() - 1));
        }
        float max = p.getMaxHealth();
        if (health < max && food.getFoodLevel() >= 20 && food.getSaturationLevel() > 0 && clock % 10 == 0) {
            float used = Math.min(food.getSaturationLevel(), 6);
            health = Math.min(max, health + used / 6);
            exhaust(used);
        } else if (health < max && food.getFoodLevel() >= 20 && clock % 80 == 0) {
            health = Math.min(max, health + 1);
            exhaust(6);
        } else if (food.getFoodLevel() == 0 && clock % 80 == 0 && health > 1) hurt(level, p, 1);
    }

    /** Schaden durch eigene Kristalle und TNT. */
    static void explosion(ClientLevel level, LocalPlayer p, Vec3 center, float power) {
        double distance = p.position().distanceTo(center) / (power * 2);
        if (distance >= 1) return;
        var hit = level.clip(new ClipContext(center, p.getEyePosition(), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.ANY, p));
        double e = (1 - distance) * (hit.getType() == HitResult.Type.MISS ? 1 : 0.3);
        float damage = (float) ((e * e + e) / 2 * 7 * power + 1);
        if (!Combat.block(level, p, center, damage))
            hurt(level, p, damage * (1 - Math.min(20, p.getArmorValue()) / 25f));
    }
}

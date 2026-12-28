package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;

import java.util.*;

/** Trank-Effekte in der Simulation. Der Client rechnet sie nicht selbst, also tun wir das hier. */
final class Effects {
    private static final Map<Holder<MobEffect>, Integer> mine = new HashMap<>(); // Restdauer in Ticks
    private static final List<MobEffectInstance> real = new ArrayList<>();
    private static int clock;

    static void start(LocalPlayer p) {
        mine.clear();
        real.clear();
        for (MobEffectInstance e : p.getActiveEffects()) real.add(new MobEffectInstance(e));
    }

    /** Eigene Effekte entfernen und die echten wiederherstellen. */
    static void stop(LocalPlayer p) {
        clear(p);
        for (MobEffectInstance e : real)
            if (!p.hasEffect(e.getEffect())) {
                p.addEffect(new MobEffectInstance(e));
                e.getEffect().value().addAttributeModifiers(p.getAttributes(), e.getAmplifier());
            }
    }

    private static void remove(LocalPlayer p, Holder<MobEffect> effect) {
        effect.value().removeAttributeModifiers(p.getAttributes());
        p.removeEffect(effect);
        p.setAbsorptionAmount(p.getAbsorptionAmount()); // ohne Effekt fallen die goldenen Herzen weg
    }

    /** Effekt setzen. Erst der Effekt erlaubt goldene Herzen, sonst bleiben sie bei 0. */
    static void give(LocalPlayer p, Holder<MobEffect> effect, int duration, int amplifier) {
        remove(p, effect);
        p.addEffect(new MobEffectInstance(effect, duration, amplifier));
        effect.value().addAttributeModifiers(p.getAttributes(), amplifier);
        mine.put(effect, duration);
        if (effect.getRegisteredName().equals("minecraft:absorption")) p.setAbsorptionAmount(4 * (amplifier + 1));
    }

    /** Milch: alle Effekte weg. */
    static void clear(LocalPlayer p) {
        for (MobEffectInstance e : new ArrayList<>(p.getActiveEffects())) remove(p, e.getEffect());
        mine.clear();
    }

    static int level(LocalPlayer p, String name) {
        for (MobEffectInstance e : p.getActiveEffects())
            if (e.getEffect().getRegisteredName().equals("minecraft:" + name)) return e.getAmplifier() + 1;
        return 0;
    }

    /** scale verkürzt Dauer und Sofortwirkung (Wurfweite, Pfeile, Verweilwolken). */
    static void potion(ClientLevel level, LocalPlayer p, ItemStack stack, float scale) {
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return;
        for (MobEffectInstance e : contents.getAllEffects()) {
            Holder<MobEffect> effect = e.getEffect();
            String name = effect.getRegisteredName();
            int amplifier = e.getAmplifier();
            if (name.equals("minecraft:instant_health")) Survival.heal(p, (4 << amplifier) * scale);
            else if (name.equals("minecraft:instant_damage")) Survival.hurt(level, p, (6 << amplifier) * scale);
            else {
                int duration = e.getDuration() < 0 ? -1 : (int) (e.getDuration() * scale);
                if (duration == 0) continue;
                give(p, effect, duration, amplifier);
            }
        }
    }

    static void tick(ClientLevel level, LocalPlayer p) {
        clock++;
        for (var it = mine.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getValue() < 0) continue;
            e.setValue(e.getValue() - 1);
            if (e.getValue() <= 0) {
                remove(p, e.getKey());
                it.remove();
            }
        }
        int power = level(p, "regeneration");
        if (power > 0 && clock % Math.max(1, 50 >> (power - 1)) == 0) Survival.heal(p, 1);
        power = level(p, "poison");
        if (power > 0 && clock % Math.max(10, 25 >> (power - 1)) == 0 && Survival.health() > 1) Survival.hurt(level, p, 1);
        power = level(p, "wither");
        if (power > 0 && clock % Math.max(10, 40 >> (power - 1)) == 0) Survival.hurt(level, p, 1);
    }
}

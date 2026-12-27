package dev.fakebase;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;

import java.util.ArrayList;
import java.util.List;

/** Die Rüstungswerte berechnet sonst der Server, also setzen wir sie hier aus der Fake-Rüstung. */
final class Armor {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final List<Holder<Attribute>> VALUES = List.of(Attributes.ARMOR, Attributes.ARMOR_TOUGHNESS);
    private static final List<List<AttributeModifier>> real = new ArrayList<>();

    static void start(LocalPlayer p) {
        real.clear();
        for (Holder<Attribute> value : VALUES) {
            AttributeInstance instance = p.getAttribute(value);
            real.add(instance == null ? List.of() : new ArrayList<>(instance.getModifiers()));
        }
    }

    static void tick(LocalPlayer p) {
        for (Holder<Attribute> value : VALUES) {
            AttributeInstance instance = p.getAttribute(value);
            if (instance == null) continue;
            instance.removeModifiers();
            for (EquipmentSlot slot : SLOTS)
                p.getItemBySlot(slot).forEachModifier(slot, (attribute, modifier) -> {
                    if (attribute.equals(value)) instance.addOrUpdateTransientModifier(modifier);
                });
        }
    }

    static void stop(LocalPlayer p) {
        for (int i = 0; i < real.size(); i++) {
            AttributeInstance instance = p.getAttribute(VALUES.get(i));
            if (instance == null) continue;
            instance.removeModifiers();
            real.get(i).forEach(instance::addOrUpdateTransientModifier);
        }
        real.clear();
    }

    /** Rechtsklick mit Rüstung in der Hand zieht sie an und tauscht mit der alten. */
    static boolean equip(LocalPlayer p, InteractionHand hand) {
        ItemStack stack = p.getItemInHand(hand);
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        if (equippable == null || equippable.slot().getType() != EquipmentSlot.Type.HUMANOID_ARMOR) return false;
        ItemStack old = p.getItemBySlot(equippable.slot()).copy();
        p.setItemSlot(equippable.slot(), stack.copy());
        p.setItemInHand(hand, old);
        Sounds.play((net.minecraft.client.multiplayer.ClientLevel) p.level(), p.position(),
                "item.armor.equip_generic", 1, 1);
        return true;
    }
}

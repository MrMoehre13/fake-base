package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.*;

/** Item-Drops, die nur lokal existieren und eingesammelt werden können. */
public final class Drops {
    private static final Map<ItemEntity, Integer> drops = new LinkedHashMap<>(); // Wert = Aufhebesperre in Ticks
    private static final int LIMIT = 200;

    /** Vereinfachte Beute, da der Client keine Loot-Tabellen kennt (ohne Glück und Behutsamkeit). */
    static ItemStack loot(BlockState s) {
        if (s.is(Blocks.STONE)) return new ItemStack(Items.COBBLESTONE);
        if (s.is(Blocks.DEEPSLATE)) return new ItemStack(Items.COBBLED_DEEPSLATE);
        if (s.is(Blocks.GRASS_BLOCK)) return new ItemStack(Items.DIRT);
        if (s.is(BlockTags.COAL_ORES)) return new ItemStack(Items.COAL);
        if (s.is(Blocks.NETHER_GOLD_ORE)) return new ItemStack(Items.GOLD_NUGGET, 4);
        if (s.is(BlockTags.IRON_ORES)) return new ItemStack(Items.RAW_IRON);
        if (s.is(BlockTags.GOLD_ORES)) return new ItemStack(Items.RAW_GOLD);
        if (s.is(BlockTags.COPPER_ORES)) return new ItemStack(Items.RAW_COPPER, 3);
        if (s.is(BlockTags.DIAMOND_ORES)) return new ItemStack(Items.DIAMOND);
        if (s.is(BlockTags.EMERALD_ORES)) return new ItemStack(Items.EMERALD);
        if (s.is(BlockTags.REDSTONE_ORES)) return new ItemStack(Items.REDSTONE, 4);
        if (s.is(BlockTags.LAPIS_ORES)) return new ItemStack(Items.LAPIS_LAZULI, 6);
        if (s.is(BlockTags.LEAVES) || s.getBlock().getDescriptionId().contains("glass") && !s.is(Blocks.TINTED_GLASS))
            return ItemStack.EMPTY;
        return new ItemStack(s.getBlock().asItem());
    }

    static void spawn(ClientLevel level, BlockPos pos, ItemStack stack) {
        add(level, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, stack, 10);
    }

    private static ItemEntity add(ClientLevel level, double x, double y, double z, ItemStack stack, int delay) {
        if (stack.isEmpty()) return null;
        if (drops.size() >= LIMIT) { // ältesten Drop entfernen
            var oldest = drops.keySet().iterator();
            level.removeEntity(oldest.next().getId(), Entity.RemovalReason.DISCARDED);
            oldest.remove();
        }
        ItemEntity item = new ItemEntity(level, x, y, z, stack.copy());
        item.setId(FakeBase.fakeId());
        level.addEntity(item);
        drops.put(item, delay);
        return item;
    }

    /** Werfer und Spender. */
    static void eject(ClientLevel level, BlockPos pos, Direction dir, ItemStack stack) {
        ItemEntity item = add(level, pos.getX() + 0.5 + dir.getStepX() * 0.7, pos.getY() + 0.35 + dir.getStepY() * 0.7,
                pos.getZ() + 0.5 + dir.getStepZ() * 0.7, stack, 10);
        if (item != null) item.setDeltaMovement(dir.getStepX() * 0.3, dir.getStepY() * 0.3 + 0.1, dir.getStepZ() * 0.3);
    }

    /** Trichter saugen ein Item pro Durchgang ein. */
    static boolean collect(BlockPos pos, Container into) {
        for (ItemEntity item : drops.keySet()) {
            if (item.isRemoved() || !item.getBoundingBox().intersects(new AABB(pos))) continue;
            ItemStack stack = item.getItem().copy();
            for (int i = 0; i < into.getContainerSize(); i++) {
                ItemStack there = into.getItem(i);
                if (there.isEmpty()) into.setItem(i, stack.copyWithCount(1));
                else if (ItemStack.isSameItemSameComponents(there, stack) && there.getCount() < there.getMaxStackSize())
                    there.grow(1);
                else continue;
                stack.shrink(1);
                if (stack.isEmpty()) item.discard();
                else item.setItem(stack);
                return true;
            }
        }
        return false;
    }

    /** Taste Q. */
    public static void thrown(LocalPlayer p, boolean all) {
        ItemStack held = p.getInventory().getSelectedItem();
        if (held.isEmpty()) return;
        ItemEntity item = add((ClientLevel) p.level(), p.getX(), p.getEyeY() - 0.3, p.getZ(),
                held.copyWithCount(all ? held.getCount() : 1), 40);
        if (item != null) item.setDeltaMovement(p.getLookAngle().scale(0.3));
    }

    static void tick(ClientLevel level, LocalPlayer player) {
        var it = drops.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            ItemEntity item = e.getKey();
            if (item.isRemoved()) { it.remove(); continue; }
            if (e.getValue() > 0) { e.setValue(e.getValue() - 1); continue; }
            if (!player.getBoundingBox().inflate(1, 0.5, 1).intersects(item.getBoundingBox())) continue;
            ItemStack rest = item.getItem().copy();
            int before = rest.getCount();
            player.getInventory().add(rest);
            if (rest.getCount() == before && !rest.isEmpty()) continue; // Inventar voll
            level.playLocalSound(item.getX(), item.getY(), item.getZ(), SoundEvents.ITEM_PICKUP,
                    SoundSource.PLAYERS, 0.2f, 1.6f, false);
            if (rest.isEmpty()) {
                level.removeEntity(item.getId(), Entity.RemovalReason.DISCARDED);
                it.remove();
            } else item.setItem(rest);
        }
    }

    static void clear(ClientLevel level) {
        if (level != null)
            drops.keySet().forEach(d -> level.removeEntity(d.getId(), Entity.RemovalReason.DISCARDED));
        drops.clear();
    }
}

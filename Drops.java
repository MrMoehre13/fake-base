package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.FluidTags;

import java.util.*;

/** Item-Drops, die nur lokal existieren und eingesammelt werden können. */
public final class Drops {
    private static final class Drop {
        int delay, safe; // Aufhebesperre und Schutz vor Lava in Ticks
        Vec3 velocity = Vec3.ZERO;
    }

    private static final Map<ItemEntity, Drop> drops = new LinkedHashMap<>();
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

    static boolean isShulker(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
    }

    /** Shulker behält beim Abbauen seinen Inhalt. */
    static ItemStack shulker(BlockState s, Container box) {
        ItemStack stack = new ItemStack(s.getBlock().asItem());
        if (box != null) {
            List<ItemStack> items = new ArrayList<>();
            for (int i = 0; i < box.getContainerSize(); i++) items.add(box.getItem(i).copy());
            stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
        }
        return stack;
    }

    /** Inhalt eines Shulker-Items in einen Behälter übernehmen. */
    static void unpack(ItemStack shulker, Container box) {
        ItemContainerContents contents = shulker.get(DataComponents.CONTAINER);
        NonNullList<ItemStack> items = NonNullList.withSize(27, ItemStack.EMPTY);
        if (contents != null) contents.copyInto(items);
        for (int i = 0; i < 27; i++) box.setItem(i, items.get(i));
    }

    static void spawn(ClientLevel level, BlockPos pos, ItemStack stack) {
        var random = level.getRandom();
        ItemEntity item = add(level, pos.getX() + 0.5, pos.getY() + 0.3, pos.getZ() + 0.5, stack, 10);
        if (item != null)
            drops.get(item).velocity = new Vec3(random.nextGaussian() * 0.02, 0.15, random.nextGaussian() * 0.02);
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
        item.setNoGravity(true); // Bewegung rechnen wir selbst, sonst hüpfen die Items
        item.setDeltaMovement(Vec3.ZERO);
        level.addEntity(item);
        Drop drop = new Drop();
        drop.delay = delay;
        drops.put(item, drop);
        return item;
    }

    /** Werfer und Spender. */
    static void eject(ClientLevel level, BlockPos pos, Direction dir, ItemStack stack) {
        ItemEntity item = add(level, pos.getX() + 0.5 + dir.getStepX() * 0.7, pos.getY() + 0.35 + dir.getStepY() * 0.7,
                pos.getZ() + 0.5 + dir.getStepZ() * 0.7, stack, 10);
        if (item != null)
            drops.get(item).velocity = new Vec3(dir.getStepX() * 0.25, dir.getStepY() * 0.25 + 0.1, dir.getStepZ() * 0.25);
    }

    /** Anzahl Items, die auf diesem Block liegen. */
    static int on(BlockPos pos) {
        int count = 0;
        for (ItemEntity item : drops.keySet())
            if (!item.isRemoved() && item.getBoundingBox().intersects(new AABB(pos))) count += item.getItem().getCount();
        return count;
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
        if (item != null) drops.get(item).velocity = p.getLookAngle().scale(0.3).add(0, 0.1, 0);
    }

    private static void move(ClientLevel level, ItemEntity item, Drop drop) {
        boolean water = level.getFluidState(item.blockPosition()).is(FluidTags.WATER);
        Vec3 v = water ? drop.velocity.scale(0.8).add(0, 0.01, 0) : drop.velocity.add(0, -0.04, 0);
        Vec3 from = item.position(), to = from.add(v);
        BlockHitResult hit = level.clip(new ClipContext(from.add(0, 0.05, 0), to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, item));
        if (hit.getType() != HitResult.Type.MISS) {
            Direction face = hit.getDirection();
            if (face == Direction.UP) { // liegen bleiben, kein Abprallen
                to = new Vec3(to.x - v.x, hit.getLocation().y, to.z - v.z);
                v = new Vec3(v.x * 0.5, 0, v.z * 0.5);
                to = to.add(v.x, 0, v.z);
            } else {
                to = from;
                v = new Vec3(0, Math.min(0, v.y), 0);
            }
        }
        drop.velocity = v.scale(0.98);
        item.setDeltaMovement(Vec3.ZERO);
        item.setPos(to.x, to.y, to.z);
    }

    static void tick(ClientLevel level, LocalPlayer player) {
        List<ItemEntity> burning = new ArrayList<>();
        var it = drops.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            ItemEntity item = e.getKey();
            Drop drop = e.getValue();
            if (item.isRemoved()) { it.remove(); continue; }
            move(level, item, drop);
            if (drop.safe > 0) drop.safe--;
            else if (level.getFluidState(item.blockPosition()).is(FluidTags.LAVA)
                    && !item.getItem().has(DataComponents.DAMAGE_RESISTANT)) {
                burning.add(item);
                it.remove();
                continue;
            }
            if (drop.delay > 0) { drop.delay--; continue; }
            if (!player.getBoundingBox().inflate(1, 0.5, 1).intersects(item.getBoundingBox())) continue;
            ItemStack stack = item.getItem().copy();
            int before = stack.getCount();
            player.getInventory().add(stack);
            if (stack.getCount() == before && !stack.isEmpty()) continue; // Inventar voll
            level.playLocalSound(item.getX(), item.getY(), item.getZ(), SoundEvents.ITEM_PICKUP,
                    SoundSource.PLAYERS, 0.2f, 1.6f, false);
            if (stack.isEmpty()) {
                level.removeEntity(item.getId(), Entity.RemovalReason.DISCARDED);
                it.remove();
            } else item.setItem(stack);
        }
        burning.forEach(item -> burn(level, item));
    }

    /** Verbrennt in Lava. Ein Shulker lässt dabei seinen Inhalt herausfliegen. */
    private static void burn(ClientLevel level, ItemEntity item) {
        ItemStack stack = item.getItem();
        level.removeEntity(item.getId(), Entity.RemovalReason.DISCARDED);
        Sounds.play(level, item.position(), "entity.generic.burn", 0.4f, 1);
        if (!isShulker(stack) || !stack.has(DataComponents.CONTAINER)) return;
        var random = level.getRandom();
        SimpleContainer box = new SimpleContainer(27);
        unpack(stack, box);
        for (int i = 0; i < 27; i++) {
            ItemEntity out = add(level, item.getX(), item.getY() + 0.5, item.getZ(), box.getItem(i), 20);
            if (out == null) continue;
            drops.get(out).safe = 60; // kurz geschützt, damit man den Inhalt retten kann
            drops.get(out).velocity = new Vec3(random.nextGaussian() * 0.15, 0.35, random.nextGaussian() * 0.15);
        }
    }

    static void clear(ClientLevel level) {
        if (level != null)
            drops.keySet().forEach(d -> level.removeEntity(d.getId(), Entity.RemovalReason.DISCARDED));
        drops.clear();
    }
}

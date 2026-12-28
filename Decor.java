package dev.fakebase;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.*;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.GlowItemFrame;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Schilder, Regale, Itemframes und andere Deko mit ihren Daten. */
final class Decor {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fake_base_extra.nbt");
    private static final Set<String> KINDS = Set.of("minecraft:item_frame", "minecraft:glow_item_frame",
            "minecraft:painting", "minecraft:armor_stand", "minecraft:block_display", "minecraft:item_display",
            "minecraft:text_display");
    private static final List<Entity> spawned = new ArrayList<>();

    /** Block-Entity-Daten einsetzen (Schildtext, Banner, Köpfe, Regalinhalt ...). */
    static void apply(ClientLevel level, BlockPos pos, CompoundTag tag) {
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return;
        try {
            be.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag.copy()));
        } catch (Exception ignored) {
            // kaputte Daten: der Block bleibt ohne Inhalt
        }
    }

    static void spawn(ClientLevel level, BlockPos origin, List<CompoundTag> entities) {
        for (CompoundTag source : entities) {
            String id = source.getStringOr("id", "");
            if (!KINDS.contains(id)) continue;
            try {
                CompoundTag tag = source.copy();
                tag.remove("UUID");
                ListTag rel = tag.getListOrEmpty("Pos");
                double x = origin.getX() + rel.getDoubleOr(0, 0), y = origin.getY() + rel.getDoubleOr(1, 0),
                        z = origin.getZ() + rel.getDoubleOr(2, 0);
                tag.put("Pos", Schematics.position(x, y, z));
                BlockPos at = BlockPos.containing(x, y, z);
                tag.putIntArray("block_pos", new int[]{at.getX(), at.getY(), at.getZ()});
                var type = EntityType.byString(id);
                if (type.isEmpty()) continue;
                Entity entity = type.get().create(level, EntitySpawnReason.LOAD);
                if (entity == null) continue;
                entity.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));
                add(level, entity);
            } catch (Exception ignored) {
                // einzelne Deko überspringen
            }
        }
    }

    private static void add(ClientLevel level, Entity entity) {
        entity.setId(FakeBase.fakeId());
        level.addEntity(entity);
        spawned.add(entity);
    }

    /** Itemframe an eine Blockseite hängen. */
    static boolean place(ClientLevel level, LocalPlayer p, InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = p.getItemInHand(hand);
        boolean glow = stack.is(Items.GLOW_ITEM_FRAME);
        if (!glow && !stack.is(Items.ITEM_FRAME)) return false;
        Direction face = hit.getDirection();
        BlockPos at = hit.getBlockPos().relative(face);
        if (!FakeBase.inside(at)) return false;
        add(level, glow ? new GlowItemFrame(level, at, face) : new ItemFrame(level, at, face));
        Sounds.block(level, at, "entity.item_frame.place", 1, 1);
        if (!p.isCreative()) stack.shrink(1);
        return true;
    }

    /** Rechtsklick auf einen Frame: Item einsetzen oder drehen. */
    static void use(ClientLevel level, LocalPlayer p, InteractionHand hand, Entity e) {
        if (hand != InteractionHand.MAIN_HAND || !(e instanceof ItemFrame frame) || !spawned.contains(e)) return;
        ItemStack held = p.getItemInHand(hand);
        if (frame.getItem().isEmpty()) {
            if (held.isEmpty()) return;
            frame.setItem(held.copyWithCount(1), false);
            Sounds.block(level, frame.blockPosition(), "entity.item_frame.add_item", 1, 1);
            if (!p.isCreative()) held.shrink(1);
        } else {
            frame.setRotation(frame.getRotation() + 1);
            Sounds.block(level, frame.blockPosition(), "entity.item_frame.rotate_item", 1, 1);
        }
    }

    static void attack(ClientLevel level, Entity e) {
        if (!(e instanceof ItemFrame frame) || !spawned.contains(e)) return;
        BlockPos at = frame.blockPosition();
        if (!frame.getItem().isEmpty()) {
            Drops.spawn(level, at, frame.getItem().copy());
            frame.setItem(ItemStack.EMPTY, false);
            Sounds.block(level, at, "entity.item_frame.remove_item", 1, 1);
        } else {
            Drops.spawn(level, at, new ItemStack(e.getType() == EntityType.GLOW_ITEM_FRAME
                    ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME));
            Sounds.block(level, at, "entity.item_frame.break", 1, 1);
            level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
            spawned.remove(e);
        }
    }

    /** Schild bearbeiten oder Item ins Regal legen. */
    static boolean block(ClientLevel level, LocalPlayer p, InteractionHand hand, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        BlockEntity be = level.getBlockEntity(pos);
        ItemStack held = p.getItemInHand(hand);
        if (be instanceof SignBlockEntity sign) {
            boolean front = sign.isFacingFrontText(p);
            if (held.getItem() instanceof DyeItem dye) {
                sign.setText(sign.getText(front).setColor(dye.getDyeColor()), front);
                Sounds.block(level, pos, "item.dye.use", 1, 1);
            } else if (held.is(Items.GLOW_INK_SAC)) {
                sign.setText(sign.getText(front).setHasGlowingText(true), front);
                Sounds.block(level, pos, "item.glow_ink_sac.use", 1, 1);
            } else {
                p.openTextEdit(sign, front);
                return true;
            }
            if (!p.isCreative()) held.shrink(1);
            return true;
        }
        if (be instanceof Container shelf && state.getBlock().getDescriptionId().endsWith("_shelf")) {
            Direction facing = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
            if (hit.getDirection() != facing) return false;
            Direction right = facing.getOpposite().getClockWise();
            Vec3 off = hit.getLocation().subtract(Vec3.atCenterOf(pos));
            double along = off.x * right.getStepX() + off.z * right.getStepZ() + 0.5;
            int slot = Math.max(0, Math.min(2, (int) (along * 3)));
            ItemStack old = shelf.getItem(slot).copy();
            shelf.setItem(slot, held.copy());
            p.setItemInHand(hand, old);
            Sounds.block(level, pos, "block.shelf.single_swap", 1, 1);
            return true;
        }
        return false;
    }

    /** Beim Speichern: alles, was der Client von Schildern, Bannern und Frames kennt. */
    static void save(Minecraft mc, BlockPos min, BlockPos max) throws IOException {
        CompoundTag blocks = new CompoundTag();
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            BlockEntity be = mc.level.getBlockEntity(pos);
            if (be == null) continue;
            BlockPos rel = pos.subtract(min);
            blocks.put(rel.getX() + "," + rel.getY() + "," + rel.getZ(),
                    be.saveWithoutMetadata(mc.level.registryAccess()));
        }
        ListTag entities = new ListTag();
        AABB box = new AABB(min.getX(), min.getY(), min.getZ(), max.getX() + 1, max.getY() + 1, max.getZ() + 1);
        for (Entity e : mc.level.entitiesForRendering()) {
            String id = EntityType.getKey(e.getType()).toString();
            if (!KINDS.contains(id) || !box.contains(e.position())) continue;
            TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, mc.level.registryAccess());
            e.saveWithoutId(out);
            CompoundTag tag = out.buildResult();
            tag.putString("id", id);
            tag.put("Pos", Schematics.position(e.getX() - min.getX(), e.getY() - min.getY(), e.getZ() - min.getZ()));
            entities.add(tag);
        }
        CompoundTag root = new CompoundTag();
        root.put("blocks", blocks);
        root.put("entities", entities);
        NbtIo.writeCompressed(root, FILE);
    }

    static void loadSaved(Schematics.Base base) throws IOException {
        if (!Files.exists(FILE)) return;
        CompoundTag root = NbtIo.readCompressed(FILE, NbtAccounter.unlimitedHeap());
        CompoundTag blocks = root.getCompoundOrEmpty("blocks");
        for (String key : blocks.keySet()) {
            String[] p = key.split(",");
            base.data().put(new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])),
                    blocks.getCompoundOrEmpty(key));
        }
        ListTag entities = root.getListOrEmpty("entities");
        for (int i = 0; i < entities.size(); i++) base.entities().add(entities.getCompoundOrEmpty(i));
    }

    static void clear(ClientLevel level) {
        if (level != null)
            spawned.forEach(e -> level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED));
        spawned.clear();
    }
}

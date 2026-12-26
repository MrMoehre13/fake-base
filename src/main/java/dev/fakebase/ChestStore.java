package dev.fakebase;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Inhalte von Kisten, Fässern, Shulkern und Öfen. Lesen geht nur im Singleplayer. */
final class ChestStore {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fake_base_chests.nbt");

    static int save(Minecraft mc, BlockPos min, BlockPos max) throws IOException {
        var server = mc.getSingleplayerServer();
        if (server == null) { Files.deleteIfExists(FILE); return -1; }
        var dim = mc.level.dimension();
        // Block-Entities nur auf dem Thread des integrierten Servers lesen
        CompoundTag root = server.submit(() -> {
            var world = server.getLevel(dim);
            RegistryOps<Tag> ops = world.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            CompoundTag all = new CompoundTag();
            for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
                if (!(world.getBlockEntity(pos) instanceof Container box)) continue;
                CompoundTag items = new CompoundTag();
                items.putInt("size", box.getContainerSize());
                for (int i = 0; i < box.getContainerSize(); i++) {
                    ItemStack stack = box.getItem(i);
                    if (!stack.isEmpty()) items.put(Integer.toString(i), ItemStack.CODEC.encodeStart(ops, stack).getOrThrow());
                }
                BlockPos rel = pos.subtract(min);
                all.put(rel.getX() + "," + rel.getY() + "," + rel.getZ(), items);
            }
            return all;
        }).join();
        NbtIo.writeCompressed(root, FILE);
        return root.keySet().size();
    }

    static void load(Minecraft mc, BlockPos origin, Map<BlockPos, SimpleContainer> out) throws IOException {
        if (!Files.exists(FILE)) return;
        RegistryOps<Tag> ops = mc.player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        CompoundTag root = NbtIo.readCompressed(FILE, NbtAccounter.unlimitedHeap());
        for (String key : root.keySet()) {
            String[] p = key.split(",");
            CompoundTag items = root.getCompoundOrEmpty(key);
            SimpleContainer box = new SimpleContainer(items.getIntOr("size", 27));
            for (int i = 0; i < box.getContainerSize(); i++) {
                Tag tag = items.get(Integer.toString(i));
                if (tag != null) box.setItem(i, ItemStack.CODEC.parse(ops, tag).result().orElse(ItemStack.EMPTY));
            }
            out.put(origin.offset(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])), box);
        }
    }
}

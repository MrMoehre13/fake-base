package dev.fakebase;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class FakeInventory {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fake_base_inventory.nbt");
    private static List<ItemStack> real;
    private static int slot;

    static void save(LocalPlayer player) throws IOException {
        RegistryOps<Tag> ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        Inventory inv = player.getInventory();
        CompoundTag root = new CompoundTag();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.isEmpty()) root.put(Integer.toString(i), ItemStack.CODEC.encodeStart(ops, stack).getOrThrow());
        }
        NbtIo.writeCompressed(root, FILE);
    }

    /** Merkt sich das echte Inventar und setzt das gespeicherte ein (ohne Datei bleibt alles wie es ist). */
    static void apply(LocalPlayer player) throws IOException {
        Inventory inv = player.getInventory();
        slot = inv.getSelectedSlot();
        real = new ArrayList<>();
        for (int i = 0; i < inv.getContainerSize(); i++) real.add(inv.getItem(i).copy());
        if (!Files.exists(FILE)) return;
        RegistryOps<Tag> ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        CompoundTag root = NbtIo.readCompressed(FILE, NbtAccounter.unlimitedHeap());
        for (int i = 0; i < inv.getContainerSize(); i++) {
            Tag tag = root.get(Integer.toString(i));
            inv.setItem(i, tag == null ? ItemStack.EMPTY : ItemStack.CODEC.parse(ops, tag).result().orElse(ItemStack.EMPTY));
        }
    }

    static void restore(LocalPlayer player) {
        if (real == null) return;
        Inventory inv = player.getInventory();
        for (int i = 0; i < real.size(); i++) inv.setItem(i, real.get(i));
        inv.setSelectedSlot(slot);
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
        real = null;
    }
}

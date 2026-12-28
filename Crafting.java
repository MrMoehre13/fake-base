package dev.fakebase;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Der Client kennt keine Rezepte: Sie werden im Singleplayer exportiert und später lokal geprüft. */
final class Crafting {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fake_base_recipes.nbt");
    private static List<CraftingRecipe> recipes;
    private static final List<AbstractCookingRecipe> cooking = new ArrayList<>();

    private static final List<SmithingRecipe> smithing = new ArrayList<>();

    static List<SmithingRecipe> smithing(Minecraft mc) {
        if (recipes == null) load(mc);
        return smithing;
    }

    static List<AbstractCookingRecipe> cooking(Minecraft mc) {
        if (recipes == null) load(mc);
        return cooking;
    }

    static void export(Minecraft mc) throws IOException {
        var server = mc.getSingleplayerServer();
        if (server == null) return; // alte Datei behalten
        CompoundTag root = server.submit(() -> {
            RegistryOps<Tag> ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            ListTag list = new ListTag();
            for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
                if (holder.value() instanceof CraftingRecipe || holder.value() instanceof AbstractCookingRecipe
                        || holder.value() instanceof SmithingRecipe)
                    Recipe.CODEC.encodeStart(ops, holder.value()).result().ifPresent(list::add);
            }
            CompoundTag tag = new CompoundTag();
            tag.put("recipes", list);
            return tag;
        }).join();
        NbtIo.writeCompressed(root, FILE);
        recipes = null;
    }

    private static void load(Minecraft mc) {
        recipes = new ArrayList<>();
        cooking.clear();
        smithing.clear();
        if (!Files.exists(FILE)) {
            vanilla(mc);
            return;
        }
        try {
            RegistryOps<Tag> ops = mc.player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            for (Tag tag : NbtIo.readCompressed(FILE, NbtAccounter.unlimitedHeap()).getListOrEmpty("recipes")) {
                Recipe.CODEC.parse(ops, tag).result().ifPresent(Crafting::add);
            }
        } catch (IOException ignored) {
            // dann eben nur die Vanilla-Rezepte
        }
        if (recipes.isEmpty()) vanilla(mc);
    }

    private static void add(Recipe<?> r) {
        if (r instanceof CraftingRecipe c) recipes.add(c);
        else if (r instanceof AbstractCookingRecipe c) cooking.add(c);
        else if (r instanceof SmithingRecipe c) smithing.add(c);
    }

    /** Die Vanilla-Rezepte liegen im Spiel selbst, man muss also nichts exportieren. */
    private static void vanilla(Minecraft mc) {
        var ops = mc.player.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        ServerPacksSource.createVanillaPackSource().listResources(PackType.SERVER_DATA, "minecraft", "recipe",
                (id, supplier) -> {
                    try (var reader = new InputStreamReader(supplier.get(), StandardCharsets.UTF_8)) {
                        Recipe.CODEC.parse(ops, JsonParser.parseReader(reader)).result().ifPresent(Crafting::add);
                    } catch (Exception ignored) {
                        // einzelnes Rezept überspringen
                    }
                });
    }

    /** Rezept für ein 3x3-Raster oder null. */
    static CraftingRecipe find(Minecraft mc, CraftingInput input) {
        if (recipes == null) load(mc);
        if (input.isEmpty()) return null;
        for (CraftingRecipe r : recipes) if (r.matches(input, mc.level)) return r;
        return null;
    }

    static void tick(Minecraft mc) {
        AbstractContainerMenu menu = mc.player.containerMenu;
        int size = menu instanceof CraftingMenu ? 3 : menu instanceof InventoryMenu ? 2 : 0;
        if (size == 0) return;
        if (recipes == null) load(mc);
        List<ItemStack> grid = new ArrayList<>();
        for (int i = 1; i <= size * size; i++) grid.add(menu.getSlot(i).getItem());
        CraftingInput input = CraftingInput.of(size, size, grid);
        ItemStack result = ItemStack.EMPTY;
        if (!input.isEmpty()) {
            for (CraftingRecipe r : recipes) {
                if (r.matches(input, mc.level)) {
                    result = r.assemble(input, mc.player.registryAccess());
                    break;
                }
            }
        }
        if (!ItemStack.matches(menu.getSlot(0).getItem(), result)) menu.getSlot(0).set(result);
    }
}

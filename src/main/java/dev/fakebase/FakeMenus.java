package dev.fakebase;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.MapPostProcessing;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

/** Menüs, die sonst der Server berechnet. Beim Schließen kommen die Items ins Inventar zurück. */
final class FakeMenus {
    private static void giveBack(AbstractContainerMenu menu, Player p, int from, int until) {
        for (int i = from; i < until; i++) {
            Slot slot = menu.getSlot(i);
            if (slot.hasItem()) p.getInventory().add(slot.remove(slot.getItem().getCount()));
        }
    }

    /** Ergebnisse, die der Client nicht selbst berechnet. */
    static void tick(Minecraft mc) {
        AbstractContainerMenu menu = mc.player.containerMenu;
        if (menu instanceof Smithing) {
            SmithingRecipeInput input = new SmithingRecipeInput(menu.getSlot(0).getItem(),
                    menu.getSlot(1).getItem(), menu.getSlot(2).getItem());
            ItemStack result = ItemStack.EMPTY;
            for (SmithingRecipe r : dev.fakebase.Crafting.smithing(mc))
                if (r.matches(input, mc.level)) {
                    result = r.assemble(input, mc.player.registryAccess());
                    break;
                }
            put(menu, 3, result);
        } else if (menu instanceof StonecutterMenu cutter) {
            int i = cutter.getSelectedRecipeIndex();
            var entries = cutter.getVisibleRecipes().entries();
            ItemStack result = ItemStack.EMPTY;
            if (i >= 0 && i < entries.size() && menu.getSlot(0).hasItem())
                result = entries.get(i).recipe().optionDisplay()
                        .resolveForFirstStack(SlotDisplayContext.fromLevel(mc.level));
            put(menu, 1, result);
        } else if (menu instanceof Cartography) {
            ItemStack map = menu.getSlot(0).getItem(), extra = menu.getSlot(1).getItem();
            ItemStack result = ItemStack.EMPTY;
            if (map.is(Items.FILLED_MAP)) {
                if (extra.is(Items.MAP)) result = map.copyWithCount(2);
                else if (extra.is(Items.PAPER) || extra.is(Items.GLASS_PANE)) {
                    result = map.copyWithCount(1);
                    result.set(DataComponents.MAP_POST_PROCESSING,
                            extra.is(Items.PAPER) ? MapPostProcessing.SCALE : MapPostProcessing.LOCK);
                }
            }
            put(menu, 2, result);
        }
    }

    private static void put(AbstractContainerMenu menu, int slot, ItemStack stack) {
        if (!ItemStack.matches(menu.getSlot(slot).getItem(), stack)) menu.getSlot(slot).set(stack);
    }

    static final class Grindstone extends GrindstoneMenu {
        Grindstone(Inventory inv) { super(0, inv); }

        @Override
        public void removed(Player p) {
            giveBack(this, p, 0, 2);
            super.removed(p);
        }
    }

    static final class Smithing extends SmithingMenu {
        Smithing(Inventory inv) { super(0, inv); }

        @Override
        public void removed(Player p) {
            giveBack(this, p, 0, 3);
            super.removed(p);
        }
    }

    static final class Stonecutter extends StonecutterMenu {
        Stonecutter(Inventory inv) { super(0, inv); }

        @Override
        public void removed(Player p) {
            giveBack(this, p, 0, 1);
            super.removed(p);
        }
    }

    static final class Loom extends LoomMenu {
        Loom(Inventory inv) { super(0, inv); }

        @Override
        public void removed(Player p) {
            giveBack(this, p, 0, 3);
            super.removed(p);
        }
    }

    static final class Cartography extends CartographyTableMenu {
        Cartography(Inventory inv) { super(0, inv); }

        @Override
        public void removed(Player p) {
            giveBack(this, p, 0, 2);
            super.removed(p);
        }
    }

    static final class Crafting extends CraftingMenu {
        Crafting(Inventory inv) { super(0, inv); }

        @Override
        public void removed(Player p) {
            giveBack(this, p, 1, 10);
            super.removed(p);
        }
    }

    static final class Anvil extends AnvilMenu {
        Anvil(Inventory inv) { super(0, inv); }

        @Override
        public void removed(Player p) {
            giveBack(this, p, 0, 2);
            super.removed(p);
        }
    }

    static final class Enchanting extends EnchantmentMenu {
        private static int seed = RandomSource.create().nextInt();
        private final Player player;
        private final BlockPos table;

        Enchanting(Inventory inv, BlockPos table) {
            super(0, inv);
            this.player = inv.player;
            this.table = table.immutable();
        }

        @Override
        public void removed(Player p) {
            giveBack(this, p, 0, 2);
            super.removed(p);
        }

        @Override
        public void slotsChanged(Container container) {
            if (player == null) return;
            ItemStack stack = getSlot(0).getItem();
            int shelves = 0;
            for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS)
                if (EnchantingTableBlock.isValidBookShelf(player.level(), table, offset)) shelves++;
            RandomSource random = RandomSource.create(seed);
            for (int i = 0; i < 3; i++) {
                costs[i] = stack.isEmpty() || !stack.isEnchantable() ? 0
                        : EnchantmentHelper.getEnchantmentCost(random, i, shelves, stack);
                if (costs[i] < i + 1) costs[i] = 0;
                enchantClue[i] = -1;
                levelClue[i] = -1;
            }
            Registry<Enchantment> registry = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            for (int i = 0; i < 3; i++) {
                if (costs[i] == 0) continue;
                List<EnchantmentInstance> list = roll(i, stack);
                if (list.isEmpty()) continue;
                EnchantmentInstance clue = list.get(random.nextInt(list.size()));
                enchantClue[i] = registry.asHolderIdMap().getId(clue.enchantment());
                levelClue[i] = clue.level();
            }
        }

        private List<EnchantmentInstance> roll(int slot, ItemStack stack) {
            Registry<Enchantment> registry = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            var allowed = registry.get(EnchantmentTags.IN_ENCHANTING_TABLE);
            if (allowed.isEmpty()) return List.of();
            RandomSource random = RandomSource.create(seed + slot);
            List<EnchantmentInstance> list = new ArrayList<>(EnchantmentHelper.selectEnchantment(
                    random, stack, costs[slot], allowed.get().stream().map(h -> (Holder<Enchantment>) h)));
            if (stack.is(Items.BOOK) && list.size() > 1) list.remove(random.nextInt(list.size()));
            return list;
        }

        @Override
        public boolean clickMenuButton(Player p, int id) {
            if (id < 0 || id >= 3 || costs[id] == 0) return false;
            ItemStack stack = getSlot(0).getItem(), lapis = getSlot(1).getItem();
            int price = id + 1;
            if (stack.isEmpty() || !p.isCreative() && (lapis.getCount() < price
                    || p.experienceLevel < price || p.experienceLevel < costs[id])) return false;
            List<EnchantmentInstance> list = roll(id, stack);
            if (list.isEmpty()) return false;
            ItemStack result = stack.is(Items.BOOK) ? stack.transmuteCopy(Items.ENCHANTED_BOOK) : stack.copy();
            for (EnchantmentInstance e : list) result.enchant(e.enchantment(), e.level());
            if (!p.isCreative()) {
                p.experienceLevel -= price;
                lapis.shrink(price);
                if (lapis.isEmpty()) getSlot(1).set(ItemStack.EMPTY);
            }
            seed = RandomSource.create().nextInt();
            getSlot(0).set(result);
            slotsChanged(getSlot(0).container);
            p.level().playLocalSound(table.getX() + 0.5, table.getY() + 0.5, table.getZ() + 0.5,
                    SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.BLOCKS, 1, 1, false);
            return true;
        }
    }
}

package dev.fakebase;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.CrafterMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.*;

/** Öfen, Trichter, Werfer, Spender und Braustände, nur lokal. */
final class Machines {
    private static final class Heat { int lit, duration, progress, total; }
    private static final class Brew { int fuel, time; Item ingredient; }
    private static final Map<BlockPos, Brew> brewing = new HashMap<>();
    private static BrewingStandMenu brewMenu;
    private static BlockPos brewPos;
    private static CrafterMenu crafterMenu;
    private static BlockPos crafterPos;

    private static final Set<BlockPos> machines = new HashSet<>();
    private static final Map<BlockPos, Heat> furnaces = new HashMap<>();
    private static final Map<BlockPos, Integer> cooldown = new HashMap<>(), firing = new HashMap<>();
    private static BlockPos openPos;
    private static AbstractFurnaceMenu openMenu;

    static void track(BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        if (b instanceof AbstractFurnaceBlock || b instanceof HopperBlock || b instanceof DispenserBlock
                || b instanceof BrewingStandBlock || b instanceof CrafterBlock)
            machines.add(pos.immutable());
        else machines.remove(pos);
    }

    static void clear() {
        machines.clear();
        furnaces.clear();
        brewing.clear();
        brewMenu = null;
        crafterMenu = null;
        cooldown.clear();
        firing.clear();
        openPos = null;
        openMenu = null;
    }

    /** Verbindet ein geöffnetes Ofen-Menü mit dem Inhalt des Ofens. */
    static void open(BlockPos pos, AbstractFurnaceMenu menu) {
        openPos = pos.immutable();
        openMenu = menu;
        SimpleContainer box = FakeBase.container(openPos, 3);
        for (int i = 0; i < 3; i++) menu.getSlot(i).set(box.getItem(i).copy());
    }

    static void open(BlockPos pos, BrewingStandMenu menu) {
        brewPos = pos.immutable();
        brewMenu = menu;
        SimpleContainer box = FakeBase.container(brewPos, 5);
        for (int i = 0; i < 5; i++) menu.getSlot(i).set(box.getItem(i).copy());
    }

    static void open(BlockPos pos, CrafterMenu menu) {
        crafterPos = pos.immutable();
        crafterMenu = menu;
        SimpleContainer box = FakeBase.container(crafterPos, 9);
        for (int i = 0; i < 9; i++) menu.getSlot(i).set(box.getItem(i).copy());
    }

    static void tick(Minecraft mc, ClientLevel level, boolean building) {
        if (building) return;
        boolean crafting = crafterMenu != null && mc.player.containerMenu == crafterMenu && machines.contains(crafterPos);
        if (crafting) {
            SimpleContainer box = FakeBase.container(crafterPos, 9);
            for (int i = 0; i < 9; i++) box.setItem(i, crafterMenu.getSlot(i).getItem().copy());
        }
        boolean stand = brewMenu != null && mc.player.containerMenu == brewMenu && machines.contains(brewPos);
        if (stand) {
            SimpleContainer box = FakeBase.container(brewPos, 5);
            for (int i = 0; i < 5; i++) box.setItem(i, brewMenu.getSlot(i).getItem().copy());
        }
        boolean open = openMenu != null && mc.player.containerMenu == openMenu && machines.contains(openPos);
        if (open) {
            SimpleContainer box = FakeBase.container(openPos, 3);
            for (int i = 0; i < 3; i++) box.setItem(i, openMenu.getSlot(i).getItem().copy());
        }
        for (BlockPos p : new ArrayList<>(machines)) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof AbstractFurnaceBlock) furnace(mc, level, p, s);
            else if (s.getBlock() instanceof HopperBlock) hopper(level, p, s);
            else if (s.getBlock() instanceof DispenserBlock) dispenser(level, p, s);
            else if (s.getBlock() instanceof BrewingStandBlock) brew(level, p, s);
            else if (s.getBlock() instanceof CrafterBlock) crafter(mc, level, p, s);
        }
        if (crafting) {
            SimpleContainer box = FakeBase.container(crafterPos, 9);
            for (int i = 0; i < 9; i++) crafterMenu.getSlot(i).set(box.getItem(i).copy());
        } else crafterMenu = null;
        if (stand) {
            SimpleContainer box = FakeBase.container(brewPos, 5);
            for (int i = 0; i < 5; i++) brewMenu.getSlot(i).set(box.getItem(i).copy());
            Brew b = brewing.getOrDefault(brewPos, new Brew());
            brewMenu.setData(0, b.time);
            brewMenu.setData(1, b.fuel);
        } else brewMenu = null;
        if (open) {
            SimpleContainer box = FakeBase.container(openPos, 3);
            for (int i = 0; i < 3; i++) openMenu.getSlot(i).set(box.getItem(i).copy());
            Heat h = furnaces.getOrDefault(openPos, new Heat());
            openMenu.setData(0, h.lit);
            openMenu.setData(1, h.duration);
            openMenu.setData(2, h.progress);
            openMenu.setData(3, h.total);
        } else openMenu = null;
    }

    private static AbstractCookingRecipe recipe(Minecraft mc, Block furnace, ItemStack in) {
        if (in.isEmpty()) return null;
        SingleRecipeInput input = new SingleRecipeInput(in);
        for (AbstractCookingRecipe r : Crafting.cooking(mc)) {
            boolean fits = furnace == Blocks.BLAST_FURNACE ? r instanceof BlastingRecipe
                    : furnace == Blocks.SMOKER ? r instanceof SmokingRecipe : r instanceof SmeltingRecipe;
            if (fits && r.matches(input, mc.level)) return r;
        }
        return null;
    }

    private static void furnace(Minecraft mc, ClientLevel level, BlockPos p, BlockState s) {
        Container box = FakeBase.chests.get(p);
        Heat h = furnaces.get(p);
        if (box == null || box.getItem(0).isEmpty() && h == null) return;
        if (h == null) furnaces.put(p, h = new Heat());
        ItemStack in = box.getItem(0), out = box.getItem(2);
        AbstractCookingRecipe r = recipe(mc, s.getBlock(), in);
        ItemStack result = r == null ? ItemStack.EMPTY
                : r.assemble(new SingleRecipeInput(in), mc.player.registryAccess());
        boolean can = !result.isEmpty() && (out.isEmpty() || ItemStack.isSameItemSameComponents(out, result)
                && out.getCount() + result.getCount() <= out.getMaxStackSize());
        if (h.lit > 0) h.lit--;
        if (h.lit == 0 && can) {
            ItemStack fuel = box.getItem(1);
            int burn = level.fuelValues().burnDuration(fuel);
            if (s.getBlock() != Blocks.FURNACE) burn /= 2;
            if (burn > 0) {
                h.lit = h.duration = burn;
                boolean lava = fuel.is(Items.LAVA_BUCKET);
                fuel.shrink(1);
                if (lava) box.setItem(1, new ItemStack(Items.BUCKET));
            }
        }
        h.total = r == null ? 0 : r.cookingTime();
        if (h.lit > 0 && can) {
            if (++h.progress >= h.total) {
                h.progress = 0;
                if (out.isEmpty()) box.setItem(2, result.copy());
                else out.grow(result.getCount());
                in.shrink(1);
            }
        } else h.progress = 0;
        if (s.getValue(BlockStateProperties.LIT) != h.lit > 0)
            FakeBase.set(p, s.setValue(BlockStateProperties.LIT, h.lit > 0));
    }

    private static void brew(ClientLevel level, BlockPos p, BlockState s) {
        Container box = FakeBase.chests.get(p);
        if (box == null) return;
        Brew b = brewing.computeIfAbsent(p, k -> new Brew());
        ItemStack in = box.getItem(3), powder = box.getItem(4);
        if (b.fuel <= 0 && powder.is(Items.BLAZE_POWDER)) {
            b.fuel = 20;
            powder.shrink(1);
        }
        var potions = level.potionBrewing();
        boolean can = false;
        for (int i = 0; i < 3; i++) can |= !box.getItem(i).isEmpty() && potions.hasMix(box.getItem(i), in);
        if (b.time > 0) {
            b.time--;
            if (!can || !in.is(b.ingredient)) b.time = 0;
            else if (b.time == 0) {
                for (int i = 0; i < 3; i++)
                    if (!box.getItem(i).isEmpty()) box.setItem(i, potions.mix(in, box.getItem(i)));
                in.shrink(1);
                level.playLocalSound(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                        SoundEvents.BREWING_STAND_BREW, SoundSource.BLOCKS, 1, 1, false);
            }
        } else if (can && b.fuel > 0) {
            b.fuel--;
            b.time = 400;
            b.ingredient = in.getItem();
        }
        BlockState next = s
                .setValue(BlockStateProperties.HAS_BOTTLE_0, !box.getItem(0).isEmpty())
                .setValue(BlockStateProperties.HAS_BOTTLE_1, !box.getItem(1).isEmpty())
                .setValue(BlockStateProperties.HAS_BOTTLE_2, !box.getItem(2).isEmpty());
        if (next != s) FakeBase.set(p, next);
    }

    private static void crafter(Minecraft mc, ClientLevel level, BlockPos p, BlockState s) {
        boolean powered = level.hasNeighborSignal(p);
        if (powered == s.getValue(BlockStateProperties.TRIGGERED)) return;
        FakeBase.set(p, s.setValue(BlockStateProperties.TRIGGERED, powered));
        Container own = FakeBase.chests.get(p);
        if (!powered || own == null) return;
        List<ItemStack> grid = new ArrayList<>();
        for (int i = 0; i < 9; i++) grid.add(own.getItem(i));
        CraftingInput input = CraftingInput.of(3, 3, grid);
        CraftingRecipe r = Crafting.find(mc, input);
        if (r == null) return;
        ItemStack result = r.assemble(input, mc.player.registryAccess());
        for (int i = 0; i < 9; i++) {
            ItemStack in = own.getItem(i);
            if (in.isEmpty()) continue;
            if (in.is(Items.WATER_BUCKET) || in.is(Items.LAVA_BUCKET) || in.is(Items.MILK_BUCKET))
                own.setItem(i, new ItemStack(Items.BUCKET));
            else in.shrink(1);
        }
        Direction front = s.getValue(BlockStateProperties.ORIENTATION).front();
        Container target = new SimpleContainer(result.copy());
        while (!target.getItem(0).isEmpty() && push(level, target, p.relative(front), front)) { }
        if (!target.getItem(0).isEmpty()) Drops.eject(level, p, front, target.getItem(0));
    }

    /** Behälter an einer Position oder null. */
    private static Container box(ClientLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        Block b = s.getBlock();
        if (b instanceof AbstractFurnaceBlock) return FakeBase.container(p, 3);
        if (b instanceof HopperBlock) return FakeBase.container(p, 5);
        if (b instanceof DispenserBlock || b instanceof CrafterBlock) return FakeBase.container(p, 9);
        if (!(b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock)) return null;
        Container box = FakeBase.container(p, 27);
        if (b instanceof ChestBlock && s.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            Container other = FakeBase.container(p.relative(ChestBlock.getConnectedDirection(s)), 27);
            return s.getValue(ChestBlock.TYPE) == ChestType.RIGHT
                    ? new CompoundContainer(box, other) : new CompoundContainer(other, box);
        }
        return box;
    }

    /** Legt ein Item in einen der Slots von..bis (ohne bis). */
    private static boolean insert(Container to, ItemStack one, int from, int until) {
        for (int i = from; i < until; i++) {
            ItemStack there = to.getItem(i);
            if (there.isEmpty()) to.setItem(i, one.copy());
            else if (ItemStack.isSameItemSameComponents(there, one) && there.getCount() < there.getMaxStackSize())
                there.grow(1);
            else continue;
            to.setChanged();
            return true;
        }
        return false;
    }

    /** side = Richtung, in die das Item wandert. Öfen: von oben Eingabe, von der Seite Brennstoff. */
    private static boolean push(ClientLevel level, Container from, BlockPos target, Direction side) {
        Container to = box(level, target);
        if (to == null) return false;
        boolean furnace = level.getBlockState(target).getBlock() instanceof AbstractFurnaceBlock;
        for (int i = 0; i < from.getContainerSize(); i++) {
            ItemStack stack = from.getItem(i);
            if (stack.isEmpty()) continue;
            if (level.getBlockState(target).getBlock() instanceof ShulkerBoxBlock && Drops.isShulker(stack)) continue;
            int first = 0, until = to.getContainerSize();
            if (furnace) {
                first = side == Direction.DOWN ? 0 : 1;
                if (first == 1 && !level.fuelValues().isFuel(stack)) continue;
                until = first + 1;
            }
            if (insert(to, stack.copyWithCount(1), first, until)) {
                stack.shrink(1);
                from.setChanged();
                return true;
            }
        }
        return false;
    }

    private static void hopper(ClientLevel level, BlockPos p, BlockState s) {
        boolean enabled = !level.hasNeighborSignal(p);
        if (s.getValue(HopperBlock.ENABLED) != enabled) FakeBase.set(p, s.setValue(HopperBlock.ENABLED, enabled));
        int wait = cooldown.getOrDefault(p, 0);
        if (wait > 0) { cooldown.put(p, wait - 1); return; }
        if (!enabled) return;
        Container own = FakeBase.container(p, 5);
        Direction facing = s.getValue(HopperBlock.FACING);
        boolean moved = push(level, own, p.relative(facing), facing);
        BlockPos above = p.above();
        Container source = box(level, above);
        if (source == null) moved |= Drops.collect(above, own);
        else {
            boolean furnace = level.getBlockState(above).getBlock() instanceof AbstractFurnaceBlock;
            for (int i = furnace ? 2 : 0; i < source.getContainerSize(); i++) {
                ItemStack stack = source.getItem(i);
                if (stack.isEmpty() || !insert(own, stack.copyWithCount(1), 0, 5)) continue;
                stack.shrink(1);
                source.setChanged();
                moved = true;
                break;
            }
        }
        if (moved) cooldown.put(p, 7);
    }

    private static void dispenser(ClientLevel level, BlockPos p, BlockState s) {
        boolean powered = level.hasNeighborSignal(p) || level.hasNeighborSignal(p.above());
        if (powered != s.getValue(BlockStateProperties.TRIGGERED)) {
            FakeBase.set(p, s.setValue(BlockStateProperties.TRIGGERED, powered));
            if (powered) firing.put(p, 4);
        }
        Integer wait = firing.get(p);
        if (wait == null) return;
        if (wait > 0) { firing.put(p, wait - 1); return; }
        firing.remove(p);
        Container own = FakeBase.container(p, 9);
        List<Integer> filled = new ArrayList<>();
        for (int i = 0; i < 9; i++) if (!own.getItem(i).isEmpty()) filled.add(i);
        if (filled.isEmpty()) return;
        int slot = filled.get(level.getRandom().nextInt(filled.size()));
        ItemStack stack = own.getItem(slot);
        Direction facing = s.getValue(BlockStateProperties.FACING);
        BlockPos front = p.relative(facing);
        BlockState there = level.getBlockState(front);
        if (s.is(Blocks.DROPPER)) {
            if (box(level, front) != null) {
                Container one = new SimpleContainer(stack.copyWithCount(1));
                if (push(level, one, front, facing)) stack.shrink(1);
                return;
            }
        } else if (FakeBase.inside(front)) {
            Block fluid = stack.is(Items.WATER_BUCKET) ? Blocks.WATER
                    : stack.is(Items.LAVA_BUCKET) ? Blocks.LAVA : null;
            if (fluid != null && there.canBeReplaced()) {
                FakeBase.set(front, fluid.defaultBlockState());
                own.setItem(slot, new ItemStack(Items.BUCKET));
                return;
            }
            if (stack.is(Items.BUCKET) && stack.getCount() == 1 && there.getFluidState().isSource()
                    && (there.is(Blocks.WATER) || there.is(Blocks.LAVA))) {
                own.setItem(slot, new ItemStack(there.is(Blocks.WATER) ? Items.WATER_BUCKET : Items.LAVA_BUCKET));
                FakeBase.set(front, Blocks.AIR.defaultBlockState());
                return;
            }
            if (stack.is(Items.TNT) && there.canBeReplaced()) {
                Explosions.prime(level, front, 80);
                stack.shrink(1);
                return;
            }
            if (stack.is(Items.FLINT_AND_STEEL) && there.is(Blocks.TNT)) {
                Explosions.prime(level, front, 80);
                return;
            }
        }
        Drops.eject(level, p, facing, stack.copyWithCount(1));
        stack.shrink(1);
    }
}

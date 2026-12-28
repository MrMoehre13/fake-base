package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.BlockHitResult;

import java.util.*;

/** Werkzeuge, Pflanzen, Ackerboden und Komposter. */
final class Farming {
    private static final Set<BlockPos> plants = new HashSet<>();
    private static final Set<BlockPos> touched = new HashSet<>();

    static void track(BlockPos pos, BlockState s) {
        Block b = s.getBlock();
        if (b instanceof CropBlock || b instanceof StemBlock || b instanceof NetherWartBlock || b instanceof CocoaBlock
                || b instanceof SweetBerryBushBlock || b instanceof SugarCaneBlock || b instanceof CactusBlock
                || b instanceof FarmBlock) plants.add(pos.immutable());
        else plants.remove(pos);
        touched.add(pos.immutable());
    }

    static void clear() {
        plants.clear();
        touched.clear();
    }

    // ---------- Rechtsklick ----------

    static boolean use(ClientLevel level, LocalPlayer p, InteractionHand hand, BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        BlockState s = level.getBlockState(pos);
        ItemStack stack = p.getItemInHand(hand);
        String id = id(s.getBlock());
        boolean airAbove = level.getBlockState(pos.above()).isAir() && hit.getDirection() != Direction.DOWN;

        if (stack.is(ItemTags.HOES) && airAbove) {
            Block to = s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.DIRT_PATH) ? Blocks.FARMLAND
                    : s.is(Blocks.COARSE_DIRT) || s.is(Blocks.ROOTED_DIRT) ? Blocks.DIRT : null;
            if (to == null) return false;
            if (s.is(Blocks.ROOTED_DIRT)) Drops.spawn(level, pos.above(), new ItemStack(Items.HANGING_ROOTS));
            return change(level, p, stack, pos, to.defaultBlockState(), "item.hoe.till", true);
        }
        if (stack.is(ItemTags.SHOVELS)) {
            if (s.getBlock() instanceof CampfireBlock && s.getValue(BlockStateProperties.LIT))
                return change(level, p, stack, pos, s.setValue(BlockStateProperties.LIT, false),
                        "block.fire.extinguish", true);
            if (airAbove && (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT)
                    || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.ROOTED_DIRT)))
                return change(level, p, stack, pos, Blocks.DIRT_PATH.defaultBlockState(), "item.shovel.flatten", true);
            return false;
        }
        if (stack.is(ItemTags.AXES)) {
            if (id.startsWith("waxed_"))
                return swap(level, p, stack, pos, s, id.substring(6), "item.axe.wax_off", true);
            if (id.contains("copper")) {
                String older = id.startsWith("oxidized_") ? "weathered_" + id.substring(9)
                        : id.startsWith("weathered_") ? "exposed_" + id.substring(10)
                        : id.startsWith("exposed_") ? id.substring(8) : null;
                if (older != null) {
                    if (older.equals("copper")) older = "copper_block";
                    return swap(level, p, stack, pos, s, older, "item.axe.scrape", true);
                }
            }
            if (!id.startsWith("stripped_") && (id.endsWith("_log") || id.endsWith("_wood") || id.endsWith("_stem")
                    && !id.contains("mushroom") && !id.contains("melon") && !id.contains("pumpkin")
                    || id.endsWith("_hyphae") || id.equals("bamboo_block")))
                return swap(level, p, stack, pos, s, "stripped_" + id, "item.axe.strip", true);
            return false;
        }
        if (stack.is(Items.HONEYCOMB) && id.contains("copper") && !id.startsWith("waxed_")) {
            String waxed = "waxed_" + id;
            if (!swap(level, p, stack, pos, s, waxed, "item.honeycomb.wax_on", false)) return false;
            if (!p.isCreative()) stack.shrink(1);
            return true;
        }
        if (stack.is(Items.SHEARS) && s.is(Blocks.PUMPKIN)) {
            Direction face = hit.getDirection().getAxis().isHorizontal() ? hit.getDirection() : p.getDirection().getOpposite();
            Drops.spawn(level, pos.relative(face), new ItemStack(Items.PUMPKIN_SEEDS, 4));
            return change(level, p, stack, pos, Blocks.CARVED_PUMPKIN.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, face), "block.pumpkin.carve", true);
        }
        if (stack.is(Items.BONE_MEAL) && boneMeal(level, pos, s)) {
            level.levelEvent(1505, pos, 15); // grüne Partikel und Geräusch
            if (!p.isCreative()) stack.shrink(1);
            return true;
        }
        if (s.getBlock() instanceof ComposterBlock) return compost(level, p, stack, pos, s);
        IntegerProperty age = age(s);
        if (s.getBlock() instanceof SweetBerryBushBlock && age != null && s.getValue(age) > 1
                && !stack.is(Items.BONE_MEAL)) {
            Drops.spawn(level, pos, new ItemStack(Items.SWEET_BERRIES, s.getValue(age) == 3 ? 3 : 2));
            FakeBase.set(pos, s.setValue(age, 1));
            Sounds.block(level, pos, "block.sweet_berry_bush.pick_berries", 1, 1);
            return true;
        }
        return false;
    }

    private static String id(Block b) {
        return BuiltInRegistries.BLOCK.getKey(b).getPath();
    }

    private static boolean swap(ClientLevel level, LocalPlayer p, ItemStack stack, BlockPos pos, BlockState s,
            String name, String sound, boolean wear) {
        Block to = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", name));
        if (to == Blocks.AIR) return false;
        return change(level, p, stack, pos, to.withPropertiesOf(s), sound, wear);
    }

    private static boolean change(ClientLevel level, LocalPlayer p, ItemStack stack, BlockPos pos, BlockState to,
            String sound, boolean wear) {
        FakeBase.set(pos, to);
        Sounds.block(level, pos, sound, 1, 1);
        if (wear) damage(level, p, stack);
        return true;
    }

    /** Haltbarkeit mit Verzauberung "Haltbarkeit". */
    static void damage(ClientLevel level, LocalPlayer p, ItemStack stack) {
        if (p.isCreative() || !stack.isDamageableItem()) return;
        var enchantments = stack.getEnchantments();
        for (var e : enchantments.keySet())
            if (e.getRegisteredName().equals("minecraft:unbreaking")
                    && level.getRandom().nextInt(enchantments.getLevel(e) + 1) > 0) return;
        stack.setDamageValue(stack.getDamageValue() + 1);
        if (stack.getDamageValue() >= stack.getMaxDamage()) {
            stack.shrink(1);
            Sounds.play(level, p.position(), "entity.item.break", 1, 1);
        }
    }

    private static boolean compost(ClientLevel level, LocalPlayer p, ItemStack stack, BlockPos pos, BlockState s) {
        int fill = s.getValue(BlockStateProperties.LEVEL_COMPOSTER);
        if (fill == 8) {
            Drops.spawn(level, pos.above(), new ItemStack(Items.BONE_MEAL));
            FakeBase.set(pos, s.setValue(BlockStateProperties.LEVEL_COMPOSTER, 0));
            Sounds.block(level, pos, "block.composter.empty", 1, 1);
            return true;
        }
        float chance = ComposterBlock.COMPOSTABLES.getFloat(stack.getItem());
        if (stack.isEmpty() || chance <= 0 || fill > 6) return false;
        boolean rises = fill == 0 || level.getRandom().nextFloat() < chance;
        if (rises) FakeBase.set(pos, s.setValue(BlockStateProperties.LEVEL_COMPOSTER, fill + 1));
        Sounds.block(level, pos, rises ? "block.composter.fill_success" : "block.composter.fill", 1, 1);
        if (rises && fill + 1 == 7) FakeBase.set(pos, s.setValue(BlockStateProperties.LEVEL_COMPOSTER, 8));
        if (!p.isCreative()) stack.shrink(1);
        return true;
    }

    // ---------- Wachstum ----------

    private static IntegerProperty age(BlockState s) {
        for (Property<?> property : s.getProperties())
            if (property instanceof IntegerProperty i && i.getName().equals("age")) return i;
        return null;
    }

    private static int max(IntegerProperty property) {
        return Collections.max(property.getPossibleValues());
    }

    private static boolean boneMeal(ClientLevel level, BlockPos pos, BlockState s) {
        var random = level.getRandom();
        if (s.getBlock() instanceof CropBlock || s.getBlock() instanceof StemBlock
                || s.getBlock() instanceof SweetBerryBushBlock || s.getBlock() instanceof CocoaBlock) {
            IntegerProperty age = age(s);
            if (age == null || s.getValue(age) >= max(age)) return false;
            int step = max(age) > 3 ? 2 + random.nextInt(4) : 1;
            FakeBase.set(pos, s.setValue(age, Math.min(max(age), s.getValue(age) + step)));
            return true;
        }
        if (s.is(Blocks.GRASS_BLOCK)) {
            for (int i = 0; i < 24; i++) {
                BlockPos at = pos.offset(random.nextInt(7) - 3, 1, random.nextInt(7) - 3);
                if (!FakeBase.inside(at) || !level.getBlockState(at).isAir()
                        || !level.getBlockState(at.below()).is(Blocks.GRASS_BLOCK)) continue;
                FakeBase.set(at, (random.nextInt(8) > 0 ? Blocks.SHORT_GRASS
                        : random.nextBoolean() ? Blocks.DANDELION : Blocks.POPPY).defaultBlockState());
            }
            return true;
        }
        if (s.getBlock() instanceof SaplingBlock) {
            if (random.nextFloat() < 0.45f) tree(level, pos, id(s.getBlock()).replace("_sapling", ""));
            return true;
        }
        return false;
    }

    /** Vereinfachter Baum: die echte Baum-Erzeugung gibt es nur auf dem Server. */
    private static void tree(ClientLevel level, BlockPos pos, String kind) {
        Block log = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", kind + "_log"));
        Block leaves = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", kind + "_leaves"));
        if (log == Blocks.AIR || leaves == Blocks.AIR) return;
        int height = 4 + level.getRandom().nextInt(3);
        for (int i = 1; i <= height; i++)
            if (!FakeBase.inside(pos.above(i)) || !level.getBlockState(pos.above(i)).isAir()) return;
        BlockState leaf = leaves.defaultBlockState().setValue(BlockStateProperties.PERSISTENT, true);
        for (int y = height - 3; y <= height; y++) {
            int r = y >= height - 1 ? 1 : 2;
            for (int x = -r; x <= r; x++)
                for (int z = -r; z <= r; z++) {
                    BlockPos at = pos.offset(x, y, z);
                    if (Math.abs(x) == r && Math.abs(z) == r && (y == height || level.getRandom().nextBoolean())) continue;
                    if (FakeBase.inside(at) && level.getBlockState(at).isAir()) FakeBase.set(at, leaf);
                }
        }
        for (int i = 0; i < height; i++) FakeBase.set(pos.above(i), log.defaultBlockState());
    }

    static void tick(ClientLevel level, boolean building) {
        if (building) { touched.clear(); return; }
        // Pflanzen ohne Halt fallen ab
        if (!touched.isEmpty()) {
            List<BlockPos> changed = new ArrayList<>(touched);
            touched.clear();
            for (BlockPos c : changed) {
                BlockPos up = c.above();
                if (!plants.contains(up)) continue;
                BlockState s = level.getBlockState(up);
                boolean crop = s.getBlock() instanceof CropBlock || s.getBlock() instanceof StemBlock;
                if (crop ? level.getBlockState(c).is(Blocks.FARMLAND)
                        : s.getBlock() instanceof FarmBlock || s.canSurvive(level, up)) continue;
                if (!harvest(level, up, s)) Drops.spawn(level, up, Drops.loot(s));
                FakeBase.set(up, Blocks.AIR.defaultBlockState());
            }
        }
        var random = level.getRandom();
        for (BlockPos p : new ArrayList<>(plants)) {
            boolean farmland = level.getBlockState(p).getBlock() instanceof FarmBlock;
            // wie Vanillas Zufallsticks: im Schnitt etwa alle 68 Sekunden, Ackerboden hier schneller
            if (random.nextInt(farmland ? 200 : 1365) != 0) continue;
            grow(level, p, level.getBlockState(p));
        }
    }

    private static void grow(ClientLevel level, BlockPos p, BlockState s) {
        var random = level.getRandom();
        if (s.getBlock() instanceof FarmBlock) {
            int moisture = s.getValue(BlockStateProperties.MOISTURE), next = wet(level, p) ? 7 : Math.max(0, moisture - 1);
            if (next != moisture) FakeBase.set(p, s.setValue(BlockStateProperties.MOISTURE, next));
            else if (moisture == 0 && next == 0 && !plants.contains(p.above()))
                FakeBase.set(p, Blocks.DIRT.defaultBlockState());
            return;
        }
        IntegerProperty age = age(s);
        if (age == null) return;
        int now = s.getValue(age);
        if (s.getBlock() instanceof SugarCaneBlock || s.getBlock() instanceof CactusBlock) {
            int height = 1;
            while (level.getBlockState(p.below(height)).is(s.getBlock())) height++;
            if (height >= 3 || !level.getBlockState(p.above()).isAir() || !FakeBase.inside(p.above())) return;
            if (now < 15) FakeBase.set(p, s.setValue(age, now + 1));
            else {
                FakeBase.set(p, s.setValue(age, 0));
                FakeBase.set(p.above(), s.getBlock().defaultBlockState());
            }
            return;
        }
        BlockState soil = level.getBlockState(p.below());
        boolean moist = soil.getBlock() instanceof FarmBlock && soil.getValue(BlockStateProperties.MOISTURE) > 0;
        if (random.nextInt(moist ? 3 : 7) != 0) return;
        if (now < max(age)) FakeBase.set(p, s.setValue(age, now + 1));
        else if (s.getBlock() instanceof StemBlock) fruit(level, p, s.is(Blocks.MELON_STEM) ? Blocks.MELON : Blocks.PUMPKIN);
    }

    private static void fruit(ClientLevel level, BlockPos stem, Block fruit) {
        for (Direction d : Direction.Plane.HORIZONTAL)
            if (level.getBlockState(stem.relative(d)).is(fruit)) return; // schon eine Frucht da
        Direction d = Direction.Plane.HORIZONTAL.getRandomDirection(level.getRandom());
        BlockPos at = stem.relative(d);
        BlockState soil = level.getBlockState(at.below());
        if (FakeBase.inside(at) && level.getBlockState(at).isAir()
                && (soil.is(Blocks.DIRT) || soil.is(Blocks.GRASS_BLOCK) || soil.getBlock() instanceof FarmBlock))
            FakeBase.set(at, fruit.defaultBlockState());
    }

    private static boolean wet(ClientLevel level, BlockPos p) {
        for (BlockPos at : BlockPos.betweenClosed(p.offset(-4, 0, -4), p.offset(4, 1, 4)))
            if (level.getFluidState(at).is(FluidTags.WATER)) return true;
        return false;
    }

    /** Auf den Acker springen macht ihn wieder zu Erde. */
    static void trample(ClientLevel level, LocalPlayer p) {
        BlockPos pos = BlockPos.containing(p.getX(), p.getY() - 0.1, p.getZ());
        if (level.getBlockState(pos).getBlock() instanceof FarmBlock && FakeBase.inside(pos))
            FakeBase.set(pos, Blocks.DIRT.defaultBlockState());
    }

    // ---------- Ernte ----------

    /** Beute von Pflanzen; false = normale Block-Beute verwenden. */
    static boolean harvest(ClientLevel level, BlockPos pos, BlockState s) {
        var random = level.getRandom();
        IntegerProperty age = age(s);
        boolean ripe = age != null && s.getValue(age) == max(age);
        if (s.is(Blocks.WHEAT)) {
            if (ripe) drop(level, pos, Items.WHEAT, 1);
            drop(level, pos, Items.WHEAT_SEEDS, ripe ? 1 + random.nextInt(3) : 1);
        } else if (s.is(Blocks.BEETROOTS)) {
            if (ripe) drop(level, pos, Items.BEETROOT, 1);
            drop(level, pos, Items.BEETROOT_SEEDS, ripe ? 1 + random.nextInt(3) : 1);
        } else if (s.is(Blocks.CARROTS)) drop(level, pos, Items.CARROT, ripe ? 2 + random.nextInt(4) : 1);
        else if (s.is(Blocks.POTATOES)) drop(level, pos, Items.POTATO, ripe ? 2 + random.nextInt(4) : 1);
        else if (s.is(Blocks.NETHER_WART)) drop(level, pos, Items.NETHER_WART, ripe ? 2 + random.nextInt(3) : 1);
        else if (s.is(Blocks.MELON)) drop(level, pos, Items.MELON_SLICE, 3 + random.nextInt(5));
        else if (s.is(Blocks.SHORT_GRASS) || s.is(Blocks.TALL_GRASS)) {
            if (random.nextInt(8) == 0) drop(level, pos, Items.WHEAT_SEEDS, 1);
        } else return false;
        return true;
    }

    private static void drop(ClientLevel level, BlockPos pos, net.minecraft.world.item.Item item, int count) {
        Drops.spawn(level, pos, new ItemStack(item, count));
    }
}

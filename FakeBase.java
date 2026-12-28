package dev.fakebase;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.inventory.BlastFurnaceMenu;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen;
import net.minecraft.world.level.GameType;
import net.minecraft.world.inventory.CrafterMenu;
import net.minecraft.client.gui.screens.inventory.CrafterScreen;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.client.gui.screens.inventory.GrindstoneScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.client.gui.screens.inventory.LoomScreen;
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen;
import net.minecraft.client.gui.screens.inventory.BlastFurnaceScreen;
import net.minecraft.client.gui.screens.inventory.SmokerScreen;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.FurnaceScreen;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.DispenserScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.client.gui.screens.inventory.HopperScreen;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.entity.SignBlockEntity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class FakeBase implements ClientModInitializer {
    public static boolean active;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("fake_base.txt");
    private static final Map<BlockPos, BlockState> originals = new HashMap<>();
    private static BlockPos pos1, pos2;
    private static ClientLevel level;
    private static Vec3 realPos;
    private static float realYaw, realPitch;
    private static GameType realMode;
    private static AABB bounds;
    private static KeyMapping toggleKey, inventoryKey, pos1Key, pos2Key, saveKey;
    private static final Map<BlockPos, CompoundTag> data = new HashMap<>(); // Schildtexte usw.
    private static final Map<BlockPos, CompoundTag> originalData = new HashMap<>();
    private static List<CompoundTag> entities = new ArrayList<>();
    private static BlockPos entityOrigin;
    private static int breakDelay, useDelay;
    private static BlockPos mining;
    private static final ArrayDeque<Map.Entry<BlockPos, BlockState>> pending = new ArrayDeque<>();
    private static final List<EndCrystal> crystals = new ArrayList<>();
    private static int perTick, nextId = -1000, total;
    private static float progress;
    private static long lastMine;
    private static boolean mayFly, flying;
    private static int xpLevel;
    static final Map<BlockPos, SimpleContainer> chests = new HashMap<>();
    private static String schematic; // null = eigene gespeicherte Basis

    @Override
    public void onInitializeClient() {
        Glass.register();
        toggleKey = key("Fake Base: an/aus", GLFW.GLFW_KEY_K);
        inventoryKey = key("Fake Base: Inventar speichern", GLFW.GLFW_KEY_SEMICOLON);
        pos1Key = key("Fake Base: Ecke 1", GLFW.GLFW_KEY_UNKNOWN);
        pos2Key = key("Fake Base: Ecke 2", GLFW.GLFW_KEY_UNKNOWN);
        saveKey = key("Fake Base: Basis speichern", GLFW.GLFW_KEY_UNKNOWN);
        ClientCommandRegistrationCallback.EVENT.register((d, a) -> d.register(literal("fakebase")
                .then(literal("pos1").executes(c -> { corner(Minecraft.getInstance(), true); return 1; }))
                .then(literal("pos2").executes(c -> { corner(Minecraft.getInstance(), false); return 1; }))
                .then(literal("save").executes(c -> { save(Minecraft.getInstance()); return 1; }))
                .then(literal("load").then(argument("name", StringArgumentType.greedyString()).executes(c -> {
                    String name = StringArgumentType.getString(c, "name");
                    try {
                        Schematics.find(name);
                        schematic = name;
                        say("Ausgewählt: " + name + " (K zum Einschalten)");
                    } catch (Exception e) { say(e.getMessage()); }
                    return 1;
                })))
                .then(literal("on").executes(c -> { enable(Minecraft.getInstance()); return 1; }))
                .then(literal("off").executes(c -> { disable(Minecraft.getInstance(), "Befehl"); return 1; }))));

        // Interaktionen nur lokal simulieren; FAIL verhindert, dass etwas gesendet wird
        AttackBlockCallback.EVENT.register((p, w, h, pos, dir) -> {
            if (!active || !w.isClientSide()) return InteractionResult.PASS;
            if (breakDelay > 0 || !inside(pos) || level.getBlockState(pos).isAir()) return InteractionResult.FAIL;
            long now = level.getGameTime();
            if (pos.equals(mining) && now == lastMine) return InteractionResult.FAIL;
            if (!pos.equals(mining) || now - lastMine > 1) { stopMining(); mining = pos.immutable(); progress = 0; }
            lastMine = now;
            progress += p.isCreative() ? 1 : level.getBlockState(pos).getDestroyProgress(p, level, pos);
            if (now % 4 == 0) Sounds.hit(level, pos, level.getBlockState(pos));
            p.swing(h);
            level.destroyBlockProgress(p.getId(), pos, Math.min(9, (int) (progress * 10)));
            if (progress >= 1) {
                stopMining();
                breakDelay = 5;
                BlockState old = level.getBlockState(pos);
                level.levelEvent(2001, pos, Block.getId(old)); // Splitter und Abbaugeräusch
                SimpleContainer box = chests.remove(pos);
                boolean shulker = old.getBlock() instanceof ShulkerBoxBlock;
                if (box != null && !shulker)
                    for (int i = 0; i < box.getContainerSize(); i++) Drops.spawn(level, pos, box.getItem(i));
                if (shulker && (!p.isCreative() || box != null && !box.isEmpty()))
                    Drops.spawn(level, pos, Drops.shulker(old, box));
                else if (!shulker && !p.isCreative() && !Farming.harvest(level, pos, old) && p.hasCorrectToolForDrops(old))
                    Drops.spawn(level, pos, p.getMainHandItem().is(Items.SHEARS) && old.is(BlockTags.LEAVES)
                            ? new ItemStack(old.getBlock().asItem()) : Drops.loot(old));
                if (old.getDestroySpeed(level, pos) > 0 && p.getMainHandItem().has(DataComponents.TOOL))
                    Farming.damage(level, (LocalPlayer) p, p.getMainHandItem());
                Survival.exhaust(0.005f);
                set(pos, Blocks.AIR.defaultBlockState());
                Redstone.vibrate(level, pos);
                // zweite Hälfte von Türen und hohen Pflanzen mit entfernen
                for (BlockPos other : new BlockPos[]{pos.above(), pos.below()}) {
                    if (old.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && level.getBlockState(other).is(old.getBlock()))
                        set(other, Blocks.AIR.defaultBlockState());
                }
            }
            return InteractionResult.FAIL;
        });
        UseBlockCallback.EVENT.register((p, w, hand, hit) -> {
            if (!active || !w.isClientSide()) return InteractionResult.PASS;
            BlockPos clicked = hit.getBlockPos();
            BlockState state = level.getBlockState(clicked);
            ItemStack stack = p.getItemInHand(hand);
            boolean fixedShut = state.getBlock() instanceof BarrelBlock || state.is(Blocks.IRON_DOOR) || state.is(Blocks.IRON_TRAPDOOR);
            Property<?> toggle = state.hasProperty(BlockStateProperties.OPEN) && !fixedShut ? BlockStateProperties.OPEN
                    : state.getBlock() instanceof LeverBlock ? BlockStateProperties.POWERED : null;
            if (!p.isShiftKeyDown() && inside(clicked) && Decor.block(level, (LocalPlayer) p, hand, hit)) {
                p.swing(hand);
            } else if (inside(clicked) && Farming.use(level, (LocalPlayer) p, hand, hit)) {
                p.swing(hand);
            } else if (inside(clicked) && state.is(Blocks.TNT)
                    && (stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE))) {
                Explosions.prime(level, clicked.immutable(), 80);
                if (!p.isCreative() && stack.is(Items.FIRE_CHARGE)) stack.shrink(1);
                p.swing(hand);
            } else if (!p.isShiftKeyDown() && inside(clicked) && Redstone.use(level, clicked, state)) {
                p.swing(hand);
            } else if (!p.isShiftKeyDown() && toggle != null && inside(clicked)) {
                BlockState next = state.cycle(toggle);
                set(clicked, next);
                if (state.getBlock() instanceof LeverBlock) Redstone.click(level, clicked, 0.6f);
                else Sounds.door(level, clicked, next, next.getValue(BlockStateProperties.OPEN));
                if (next.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                    BlockPos other = next.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                            ? clicked.above() : clicked.below();
                    BlockState o = level.getBlockState(other);
                    if (o.is(next.getBlock())) set(other, o.cycle(toggle));
                }
            } else if (stack.is(Items.END_CRYSTAL) && inside(clicked) && (state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK))
                    && level.getBlockState(clicked.above()).isAir()) {
                EndCrystal crystal = new EndCrystal(level, clicked.getX() + 0.5, clicked.getY() + 1, clicked.getZ() + 0.5);
                crystal.setShowBottom(false);
                crystal.setId(nextId--);
                level.addEntity(crystal);
                crystals.add(crystal);
                if (!p.isCreative()) stack.shrink(1);
                return InteractionResult.FAIL;
            } else if (!p.isShiftKeyDown() && inside(clicked) && openGui(p, clicked, state)) {
                return InteractionResult.FAIL;
            } else if (Decor.place(level, (LocalPlayer) p, hand, hit)) {
                p.swing(hand);
            } else if (useItem((LocalPlayer) p, hand)) {
                return InteractionResult.FAIL;
            } else if (stack.getItem() instanceof BlockItem item) {
                BlockPlaceContext ctx = new BlockPlaceContext(p, hand, stack, hit);
                BlockPos at = ctx.getClickedPos();
                BlockState placed = item.getBlock().getStateForPlacement(ctx);
                Direction face = hit.getDirection();
                Block wall = stack.is(Items.TORCH) ? Blocks.WALL_TORCH
                        : stack.is(Items.SOUL_TORCH) ? Blocks.SOUL_WALL_TORCH
                        : stack.is(Items.REDSTONE_TORCH) ? Blocks.REDSTONE_WALL_TORCH : null;
                if (wall != null && face.getAxis().isHorizontal())
                    placed = wall.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, face);
                // Wandschilder und Wandbanner sind eigene Blöcke
                var key = BuiltInRegistries.BLOCK.getKey(item.getBlock()).getPath();
                if (face.getAxis().isHorizontal() && (key.endsWith("_sign") || key.endsWith("_banner"))) {
                    String other = key.endsWith("_hanging_sign") ? key.replace("_hanging_sign", "_wall_hanging_sign")
                            : key.endsWith("_sign") ? key.replace("_sign", "_wall_sign")
                            : key.replace("_banner", "_wall_banner");
                    placed = BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath("minecraft", other))
                            .defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, face);
                }
                if (placed != null && ctx.canPlace() && inside(at) && placed.canSurvive(level, at)
                        && level.isUnobstructed(placed, at, CollisionContext.empty())) {
                    set(at, Block.updateFromNeighbourShapes(placed, level, at));
                    for (Direction d : Direction.values())
                        originals.putIfAbsent(at.relative(d), level.getBlockState(at.relative(d)));
                    item.getBlock().setPlacedBy(level, at, placed, p, stack);
                    Redstone.vibrate(level, at);
                    if (Drops.isShulker(stack)) Drops.unpack(stack, container(at, 27));
                    for (Direction d : Direction.values())
                        Redstone.track(at.relative(d), level.getBlockState(at.relative(d)));
                    Sounds.place(level, at, placed);
                    if (level.getBlockEntity(at) instanceof SignBlockEntity sign) p.openTextEdit(sign, true);
                    if (!p.isCreative()) stack.shrink(1);
                    p.swing(hand);
                }
            } else if (hand == InteractionHand.MAIN_HAND) useItem((LocalPlayer) p, InteractionHand.OFF_HAND);
            return InteractionResult.FAIL;
        });
        UseItemCallback.EVENT.register((p, w, h) -> {
            if (active && w.isClientSide() && !useItem((LocalPlayer) p, h) && h == InteractionHand.MAIN_HAND)
                useItem((LocalPlayer) p, InteractionHand.OFF_HAND);
            return block(w.isClientSide());
        });
        AttackEntityCallback.EVENT.register((p, w, h, e, hit) -> {
            if (active && w.isClientSide()) Decor.attack(level, e);
            if (active && w.isClientSide() && crystals.remove(e)) {
                level.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
                Explosions.explode(level, (LocalPlayer) p, e.position(), 6);
            }
            return block(w.isClientSide());
        });
        UseEntityCallback.EVENT.register((p, w, h, e, hit) -> {
            if (active && w.isClientSide()) Decor.use(level, (LocalPlayer) p, h, e);
            return block(w.isClientSide());
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> reset());
        ClientTickEvents.END_CLIENT_TICK.register(FakeBase::tick);
    }

    private static InteractionResult block(boolean client) {
        return active && client ? InteractionResult.FAIL : InteractionResult.PASS;
    }

    private static boolean openGui(Player p, BlockPos pos, BlockState state) {
        Inventory inv = p.getInventory();
        Block block = state.getBlock();
        Component title = block.getName();
        Minecraft mc = Minecraft.getInstance();
        if (block instanceof ShulkerBoxBlock) {
            Container box = container(pos, 27);
            Anim.open(level, pos, state);
            ShulkerBoxMenu menu = new ShulkerBoxMenu(0, inv, box);
            p.containerMenu = menu;
            mc.setScreen(new ShulkerBoxScreen(menu, inv, title));
        } else if (block instanceof ChestBlock || block instanceof BarrelBlock) {
            Container box = container(pos, 27);
            boolean twice = block instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE;
            if (twice) {
                Container other = container(pos.relative(ChestBlock.getConnectedDirection(state)), 27);
                box = state.getValue(ChestBlock.TYPE) == ChestType.RIGHT
                        ? new CompoundContainer(box, other) : new CompoundContainer(other, box);
            }
            Anim.open(level, pos, state);
            ChestMenu menu = twice ? ChestMenu.sixRows(0, inv, box) : ChestMenu.threeRows(0, inv, box);
            p.containerMenu = menu;
            mc.setScreen(new ContainerScreen(menu, inv, title));
        } else if (state.is(Blocks.CRAFTING_TABLE)) {
            CraftingMenu menu = new FakeMenus.Crafting(inv);
            p.containerMenu = menu;
            mc.setScreen(new CraftingScreen(menu, inv, title));
        } else if (block instanceof AbstractFurnaceBlock) {
            if (state.is(Blocks.BLAST_FURNACE)) {
                BlastFurnaceMenu menu = new BlastFurnaceMenu(0, inv);
                Machines.open(pos, menu);
                p.containerMenu = menu;
                mc.setScreen(new BlastFurnaceScreen(menu, inv, title));
            } else if (state.is(Blocks.SMOKER)) {
                SmokerMenu menu = new SmokerMenu(0, inv);
                Machines.open(pos, menu);
                p.containerMenu = menu;
                mc.setScreen(new SmokerScreen(menu, inv, title));
            } else {
                FurnaceMenu menu = new FurnaceMenu(0, inv);
                Machines.open(pos, menu);
                p.containerMenu = menu;
                mc.setScreen(new FurnaceScreen(menu, inv, title));
            }
        } else if (state.is(Blocks.HOPPER)) {
            HopperMenu menu = new HopperMenu(0, inv, container(pos, 5));
            p.containerMenu = menu;
            mc.setScreen(new HopperScreen(menu, inv, title));
        } else if (state.is(Blocks.DISPENSER) || state.is(Blocks.DROPPER)) {
            DispenserMenu menu = new DispenserMenu(0, inv, container(pos, 9));
            p.containerMenu = menu;
            mc.setScreen(new DispenserScreen(menu, inv, title));
        } else if (state.is(Blocks.ANVIL) || state.is(Blocks.CHIPPED_ANVIL) || state.is(Blocks.DAMAGED_ANVIL)) {
            AnvilMenu menu = new FakeMenus.Anvil(inv);
            p.containerMenu = menu;
            mc.setScreen(new AnvilScreen(menu, inv, title));
        } else if (state.is(Blocks.ENCHANTING_TABLE)) {
            EnchantmentMenu menu = new FakeMenus.Enchanting(inv, pos);
            p.containerMenu = menu;
            mc.setScreen(new EnchantmentScreen(menu, inv, title));
        } else if (state.is(Blocks.CRAFTER)) {
            CrafterMenu menu = new CrafterMenu(0, inv);
            Machines.open(pos, menu);
            p.containerMenu = menu;
            mc.setScreen(new CrafterScreen(menu, inv, title));
        } else if (state.is(Blocks.BREWING_STAND)) {
            BrewingStandMenu menu = new BrewingStandMenu(0, inv);
            Machines.open(pos, menu);
            p.containerMenu = menu;
            mc.setScreen(new BrewingStandScreen(menu, inv, title));
        } else if (state.is(Blocks.GRINDSTONE)) {
            GrindstoneMenu menu = new FakeMenus.Grindstone(inv);
            p.containerMenu = menu;
            mc.setScreen(new GrindstoneScreen(menu, inv, title));
        } else if (state.is(Blocks.SMITHING_TABLE)) {
            SmithingMenu menu = new FakeMenus.Smithing(inv);
            p.containerMenu = menu;
            mc.setScreen(new SmithingScreen(menu, inv, title));
        } else if (state.is(Blocks.STONECUTTER)) {
            StonecutterMenu menu = new FakeMenus.Stonecutter(inv);
            p.containerMenu = menu;
            mc.setScreen(new StonecutterScreen(menu, inv, title));
        } else if (state.is(Blocks.LOOM)) {
            LoomMenu menu = new FakeMenus.Loom(inv);
            p.containerMenu = menu;
            mc.setScreen(new LoomScreen(menu, inv, title));
        } else if (state.is(Blocks.CARTOGRAPHY_TABLE)) {
            CartographyTableMenu menu = new FakeMenus.Cartography(inv);
            p.containerMenu = menu;
            mc.setScreen(new CartographyTableScreen(menu, inv, title));
        } else return false;
        return true;
    }

    static SimpleContainer container(BlockPos pos, int size) {
        return chests.computeIfAbsent(pos.immutable(), k -> new SimpleContainer(size));
    }

    /** Anteil der schon aufgebauten Blöcke, 1 = fertig. */
    static float buildProgress() {
        return total == 0 ? 1 : 1 - (float) pending.size() / total;
    }

    private static void stopMining() {
        if (mining != null && level != null && Minecraft.getInstance().player != null)
            level.destroyBlockProgress(Minecraft.getInstance().player.getId(), mining, -1);
        mining = null;
    }

    /** Essen, Enderperlen und Eimer. Gibt true zurück, wenn das Item behandelt wurde. */
    private static boolean useItem(LocalPlayer p, InteractionHand hand) {
        ItemStack stack = p.getItemInHand(hand);
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food != null || stack.is(Items.POTION) || stack.is(Items.MILK_BUCKET)) {
            Survival.eat(p, hand);
            return true;
        }
        if (stack.is(Items.FIREWORK_ROCKET) && p.isFallFlying()) {
            if (useDelay == 0) {
                useDelay = 20;
                Projectiles.firework(level, p, stack, null);
                p.swing(hand);
                if (!p.isCreative()) stack.shrink(1);
            }
            return true;
        }
        if (stack.is(Items.FIREWORK_ROCKET)) { // Start von einem Block aus
            if (useDelay == 0 && p.pick(p.blockInteractionRange(), 1, false) instanceof BlockHitResult hit
                    && hit.getType() != HitResult.Type.MISS) {
                useDelay = 10;
                Vec3 side = Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i()).scale(0.15);
                Projectiles.firework(level, p, stack, hit.getLocation().add(side));
                p.swing(hand);
                if (!p.isCreative()) stack.shrink(1);
            }
            return true;
        }
        if (stack.has(DataComponents.KINETIC_WEAPON)) { // Speer: Sturmangriff bei gehaltener Taste
            p.startUsingItem(hand);
            Sounds.play(level, p.position(), "item.spear.use", 1, 1);
            return true;
        }
        if (Combat.use(level, p, hand)) return true;
        if (Armor.equip(p, hand)) return true;
        if (stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) {
            if (useDelay == 0) {
                useDelay = 10;
                Projectiles.potion(level, p, stack);
                p.swing(hand);
                if (!p.isCreative()) stack.shrink(1);
            }
            return true;
        }
        boolean pearl = stack.is(Items.ENDER_PEARL);
        if (pearl || stack.is(Items.WIND_CHARGE)) {
            if (useDelay == 0) {
                useDelay = 10;
                Projectiles.shoot(level, p, pearl);
                p.swing(hand);
                if (!p.isCreative()) stack.shrink(1);
            }
            return true;
        }
        boolean empty = stack.is(Items.BUCKET);
        Block fluid = stack.is(Items.WATER_BUCKET) ? Blocks.WATER : stack.is(Items.LAVA_BUCKET) ? Blocks.LAVA : null;
        if (!empty && fluid == null) return false;
        if (useDelay > 0) return true;
        if (!(p.pick(p.blockInteractionRange(), 1, empty) instanceof BlockHitResult hit)
                || hit.getType() == HitResult.Type.MISS) return true;
        BlockPos at = hit.getBlockPos(), next = at.relative(hit.getDirection());
        useDelay = 4;
        if (fluid != null) {
            if (inside(next) && level.getBlockState(next).canBeReplaced()) {
                BlockState there = level.getBlockState(next);
                set(next, fluid == Blocks.WATER && there.is(Blocks.LAVA) && there.getFluidState().isSource()
                        ? Blocks.OBSIDIAN.defaultBlockState() : fluid.defaultBlockState());
                Sounds.block(level, next, fluid == Blocks.LAVA ? "item.bucket.empty_lava" : "item.bucket.empty", 1, 1);
                if (!p.isCreative()) p.setItemInHand(hand, new ItemStack(Items.BUCKET));
            }
        } else if (inside(at)) {
            BlockState s = level.getBlockState(at);
            if ((s.is(Blocks.WATER) || s.is(Blocks.LAVA)) && s.getFluidState().isSource()) {
                Item full = s.is(Blocks.WATER) ? Items.WATER_BUCKET : Items.LAVA_BUCKET;
                set(at, Blocks.AIR.defaultBlockState());
                Sounds.block(level, at, s.is(Blocks.LAVA) ? "item.bucket.fill_lava" : "item.bucket.fill", 1, 1);
                if (!p.isCreative()) p.setItemInHand(hand, new ItemStack(full));
            }
        }
        return true;
    }

    /** Ein Pfeil zwischen from und to lässt einen eigenen Kristall explodieren. */
    static boolean shootCrystal(ClientLevel world, LocalPlayer p, Vec3 from, Vec3 to) {
        for (var crystal : crystals) {
            if (crystal.getBoundingBox().clip(from, to).isEmpty()) continue;
            crystals.remove(crystal);
            world.removeEntity(crystal.getId(), Entity.RemovalReason.DISCARDED);
            Explosions.explode(world, p, crystal.position(), 6);
            return true;
        }
        return false;
    }

    static int fakeId() {
        return nextId--;
    }

    /** Geschosse dürfen etwas über den Rand hinaus fliegen. */
    static boolean near(Vec3 p) {
        return bounds.inflate(16).contains(p);
    }

    static boolean inside(BlockPos p) {
        return bounds.contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
    }

    private static void build(BlockPos pos, BlockState state) {
        set(pos, state);
        CompoundTag tag = data.get(pos);
        if (tag != null) Decor.apply(level, pos, tag);
    }

    static void set(BlockPos pos, BlockState state) {
        BlockState old = level.getBlockState(pos);
        if (old.isAir() && state.isAir()) return; // große Schematics bestehen meist aus Luft
        if (!originals.containsKey(pos)) {
            originals.put(pos.immutable(), old);
            var be = level.getBlockEntity(pos);
            if (be != null) originalData.put(pos.immutable(), be.saveWithoutMetadata(level.registryAccess()));
        }
        level.setBlock(pos, state, 18);
        Redstone.track(pos, state);
        Physics.changed(pos);
        Machines.track(pos, state);
        Farming.track(pos, state);
    }

    private static void tick(Minecraft mc) {
        if (breakDelay > 0) breakDelay--;
        if (useDelay > 0) useDelay--;
        if (mining != null && level != null && level.getGameTime() - lastMine > 1) stopMining();
        while (pos1Key.consumeClick()) corner(mc, true);
        while (pos2Key.consumeClick()) corner(mc, false);
        while (saveKey.consumeClick()) if (mc.player != null) save(mc);
        while (inventoryKey.consumeClick()) if (mc.player != null) {
            if (active) say("Erst Fake Base ausschalten.");
            else try { FakeInventory.save(mc.player); say("Fake-Inventar gespeichert"); }
            catch (Exception e) { say("Fehler: " + e.getMessage()); }
        }
        while (toggleKey.consumeClick()) if (mc.player != null) {
            if (active) disable(mc, "Taste"); else enable(mc);
        }
        if (!active) return;
        if (mc.player != null && mc.level == level) Crafting.tick(mc);
        long stop = System.nanoTime() + 8_000_000; // höchstens 8 ms pro Tick, sonst ruckelt es
        for (int i = 0; i < perTick && !pending.isEmpty() && mc.level == level && System.nanoTime() < stop; i++) {
            var e = pending.poll();
            build(e.getKey(), e.getValue());
            if (i % Math.max(1, perTick / 8) == 0 && !e.getValue().isAir())
                level.addParticle(ParticleTypes.END_ROD, e.getKey().getX() + 0.5, e.getKey().getY() + 1,
                        e.getKey().getZ() + 0.5, 0, 0.05, 0);
        }
        if (mc.player == null || mc.level != level) { reset(); return; }
        if (pending.isEmpty() && entityOrigin != null) {
            Decor.spawn(level, entityOrigin, entities);
            entityOrigin = null;
        }
        inventory(mc);
        charge(mc);
        Anim.tick(mc, level);
        FakeMenus.tick(mc);
        Redstone.tick(level, mc.player, !pending.isEmpty());
        Physics.tick(level, !pending.isEmpty());
        Farming.tick(level, !pending.isEmpty());
        Explosions.tick(level, mc.player);
        Machines.tick(mc, level, !pending.isEmpty());
        Drops.tick(level, mc.player);
        Projectiles.tick(level, mc.player);
        Survival.tick(mc, level, mc.player);
        // Das Gleiten beendet sonst der Server, also hier selbst
        if (mc.player.isFallFlying() && (mc.player.onGround() || mc.player.isInWater() || mc.player.isInLava()
                || !mc.player.getItemBySlot(EquipmentSlot.CHEST).has(DataComponents.GLIDER)))
            mc.player.stopFallFlying();
        if (Survival.isDead()) disable(mc, "In der Simulation gestorben");
        else if (!bounds.contains(mc.player.position())) disable(mc, "Bereich verlassen");
    }

    // Format: Zeile 1 = Größe und Spielerposition, danach x y z Block-ID relativ zur Ecke
    private static void save(Minecraft mc) {
        if (active) { say("Erst Fake Base ausschalten."); return; }
        if (pos1 == null || pos2 == null) { say("Erst pos1 und pos2 setzen."); return; }
        BlockPos min = BlockPos.min(pos1, pos2), max = BlockPos.max(pos1, pos2);
        int sx = max.getX() - min.getX() + 1, sy = max.getY() - min.getY() + 1, sz = max.getZ() - min.getZ() + 1;
        Vec3 p = mc.player.position(); // Startpunkt: eigene Position, sonst die Mitte
        if (!new AABB(min.getX(), min.getY(), min.getZ(), max.getX() + 1, max.getY() + 1, max.getZ() + 1).contains(p))
            p = new Vec3(min.getX() + sx / 2.0, min.getY() + 1, min.getZ() + sz / 2.0);
        List<String> lines = new ArrayList<>();
        lines.add(sx + " " + sy + " " + sz + " " + (p.x - min.getX()) + " " + (p.y - min.getY()) + " " + (p.z - min.getZ()));
        for (BlockPos b : BlockPos.betweenClosed(min, max)) {
            lines.add((b.getX() - min.getX()) + " " + (b.getY() - min.getY()) + " " + (b.getZ() - min.getZ())
                    + " " + Block.getId(mc.level.getBlockState(b)));
        }
        try {
            Files.write(FILE, lines);
            int count = ChestStore.save(mc, min, max);
            Decor.save(mc, min, max);
            Crafting.export(mc);
            schematic = null;
            say("Gespeichert: " + sx + "x" + sy + "x" + sz + (sy == 1 ? " (nur 1 Block hoch!)" : "")
                    + (count < 0 ? ", Behälterinhalte nur im Singleplayer" : ", " + count + " Behälter"));
        }
        catch (Exception e) { say("Fehler: " + e.getMessage()); }
    }

    private static void enable(Minecraft mc) {
        if (active || mc.player == null) return;
        if (mc.player.isPassenger() || !mc.player.onGround()) { say("Nur zu Fuß und auf dem Boden."); return; }
        try {
            Schematics.Base base = schematic == null ? Schematics.saved(FILE) : Schematics.load(mc.level, schematic);
            if (schematic == null) Decor.loadSaved(base);
            Vec3 p = mc.player.position();
            Vec3 corner = p.subtract(base.spawn());
            BlockPos origin = BlockPos.containing(corner.x + 0.5, corner.y + 0.5, corner.z + 0.5);
            level = mc.level;
            realPos = p;
            realYaw = mc.player.getYRot();
            realPitch = mc.player.getXRot();
            bounds = new AABB(origin.getX(), origin.getY(), origin.getZ(),
                    origin.getX() + base.sx(), origin.getY() + base.sy() + 2, origin.getZ() + base.sz());
            active = true;
            mayFly = mc.player.getAbilities().mayfly;
            flying = mc.player.getAbilities().flying;
            // Im Abenteuermodus (geschützte Gebiete) lokal auf Überleben stellen, damit man abbauen kann
            realMode = mc.gameMode.getPlayerMode();
            if (realMode == GameType.ADVENTURE) mc.gameMode.setLocalMode(GameType.SURVIVAL);
            Survival.start(mc.player);
            FakeInventory.apply(mc.player);
            xpLevel = mc.player.experienceLevel;
            mc.player.experienceLevel = Math.max(xpLevel, 30); // Level zum Verzaubern und für den Amboss
            mc.player.getAbilities().mayfly = false;
            mc.player.getAbilities().flying = false;
            int floor = (int) Math.floor(base.spawn().y);
            pending.clear();
            data.clear();
            base.data().forEach((rel, tag) -> data.put(origin.offset(rel), tag));
            entities = base.entities();
            entityOrigin = origin;
            total = base.blocks().size();
            base.blocks().entrySet().stream()
                    .sorted(Comparator.comparingInt((Map.Entry<BlockPos, BlockState> e) -> e.getKey().getY()))
                    .forEach(e -> pending.add(Map.entry(origin.offset(e.getKey()), e.getValue())));
            // Boden sofort setzen, damit man nicht fällt; der Rest baut sich in ca. 3 Sekunden auf
            while (!pending.isEmpty() && pending.peek().getKey().getY() < origin.getY() + floor) {
                var e = pending.poll();
                build(e.getKey(), e.getValue());
            }
            perTick = Math.max(1, pending.size() / 60);
            if (schematic == null) ChestStore.load(mc, origin, chests);
            else {
                Schematics.fill(mc, origin, base, chests);
                if (Schematics.missing > 0) say(Schematics.missing + " unbekannte Blöcke wurden ausgelassen.");
            }
            Vec3 spawn = base.spawn().add(origin.getX(), origin.getY(), origin.getZ());
            mc.player.snapTo(spawn.x, spawn.y, spawn.z, realYaw, realPitch);
            Survival.reset(mc.player);
            Glass.show("Fake Base aktiv");
        } catch (Exception e) {
            disable(mc, "Fehler");
            say("Konnte Basis nicht laden: " + e.getMessage());
        }
    }

    public static void disable(Minecraft mc, String reason) {
        if (!active) return;
        if (mc.level == level && mc.player != null) {
            originals.forEach((pos, state) -> level.setBlock(pos, state, 18));
            originalData.forEach((pos, tag) -> Decor.apply(level, pos, tag));
            Decor.clear(level);
            mc.player.closeContainer();
            stopMining();
            pending.clear();
            crystals.forEach(c -> level.removeEntity(c.getId(), Entity.RemovalReason.DISCARDED));
            Explosions.clear(level);
            Drops.clear(level);
            mc.player.stopFallFlying(); // sonst gleitet man nach dem Ausschalten weiter
            FakeInventory.restore(mc.player);
            Projectiles.clear(level);
            Combat.clear(level);
            if (realMode != null) mc.gameMode.setLocalMode(realMode);
            Survival.stop(mc.player);
            mc.player.getAbilities().mayfly = mayFly;
            mc.player.getAbilities().flying = flying;
            mc.player.experienceLevel = xpLevel;
            mc.player.snapTo(realPos.x, realPos.y, realPos.z, realYaw, realPitch);
            mc.player.setDeltaMovement(Vec3.ZERO);
            total = 0;
            Glass.show("Fake Base deaktiviert");
            say("Grund: " + reason);
        }
        reset();
    }

    private static void reset() {
        active = false;
        originals.clear();
        originalData.clear();
        data.clear();
        entityOrigin = null;
        Decor.clear(null);
        pending.clear();
        crystals.clear();
        chests.clear();
        Redstone.clear();
        Anim.clear();
        total = 0;
        Physics.clear();
        Explosions.clear(null);
        Drops.clear(null);
        Machines.clear();
        Farming.clear();
        Projectiles.clear(null);
        Combat.clear(null);
        realMode = null;
        mining = null;
        level = null;
    }

    private static KeyMapping key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyMapping(name, InputConstants.Type.KEYSYM, code, KeyMapping.Category.MISC));
    }

    /** Ecke = angeschauter Block, ohne Block die eigene Position. */
    private static void corner(Minecraft mc, boolean first) {
        if (mc.player == null) return;
        BlockPos at = mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                ? hit.getBlockPos() : mc.player.blockPosition();
        if (first) pos1 = at.immutable();
        else pos2 = at.immutable();
        say((first ? "Ecke 1: " : "Ecke 2: ") + at.toShortString());
    }

    /** Ohne Server bleiben Items im 2x2-Feld sonst für immer liegen. */
    private static void inventory(Minecraft mc) {
        if (mc.screen != null) return;
        var menu = mc.player.inventoryMenu;
        for (int i = 1; i <= 4; i++) {
            var slot = menu.getSlot(i);
            if (slot.hasItem()) mc.player.getInventory().add(slot.remove(slot.getItem().getCount()));
        }
        if (!menu.getCarried().isEmpty()) {
            mc.player.getInventory().add(menu.getCarried());
            menu.setCarried(ItemStack.EMPTY);
        }
    }

    /** Speer im Sturmangriff: trifft Kristalle vor einem. */
    private static void charge(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (!p.isUsingItem() || !p.getUseItem().has(DataComponents.KINETIC_WEAPON)
                || p.getDeltaMovement().horizontalDistance() < 0.15) return;
        Vec3 eye = p.getEyePosition();
        shootCrystal(level, p, eye, eye.add(p.getLookAngle().scale(4)));
    }

    private static void say(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(text), true);
    }
}

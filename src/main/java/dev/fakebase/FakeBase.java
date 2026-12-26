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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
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
    private static float realYaw, realPitch, health;
    private static AABB bounds;
    private static boolean keyWasDown, invWasDown;
    private static int breakDelay, useDelay;
    private static BlockPos mining;
    private static float progress;
    private static long lastMine;
    private static boolean mayFly, flying;
    private static int foodLevel;
    private static float saturation;
    private static final Map<BlockPos, SimpleContainer> chests = new HashMap<>();
    private static String schematic; // null = eigene gespeicherte Basis

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((d, a) -> d.register(literal("fakebase")
                .then(literal("pos1").executes(c -> { pos1 = c.getSource().getPlayer().blockPosition(); say("Ecke 1: " + pos1.toShortString()); return 1; }))
                .then(literal("pos2").executes(c -> { pos2 = c.getSource().getPlayer().blockPosition(); say("Ecke 2: " + pos2.toShortString()); return 1; }))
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
            p.swing(h);
            level.destroyBlockProgress(p.getId(), pos, Math.min(9, (int) (progress * 10)));
            if (progress >= 1) {
                stopMining();
                breakDelay = 5;
                BlockState old = level.getBlockState(pos);
                level.addDestroyBlockEffect(pos, old);
                set(pos, Blocks.AIR.defaultBlockState());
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
            Property<?> toggle = state.hasProperty(BlockStateProperties.OPEN) ? BlockStateProperties.OPEN
                    : state.getBlock() instanceof LeverBlock ? BlockStateProperties.POWERED : null;
            if (!p.isShiftKeyDown() && toggle != null && inside(clicked)) {
                BlockState next = state.cycle(toggle);
                set(clicked, next);
                if (next.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
                    BlockPos other = next.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER
                            ? clicked.above() : clicked.below();
                    BlockState o = level.getBlockState(other);
                    if (o.is(next.getBlock())) set(other, o.cycle(toggle));
                }
            } else if (!p.isShiftKeyDown() && inside(clicked) && openGui(p, clicked, state)) {
                return InteractionResult.FAIL;
            } else if (useItem((LocalPlayer) p, hand)) {
                return InteractionResult.FAIL;
            } else if (stack.getItem() instanceof BlockItem item) {
                BlockPlaceContext ctx = new BlockPlaceContext(p, hand, stack, hit);
                BlockPos at = ctx.getClickedPos();
                BlockState placed = item.getBlock().getStateForPlacement(ctx);
                if (placed != null && ctx.canPlace() && inside(at)
                        && level.isUnobstructed(placed, at, CollisionContext.empty())) {
                    set(at, Block.updateFromNeighbourShapes(placed, level, at));
                    for (Direction d : Direction.values())
                        originals.putIfAbsent(at.relative(d), level.getBlockState(at.relative(d)));
                    item.getBlock().setPlacedBy(level, at, placed, p, stack);
                    if (!p.isCreative()) stack.shrink(1);
                    p.swing(hand);
                }
            }
            return InteractionResult.FAIL;
        });
        UseItemCallback.EVENT.register((p, w, h) -> {
            if (active && w.isClientSide()) useItem((LocalPlayer) p, h);
            return block(w.isClientSide());
        });
        AttackEntityCallback.EVENT.register((p, w, h, e, hit) -> block(w.isClientSide()));
        UseEntityCallback.EVENT.register((p, w, h, e, hit) -> block(w.isClientSide()));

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
        if (block instanceof ChestBlock || block instanceof BarrelBlock || block instanceof ShulkerBoxBlock) {
            Container box = container(pos, 27);
            boolean twice = block instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE;
            if (twice) {
                Container other = container(pos.relative(ChestBlock.getConnectedDirection(state)), 27);
                box = state.getValue(ChestBlock.TYPE) == ChestType.RIGHT
                        ? new CompoundContainer(box, other) : new CompoundContainer(other, box);
            }
            ChestMenu menu = twice ? ChestMenu.sixRows(0, inv, box) : ChestMenu.threeRows(0, inv, box);
            p.containerMenu = menu;
            mc.setScreen(new ContainerScreen(menu, inv, title));
        } else if (state.is(Blocks.CRAFTING_TABLE)) {
            CraftingMenu menu = new CraftingMenu(0, inv);
            p.containerMenu = menu;
            mc.setScreen(new CraftingScreen(menu, inv, title));
        } else if (state.is(Blocks.FURNACE)) {
            SimpleContainer box = container(pos, 3);
            FurnaceMenu menu = new FurnaceMenu(0, inv);
            for (int i = 0; i < 3; i++) menu.getSlot(i).set(box.getItem(i).copy());
            p.containerMenu = menu;
            mc.setScreen(new FurnaceScreen(menu, inv, title));
        } else return false;
        return true;
    }

    private static SimpleContainer container(BlockPos pos, int size) {
        return chests.computeIfAbsent(pos.immutable(), k -> new SimpleContainer(size));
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
        if (food != null) {
            if (useDelay == 0 && (p.getFoodData().needsFood() || food.canAlwaysEat())) {
                useDelay = 32;
                p.getFoodData().eat(food);
                if (!p.isCreative()) stack.shrink(1);
            }
            return true;
        }
        boolean pearl = stack.is(Items.ENDER_PEARL), empty = stack.is(Items.BUCKET);
        Block fluid = stack.is(Items.WATER_BUCKET) ? Blocks.WATER : stack.is(Items.LAVA_BUCKET) ? Blocks.LAVA : null;
        if (!pearl && !empty && fluid == null) return false;
        if (useDelay > 0) return true;
        if (!(p.pick(pearl ? 48 : p.blockInteractionRange(), 1, empty) instanceof BlockHitResult hit)
                || hit.getType() == HitResult.Type.MISS) return true;
        BlockPos at = hit.getBlockPos(), next = at.relative(hit.getDirection());
        useDelay = pearl ? 20 : 4;
        if (pearl) {
            if (inside(next)) {
                p.snapTo(next.getX() + 0.5, next.getY(), next.getZ() + 0.5, p.getYRot(), p.getXRot());
                if (!p.isCreative()) stack.shrink(1);
            }
        } else if (fluid != null) {
            if (inside(next) && level.getBlockState(next).canBeReplaced()) {
                set(next, fluid.defaultBlockState());
                if (!p.isCreative()) p.setItemInHand(hand, new ItemStack(Items.BUCKET));
            }
        } else if (inside(at)) {
            BlockState s = level.getBlockState(at);
            if ((s.is(Blocks.WATER) || s.is(Blocks.LAVA)) && s.getFluidState().isSource()) {
                Item full = s.is(Blocks.WATER) ? Items.WATER_BUCKET : Items.LAVA_BUCKET;
                set(at, Blocks.AIR.defaultBlockState());
                if (!p.isCreative()) p.setItemInHand(hand, new ItemStack(full));
            }
        }
        return true;
    }

    private static boolean inside(BlockPos p) {
        return bounds.contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5);
    }

    private static void set(BlockPos pos, BlockState state) {
        originals.putIfAbsent(pos.immutable(), level.getBlockState(pos));
        level.setBlock(pos, state, 18);
    }

    private static void tick(Minecraft mc) {
        if (breakDelay > 0) breakDelay--;
        if (useDelay > 0) useDelay--;
        if (mining != null && level != null && level.getGameTime() - lastMine > 1) stopMining();
        // Ö liegt auf deutschen Tastaturen auf der GLFW-Taste SEMICOLON
        boolean inv = mc.screen == null && InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_SEMICOLON);
        if (inv && !invWasDown && mc.player != null) {
            if (active) say("Erst Fake Base ausschalten.");
            else try { FakeInventory.save(mc.player); say("Fake-Inventar gespeichert"); }
            catch (Exception e) { say("Fehler: " + e.getMessage()); }
        }
        invWasDown = inv;
        boolean down = mc.screen == null && InputConstants.isKeyDown(mc.getWindow(), GLFW.GLFW_KEY_K);
        if (down && !keyWasDown && mc.player != null) {
            if (active) disable(mc, "Taste K"); else enable(mc);
        }
        keyWasDown = down;
        if (!active) return;
        if (mc.player == null || mc.level != level) { reset(); return; }
        if (mc.player.getHealth() < health) disable(mc, "Schaden");
        else if (!bounds.contains(mc.player.position())) disable(mc, "Bereich verlassen");
        else health = mc.player.getHealth();
    }

    // Format: Zeile 1 = Größe und Spielerposition, danach x y z Block-ID relativ zur Ecke
    private static void save(Minecraft mc) {
        if (pos1 == null || pos2 == null) { say("Erst pos1 und pos2 setzen."); return; }
        BlockPos min = BlockPos.min(pos1, pos2), max = BlockPos.max(pos1, pos2);
        int sx = max.getX() - min.getX() + 1, sy = max.getY() - min.getY() + 1, sz = max.getZ() - min.getZ() + 1;
        Vec3 p = mc.player.position();
        if (!new AABB(min.getX(), min.getY(), min.getZ(), max.getX() + 1, max.getY() + 1, max.getZ() + 1).contains(p)) {
            say("Stell dich zum Speichern in die Basis, an deinen Startpunkt."); return;
        }
        List<String> lines = new ArrayList<>();
        lines.add(sx + " " + sy + " " + sz + " " + (p.x - min.getX()) + " " + (p.y - min.getY()) + " " + (p.z - min.getZ()));
        for (BlockPos b : BlockPos.betweenClosed(min, max)) {
            lines.add((b.getX() - min.getX()) + " " + (b.getY() - min.getY()) + " " + (b.getZ() - min.getZ())
                    + " " + Block.getId(mc.level.getBlockState(b)));
        }
        try {
            Files.write(FILE, lines);
            int count = ChestStore.save(mc, min, max);
            schematic = null;
            say(count < 0 ? "Basis gespeichert, Kisteninhalte nur im Singleplayer." : "Basis gespeichert, " + count + " Behälter.");
        }
        catch (Exception e) { say("Fehler: " + e.getMessage()); }
    }

    private static void enable(Minecraft mc) {
        if (active || mc.player == null) return;
        if (mc.player.isPassenger() || !mc.player.onGround()) { say("Nur zu Fuß und auf dem Boden."); return; }
        try {
            Schematics.Base base = schematic == null ? Schematics.saved(FILE) : Schematics.load(mc.level, schematic);
            Vec3 p = mc.player.position();
            Vec3 corner = p.subtract(base.spawn());
            BlockPos origin = BlockPos.containing(corner.x + 0.5, corner.y + 0.5, corner.z + 0.5);
            level = mc.level;
            realPos = p;
            realYaw = mc.player.getYRot();
            realPitch = mc.player.getXRot();
            health = mc.player.getHealth();
            bounds = new AABB(origin.getX(), origin.getY(), origin.getZ(),
                    origin.getX() + base.sx(), origin.getY() + base.sy() + 2, origin.getZ() + base.sz());
            active = true;
            mayFly = mc.player.getAbilities().mayfly;
            flying = mc.player.getAbilities().flying;
            foodLevel = mc.player.getFoodData().getFoodLevel();
            saturation = mc.player.getFoodData().getSaturationLevel();
            FakeInventory.apply(mc.player);
            mc.player.getAbilities().mayfly = true;
            base.blocks().forEach((rel, state) -> {
                BlockPos at = origin.offset(rel);
                originals.putIfAbsent(at, level.getBlockState(at));
                level.setBlock(at, state, 18);
            });
            if (schematic == null) ChestStore.load(mc, origin, chests);
            Vec3 spawn = base.spawn().add(origin.getX(), origin.getY(), origin.getZ());
            mc.player.snapTo(spawn.x, spawn.y, spawn.z, realYaw, realPitch);
            say("Fake Base an");
        } catch (Exception e) {
            disable(mc, "Fehler");
            say("Konnte Basis nicht laden: " + e.getMessage());
        }
    }

    public static void disable(Minecraft mc, String reason) {
        if (!active) return;
        if (mc.level == level && mc.player != null) {
            originals.forEach((pos, state) -> level.setBlock(pos, state, 18));
            mc.player.closeContainer();
            stopMining();
            FakeInventory.restore(mc.player);
            mc.player.getAbilities().mayfly = mayFly;
            mc.player.getAbilities().flying = flying;
            mc.player.getFoodData().setFoodLevel(foodLevel);
            mc.player.getFoodData().setSaturation(saturation);
            mc.player.snapTo(realPos.x, realPos.y, realPos.z, realYaw, realPitch);
            mc.player.setDeltaMovement(Vec3.ZERO);
            say("Fake Base aus (" + reason + ")");
        }
        reset();
    }

    private static void reset() {
        active = false;
        originals.clear();
        chests.clear();
        mining = null;
        level = null;
    }

    private static void say(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(text), true);
    }
}

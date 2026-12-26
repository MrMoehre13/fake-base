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
import net.minecraft.core.BlockPos;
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
    private static boolean keyWasDown;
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

        // Keine Interaktionen in der Scheinbasis (Version 1: nur laufen)
        AttackBlockCallback.EVENT.register((p, w, h, pos, dir) -> block(w.isClientSide()));
        UseBlockCallback.EVENT.register((p, w, h, hit) -> block(w.isClientSide()));
        UseItemCallback.EVENT.register((p, w, h) -> block(w.isClientSide()));
        AttackEntityCallback.EVENT.register((p, w, h, e, hit) -> block(w.isClientSide()));
        UseEntityCallback.EVENT.register((p, w, h, e, hit) -> block(w.isClientSide()));

        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> reset());
        ClientTickEvents.END_CLIENT_TICK.register(FakeBase::tick);
    }

    private static InteractionResult block(boolean client) {
        return active && client ? InteractionResult.FAIL : InteractionResult.PASS;
    }

    private static void tick(Minecraft mc) {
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
        if ((long) sx * sy * sz > 150_000) { say("Zu groß (max. 150000 Blöcke)."); return; }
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
        try { Files.write(FILE, lines); schematic = null; say("Basis gespeichert."); }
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
            base.blocks().forEach((rel, state) -> {
                BlockPos at = origin.offset(rel);
                originals.put(at, level.getBlockState(at));
                level.setBlock(at, state, 18);
            });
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
            mc.player.snapTo(realPos.x, realPos.y, realPos.z, realYaw, realPitch);
            mc.player.setDeltaMovement(Vec3.ZERO);
            say("Fake Base aus (" + reason + ")");
        }
        reset();
    }

    private static void reset() {
        active = false;
        originals.clear();
        level = null;
    }

    private static void say(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(text), true);
    }
}

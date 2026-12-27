package dev.fakebase;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

final class Schematics {
    record Base(int sx, int sy, int sz, Vec3 spawn, Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> boxes) {}
    private static final int MAX = Integer.MAX_VALUE; // technisches Java-Limit

    static Path find(String name) throws IOException {
        Path dir = FabricLoader.getInstance().getGameDir().resolve("schematics").normalize();
        for (String end : new String[]{"", ".litematic", ".schem"}) {
            Path f = dir.resolve(name + end).normalize();
            if (f.startsWith(dir) && Files.isRegularFile(f)
                    && (f.toString().endsWith(".litematic") || f.toString().endsWith(".schem"))) return f;
        }
        throw new IOException("Nicht gefunden in schematics/: " + name);
    }

    static Base saved(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file);
        String[] h = lines.get(0).split(" ");
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] s = line.split(" ");
            blocks.put(new BlockPos(Integer.parseInt(s[0]), Integer.parseInt(s[1]), Integer.parseInt(s[2])),
                    Block.stateById(Integer.parseInt(s[3])));
        }
        return new Base(Integer.parseInt(h[0]), Integer.parseInt(h[1]), Integer.parseInt(h[2]),
                new Vec3(Double.parseDouble(h[3]), Double.parseDouble(h[4]), Double.parseDouble(h[5])), blocks, Map.of());
    }

    static Base load(ClientLevel level, String name) throws Exception {
        Path file = find(name);
        CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        HolderLookup<Block> lookup = level.holderLookup(Registries.BLOCK);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        Map<BlockPos, CompoundTag> boxes = new HashMap<>();
        if (file.toString().endsWith(".litematic")) litematic(root, lookup, blocks, boxes);
        else schem(root, lookup, blocks, boxes);
        return normalize(blocks, boxes);
    }

    /** Füllt Kisten, Trichter, Werfer usw. mit dem Inhalt aus der Schematic. */
    static void fill(Minecraft mc, BlockPos origin, Base base, Map<BlockPos, SimpleContainer> out) {
        RegistryOps<Tag> ops = mc.player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        base.boxes().forEach((rel, tag) -> {
            BlockState state = base.blocks().get(rel);
            if (state == null) return;
            Block b = state.getBlock();
            int size = b instanceof HopperBlock || b instanceof BrewingStandBlock ? 5
                    : b instanceof DispenserBlock || b instanceof CrafterBlock ? 9
                    : b instanceof AbstractFurnaceBlock ? 3 : 27;
            SimpleContainer box = new SimpleContainer(size);
            ListTag items = tag.getListOrEmpty("Items");
            for (int i = 0; i < items.size(); i++) {
                CompoundTag item = items.getCompoundOrEmpty(i);
                int slot = item.getByteOr("Slot", (byte) 0) & 255;
                if (slot < size) ItemStack.CODEC.parse(ops, item).result().ifPresent(stack -> box.setItem(slot, stack));
            }
            out.put(origin.offset(rel), box);
        });
    }

    private static void schem(CompoundTag root, HolderLookup<Block> lookup, Map<BlockPos, BlockState> out,
            Map<BlockPos, CompoundTag> boxes) throws Exception {
        CompoundTag s = root.contains("Schematic") ? root.getCompoundOrEmpty("Schematic") : root;
        int w = s.getShortOr("Width", (short) 0) & 0xFFFF, h = s.getShortOr("Height", (short) 0) & 0xFFFF,
                l = s.getShortOr("Length", (short) 0) & 0xFFFF;
        check((long) w * h * l);
        boolean v3 = s.contains("Blocks");
        CompoundTag box = v3 ? s.getCompoundOrEmpty("Blocks") : s;
        CompoundTag pal = box.getCompoundOrEmpty("Palette");
        Map<Integer, BlockState> states = new HashMap<>();
        for (String key : pal.keySet()) {
            states.put(pal.getIntOr(key, 0), BlockStateParser.parseForBlock(lookup, key, false).blockState());
        }
        ListTag entities = box.getListOrEmpty("BlockEntities");
        for (int i = 0; i < entities.size(); i++) {
            CompoundTag e = entities.getCompoundOrEmpty(i);
            int[] at = e.getIntArray("Pos").orElse(null);
            CompoundTag content = e.contains("Data") ? e.getCompoundOrEmpty("Data") : e;
            if (at != null && at.length == 3 && content.contains("Items"))
                boxes.put(new BlockPos(at[0], at[1], at[2]), content);
        }
        byte[] data = box.getByteArray(v3 ? "Data" : "BlockData").orElseThrow();
        int pos = 0;
        for (int i = 0; i < w * h * l; i++) {
            int id = 0, shift = 0;
            byte b;
            do { b = data[pos++]; id |= (b & 127) << shift; shift += 7; } while (b < 0);
            out.put(new BlockPos(i % w, i / (w * l), (i / w) % l), states.get(id));
        }
    }

    private static void litematic(CompoundTag root, HolderLookup<Block> lookup, Map<BlockPos, BlockState> out,
            Map<BlockPos, CompoundTag> boxes) throws IOException {
        CompoundTag regions = root.getCompoundOrEmpty("Regions");
        long total = 0;
        for (String name : regions.keySet()) {
            CompoundTag r = regions.getCompoundOrEmpty(name);
            CompoundTag p = r.getCompoundOrEmpty("Position"), size = r.getCompoundOrEmpty("Size");
            int x = size.getIntOr("x", 0), y = size.getIntOr("y", 0), z = size.getIntOr("z", 0);
            int w = Math.abs(x), h = Math.abs(y), l = Math.abs(z);
            total += (long) w * h * l;
            check(total);
            BlockPos min = new BlockPos(p.getIntOr("x", 0) + (x < 0 ? x + 1 : 0),
                    p.getIntOr("y", 0) + (y < 0 ? y + 1 : 0), p.getIntOr("z", 0) + (z < 0 ? z + 1 : 0));
            ListTag entities = r.getListOrEmpty("TileEntities");
            for (int i = 0; i < entities.size(); i++) {
                CompoundTag e = entities.getCompoundOrEmpty(i);
                if (e.contains("Items"))
                    boxes.put(min.offset(e.getIntOr("x", 0), e.getIntOr("y", 0), e.getIntOr("z", 0)), e);
            }
            ListTag pal = r.getListOrEmpty("BlockStatePalette");
            List<BlockState> states = new ArrayList<>();
            for (int i = 0; i < pal.size(); i++) states.add(NbtUtils.readBlockState(lookup, pal.getCompoundOrEmpty(i)));
            long[] data = r.getLongArray("BlockStates").orElseThrow();
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(states.size() - 1));
            for (int i = 0; i < w * h * l; i++) {
                long bit = (long) i * bits;
                int word = (int) (bit >>> 6), off = (int) (bit & 63);
                long v = data[word] >>> off;
                if (off + bits > 64) v |= data[word + 1] << (64 - off);
                out.put(min.offset(i % w, i / (w * l), (i / w) % l), states.get((int) (v & ((1L << bits) - 1))));
            }
        }
    }

    private static void check(long volume) throws IOException {
        if (volume <= 0 || volume > MAX) throw new IOException("Leer oder zu groß (max. " + MAX + " Blöcke)");
    }

    /** Verschiebt auf 0/0/0 und sucht einen freien Stehplatz möglichst mittig und weit unten. */
    private static Base normalize(Map<BlockPos, BlockState> in, Map<BlockPos, CompoundTag> inBoxes) throws IOException {
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        for (BlockPos p : in.keySet()) {
            x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY()); z0 = Math.min(z0, p.getZ());
            x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY()); z1 = Math.max(z1, p.getZ());
        }
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (var e : in.entrySet()) blocks.put(e.getKey().offset(-x0, -y0, -z0), e.getValue());
        int sx = x1 - x0 + 1, sy = y1 - y0 + 1, sz = z1 - z0 + 1;
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (var e : blocks.entrySet()) {
            BlockPos feet = e.getKey().above();
            if (e.getValue().isAir() || !free(blocks, feet) || !free(blocks, feet.above())) continue;
            double score = Math.abs(feet.getX() - sx / 2) + Math.abs(feet.getZ() - sz / 2) + feet.getY() * 1000.0;
            if (score < bestScore) { bestScore = score; best = feet; }
        }
        if (best == null) throw new IOException("Kein freier Startplatz in der Schematic");
        Map<BlockPos, CompoundTag> boxes = new HashMap<>();
        for (var e : inBoxes.entrySet()) boxes.put(e.getKey().offset(-x0, -y0, -z0), e.getValue());
        return new Base(sx, sy, sz, new Vec3(best.getX() + 0.5, best.getY(), best.getZ() + 0.5), blocks, boxes);
    }

    private static boolean free(Map<BlockPos, BlockState> blocks, BlockPos p) {
        BlockState s = blocks.get(p);
        return s == null || s.isAir();
    }
}

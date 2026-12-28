package dev.fakebase;

import com.mojang.datafixers.DSL;
import com.mojang.serialization.Dynamic;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

final class Schematics {
    /** data = Block-Entity-Daten (Schilder, Kisten ...), entities = Itemframes usw., alles relativ. */
    record Base(int sx, int sy, int sz, Vec3 spawn, Map<BlockPos, BlockState> blocks,
                Map<BlockPos, CompoundTag> data, List<CompoundTag> entities) {}

    private static final class Parsed {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final Map<BlockPos, CompoundTag> data = new HashMap<>();
        final List<CompoundTag> entities = new ArrayList<>();
        int missing;
    }

    /** Anzahl unbekannter Blöcke beim letzten Laden. */
    static int missing;

    static Path find(String name) throws IOException {
        Path dir = FabricLoader.getInstance().getGameDir().resolve("schematics").normalize();
        for (String end : new String[]{"", ".litematic", ".schem"}) {
            Path f = dir.resolve(name + end).normalize();
            if (f.startsWith(dir) && Files.isRegularFile(f)
                    && (f.toString().endsWith(".litematic") || f.toString().endsWith(".schem"))) return f;
        }
        throw new IOException("Nicht gefunden in schematics/ (nur .litematic und .schem): " + name);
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
                new Vec3(Double.parseDouble(h[3]), Double.parseDouble(h[4]), Double.parseDouble(h[5])),
                blocks, new HashMap<>(), new ArrayList<>());
    }

    static Base load(ClientLevel level, String name) throws Exception {
        Path file = find(name);
        CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        HolderLookup<Block> lookup = level.holderLookup(Registries.BLOCK);
        Parsed out = new Parsed();
        if (file.toString().endsWith(".litematic")) litematic(root, lookup, out);
        else schem(root, lookup, out);
        missing = out.missing;
        return normalize(out);
    }

    private static int current() {
        return SharedConstants.getCurrentVersion().dataVersion().version();
    }

    /** Hebt Daten aus älteren Minecraft-Versionen auf die aktuelle an. */
    private static CompoundTag fix(DSL.TypeReference type, CompoundTag tag, int from) {
        if (from >= current()) return tag;
        try {
            Tag fixed = DataFixers.getDataFixer()
                    .update(type, new Dynamic<Tag>(NbtOps.INSTANCE, tag), from, current()).getValue();
            return fixed instanceof CompoundTag c ? c : tag;
        } catch (Exception e) {
            return tag;
        }
    }

    private static BlockState state(HolderLookup<Block> lookup, CompoundTag tag, int version, Parsed out) {
        CompoundTag fixed = fix(References.BLOCK_STATE, tag, version);
        BlockState state = NbtUtils.readBlockState(lookup, fixed);
        if (state.isAir() && !fixed.getStringOr("Name", "").endsWith("air")) out.missing++;
        return state;
    }

    /** Füllt Kisten, Trichter, Werfer usw. mit dem Inhalt aus der Schematic. */
    static void fill(Minecraft mc, BlockPos origin, Base base, Map<BlockPos, SimpleContainer> out) {
        RegistryOps<Tag> ops = mc.player.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        base.data().forEach((rel, tag) -> {
            BlockState state = base.blocks().get(rel);
            if (state == null || !tag.contains("Items")) return;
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

    private static void schem(CompoundTag root, HolderLookup<Block> lookup, Parsed out) throws Exception {
        CompoundTag s = root.contains("Schematic") ? root.getCompoundOrEmpty("Schematic") : root;
        int w = s.getShortOr("Width", (short) 0) & 0xFFFF, h = s.getShortOr("Height", (short) 0) & 0xFFFF,
                l = s.getShortOr("Length", (short) 0) & 0xFFFF;
        check((long) w * h * l);
        int version = s.getIntOr("DataVersion", current());
        boolean v3 = s.contains("Blocks");
        CompoundTag box = v3 ? s.getCompoundOrEmpty("Blocks") : s;
        CompoundTag pal = box.getCompoundOrEmpty("Palette");
        Map<Integer, BlockState> states = new HashMap<>();
        for (String key : pal.keySet()) { // "name[a=b,c=d]" in die NBT-Form bringen
            CompoundTag tag = new CompoundTag();
            int open = key.indexOf('[');
            tag.putString("Name", open < 0 ? key : key.substring(0, open));
            if (open >= 0) {
                CompoundTag props = new CompoundTag();
                for (String pair : key.substring(open + 1, key.length() - 1).split(",")) {
                    String[] kv = pair.split("=");
                    if (kv.length == 2) props.putString(kv[0], kv[1]);
                }
                tag.put("Properties", props);
            }
            states.put(pal.getIntOr(key, 0), state(lookup, tag, version, out));
        }
        ListTag blockEntities = box.getListOrEmpty("BlockEntities");
        for (int i = 0; i < blockEntities.size(); i++) {
            CompoundTag e = blockEntities.getCompoundOrEmpty(i);
            int[] at = e.getIntArray("Pos").orElse(null);
            if (at != null && at.length == 3)
                out.data.put(new BlockPos(at[0], at[1], at[2]), fix(References.BLOCK_ENTITY, spongeData(e), version));
        }
        ListTag entities = s.getListOrEmpty("Entities");
        for (int i = 0; i < entities.size(); i++) {
            CompoundTag e = entities.getCompoundOrEmpty(i);
            CompoundTag content = spongeData(e);
            content.put("Pos", e.getListOrEmpty("Pos"));
            out.entities.add(fix(References.ENTITY, content, version));
        }
        byte[] data = box.getByteArray(v3 ? "Data" : "BlockData").orElseThrow();
        int pos = 0;
        for (int i = 0; i < w * h * l; i++) {
            int id = 0, shift = 0;
            byte b;
            do { b = data[pos++]; id |= (b & 127) << shift; shift += 7; } while (b < 0);
            out.blocks.put(new BlockPos(i % w, i / (w * l), (i / w) % l), states.get(id));
        }
    }

    private static CompoundTag spongeData(CompoundTag e) {
        CompoundTag content = (e.contains("Data") ? e.getCompoundOrEmpty("Data") : e).copy();
        String id = e.getStringOr("Id", content.getStringOr("id", ""));
        content.putString("id", id);
        return content;
    }

    private static void litematic(CompoundTag root, HolderLookup<Block> lookup, Parsed out) throws IOException {
        CompoundTag regions = root.getCompoundOrEmpty("Regions");
        int version = root.getIntOr("MinecraftDataVersion", current());
        long total = 0;
        for (String name : regions.keySet()) {
            CompoundTag r = regions.getCompoundOrEmpty(name);
            CompoundTag p = r.getCompoundOrEmpty("Position"), size = r.getCompoundOrEmpty("Size");
            int px = p.getIntOr("x", 0), py = p.getIntOr("y", 0), pz = p.getIntOr("z", 0);
            int x = size.getIntOr("x", 0), y = size.getIntOr("y", 0), z = size.getIntOr("z", 0);
            int w = Math.abs(x), h = Math.abs(y), l = Math.abs(z);
            total += (long) w * h * l;
            check(total);
            BlockPos min = new BlockPos(px + (x < 0 ? x + 1 : 0), py + (y < 0 ? y + 1 : 0), pz + (z < 0 ? z + 1 : 0));
            ListTag blockEntities = r.getListOrEmpty("TileEntities");
            for (int i = 0; i < blockEntities.size(); i++) {
                CompoundTag e = blockEntities.getCompoundOrEmpty(i);
                out.data.put(min.offset(e.getIntOr("x", 0), e.getIntOr("y", 0), e.getIntOr("z", 0)),
                        fix(References.BLOCK_ENTITY, e, version));
            }
            ListTag entities = r.getListOrEmpty("Entities"); // Positionen relativ zur Regionsposition
            for (int i = 0; i < entities.size(); i++) {
                CompoundTag e = entities.getCompoundOrEmpty(i).copy();
                ListTag at = e.getListOrEmpty("Pos");
                if (at.size() != 3) continue;
                e.put("Pos", position(px + at.getDoubleOr(0, 0), py + at.getDoubleOr(1, 0), pz + at.getDoubleOr(2, 0)));
                out.entities.add(fix(References.ENTITY, e, version));
            }
            ListTag pal = r.getListOrEmpty("BlockStatePalette");
            List<BlockState> states = new ArrayList<>();
            for (int i = 0; i < pal.size(); i++) states.add(state(lookup, pal.getCompoundOrEmpty(i), version, out));
            long[] data = r.getLongArray("BlockStates").orElseThrow();
            int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(states.size() - 1));
            for (int i = 0; i < w * h * l; i++) {
                long bit = (long) i * bits;
                int word = (int) (bit >>> 6), off = (int) (bit & 63);
                long v = data[word] >>> off;
                if (off + bits > 64) v |= data[word + 1] << (64 - off);
                BlockState state = states.get((int) (v & ((1L << bits) - 1)));
                BlockPos at = min.offset(i % w, i / (w * l), (i / w) % l);
                if (!state.isAir() || !out.blocks.containsKey(at)) out.blocks.put(at, state);
            }
        }
    }

    static ListTag position(double x, double y, double z) {
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(x));
        list.add(DoubleTag.valueOf(y));
        list.add(DoubleTag.valueOf(z));
        return list;
    }

    private static void check(long volume) throws IOException {
        if (volume <= 0 || volume > Integer.MAX_VALUE) throw new IOException("Leer oder zu groß");
    }

    /** Verschiebt auf 0/0/0 und sucht einen Stehplatz möglichst mittig und weit unten. */
    private static Base normalize(Parsed in) throws IOException {
        if (in.blocks.isEmpty()) throw new IOException("Schematic ist leer");
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        for (BlockPos p : in.blocks.keySet()) {
            x0 = Math.min(x0, p.getX()); y0 = Math.min(y0, p.getY()); z0 = Math.min(z0, p.getZ());
            x1 = Math.max(x1, p.getX()); y1 = Math.max(y1, p.getY()); z1 = Math.max(z1, p.getZ());
        }
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        for (var e : in.blocks.entrySet()) blocks.put(e.getKey().offset(-x0, -y0, -z0), e.getValue());
        Map<BlockPos, CompoundTag> data = new HashMap<>();
        for (var e : in.data.entrySet()) data.put(e.getKey().offset(-x0, -y0, -z0), e.getValue());
        for (CompoundTag e : in.entities) {
            ListTag at = e.getListOrEmpty("Pos");
            e.put("Pos", position(at.getDoubleOr(0, 0) - x0, at.getDoubleOr(1, 0) - y0, at.getDoubleOr(2, 0) - z0));
        }
        int sx = x1 - x0 + 1, sy = y1 - y0 + 1, sz = z1 - z0 + 1;
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;
        for (var e : blocks.entrySet()) {
            BlockPos feet = e.getKey().above();
            if (e.getValue().isAir() || !free(blocks, feet) || !free(blocks, feet.above())) continue;
            double score = Math.abs(feet.getX() - sx / 2) + Math.abs(feet.getZ() - sz / 2) + feet.getY() * 1000.0;
            if (score < bestScore) { bestScore = score; best = feet; }
        }
        if (best == null) best = new BlockPos(sx / 2, sy, sz / 2); // nichts frei: oben drauf
        return new Base(sx, sy, sz, new Vec3(best.getX() + 0.5, best.getY(), best.getZ() + 0.5), blocks, data, in.entities);
    }

    private static boolean free(Map<BlockPos, BlockState> blocks, BlockPos p) {
        BlockState s = blocks.get(p);
        return s == null || s.isAir();
    }
}

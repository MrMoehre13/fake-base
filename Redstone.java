package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.ComparatorMode;
import net.minecraft.world.level.block.state.properties.PistonType;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.properties.SculkSensorPhase;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import java.util.*;

/** Lokale Redstone-Simulation. Kolben bewegen auch Schleim- und Honigstrukturen. */
final class Redstone {
    private static final Set<BlockPos> parts = new HashSet<>();
    // eigene Listen, damit nicht jeden Tick alle Bauteile durchsucht werden
    private static final Set<BlockPos> plates = new HashSet<>(), watchers = new HashSet<>(), sensors = new HashSet<>();
    private static final Set<BlockPos> touched = new HashSet<>();
    private static final Map<BlockPos, Integer> timers = new HashMap<>(); // gedrückte Knöpfe und Platten
    private static final Map<BlockPos, Integer> due = new LinkedHashMap<>(); // geplant, in fester Reihenfolge
    private static final Map<BlockPos, Deque<Integer>> toggles = new HashMap<>(); // für durchgebrannte Fackeln
    private static int time;
    private static final Map<BlockPos, BlockState> seen = new HashMap<>(); // was Observer zuletzt gesehen haben
    private static boolean fresh = true;
    private static Vec3 lastStep = Vec3.ZERO;

    static void track(BlockPos pos, BlockState state) {
        BlockPos p = pos.immutable();
        Block b = state.getBlock();
        if (b instanceof RedStoneWireBlock || attached(b) || b instanceof RedstoneLampBlock
                || b instanceof ObserverBlock || b instanceof PistonBaseBlock || b instanceof PistonHeadBlock
                || b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock
                || b instanceof TntBlock || b instanceof NoteBlock || b instanceof CopperBulbBlock
                || b instanceof SculkSensorBlock || b instanceof BellBlock || b instanceof PoweredRailBlock) parts.add(p);
        else parts.remove(p);
        member(plates, p, b instanceof BasePressurePlateBlock);
        member(watchers, p, b instanceof ObserverBlock || b instanceof ComparatorBlock);
        member(sensors, p, b instanceof SculkSensorBlock);
        touched.add(p);
    }

    private static void member(Set<BlockPos> set, BlockPos p, boolean in) {
        if (in) set.add(p);
        else set.remove(p);
    }

    static void clear() {
        plates.clear();
        watchers.clear();
        sensors.clear();
        parts.clear();
        touched.clear();
        timers.clear();
        due.clear();
        seen.clear();
        toggles.clear();
        fresh = true;
    }

    private static boolean attached(Block b) {
        return b instanceof RedstoneTorchBlock || b instanceof LeverBlock || b instanceof ButtonBlock
                || b instanceof BasePressurePlateBlock || b instanceof DiodeBlock;
    }

    /** Rechtsklick auf Knopf, Repeater oder Komparator. */
    static boolean use(ClientLevel level, BlockPos pos, BlockState s) {
        if (s.getBlock() instanceof ButtonBlock) press(level, pos);
        else if (s.getBlock() instanceof RepeaterBlock) FakeBase.set(pos, s.cycle(BlockStateProperties.DELAY));
        else if (s.getBlock() instanceof ComparatorBlock) {
            FakeBase.set(pos, s.cycle(BlockStateProperties.MODE_COMPARATOR));
            click(level, pos, 0.55f);
        } else if (s.getBlock() instanceof NoteBlock) {
            BlockState tuned = s.cycle(BlockStateProperties.NOTE);
            FakeBase.set(pos, tuned);
            note(level, pos, tuned);
        } else if (s.getBlock() instanceof BellBlock) ring(level, pos, s);
        else return false;
        return true;
    }

    private static void ring(ClientLevel level, BlockPos p, BlockState s) {
        level.blockEvent(p, s.getBlock(), 1, s.getValue(BlockStateProperties.HORIZONTAL_FACING).get3DDataValue());
        level.playLocalSound(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                SoundEvents.BELL_BLOCK, SoundSource.BLOCKS, 2, 1, false);
    }

    /** Erschütterung durch Gehen, Bauen oder Abbauen: Sculk-Sensoren in der Nähe schlagen an (ohne Wolle-Abschirmung). */
    static void vibrate(ClientLevel level, BlockPos at) {
        for (BlockPos p : new ArrayList<>(sensors)) {
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof SculkSensorBlock) || p.equals(at)
                    || s.getValue(BlockStateProperties.SCULK_SENSOR_PHASE) != SculkSensorPhase.INACTIVE) continue;
            double distance = Math.sqrt(p.distSqr(at));
            if (distance > 8) continue;
            FakeBase.set(p, s.setValue(BlockStateProperties.SCULK_SENSOR_PHASE, SculkSensorPhase.ACTIVE)
                    .setValue(BlockStateProperties.POWER, Math.max(1, 15 - (int) (distance * 15 / 8))));
            due.put(p, 30);
            level.playLocalSound(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    SoundEvents.SCULK_CLICKING, SoundSource.BLOCKS, 1, 1, false);
        }
    }

    /** Antriebs- und Aktivierungsschienen geben Strom bis zu 8 Schienen weiter. */
    private static boolean railPowered(ClientLevel level, BlockPos start) {
        BlockState first = level.getBlockState(start);
        Deque<BlockPos> open = new ArrayDeque<>(List.of(start));
        Map<BlockPos, Integer> distance = new HashMap<>(Map.of(start, 0));
        while (!open.isEmpty()) {
            BlockPos p = open.poll();
            if (level.hasNeighborSignal(p)) return true;
            if (distance.get(p) >= 8) continue;
            String shape = level.getBlockState(p).getValue(BlockStateProperties.RAIL_SHAPE_STRAIGHT).getSerializedName();
            boolean alongX = shape.contains("east") || shape.contains("west");
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if ((d.getStepX() != 0) != alongX) continue;
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos n = p.relative(d).above(dy);
                    if (distance.containsKey(n) || !level.getBlockState(n).is(first.getBlock())) continue;
                    distance.put(n, distance.get(p) + 1);
                    open.add(n);
                }
            }
        }
        return false;
    }

    /** Items auf Druckplatten: Holz reagiert auf Items, gewichtete Platten zählen sie. */
    private static void itemsOnPlates(ClientLevel level) {
        for (BlockPos p : new ArrayList<>(plates)) {
            BlockState s = level.getBlockState(p);
            boolean weighted = s.getBlock() instanceof WeightedPressurePlateBlock;
            if (!weighted && !s.is(BlockTags.WOODEN_PRESSURE_PLATES)) continue;
            int count = Drops.on(p);
            if (count == 0) continue;
            BlockState down = weighted ? s.setValue(BlockStateProperties.POWER, Math.min(15, count))
                    : s.setValue(BlockStateProperties.POWERED, true);
            if (down != s) {
                FakeBase.set(p, down);
                click(level, p, 0.6f);
            }
            timers.put(p, 10);
        }
    }

    private static void note(ClientLevel level, BlockPos p, BlockState s) {
        if (!level.getBlockState(p.above()).isAir()) return; // verdeckte Notenblöcke sind stumm
        float pitch = NoteBlock.getPitchFromNote(s.getValue(BlockStateProperties.NOTE));
        level.playLocalSound(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                s.getValue(BlockStateProperties.NOTEBLOCK_INSTRUMENT).getSoundEvent().value(),
                SoundSource.RECORDS, 3, pitch, false);
        level.addParticle(ParticleTypes.NOTE, p.getX() + 0.5, p.getY() + 1.2, p.getZ() + 0.5,
                s.getValue(BlockStateProperties.NOTE) / 24.0, 0, 0);
    }

    private static void press(ClientLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (s.getValue(BlockStateProperties.POWERED)) return;
        FakeBase.set(pos, s.setValue(BlockStateProperties.POWERED, true));
        timers.put(pos.immutable(), s.is(BlockTags.WOODEN_BUTTONS) ? 30 : 20);
        click(level, pos, 0.6f);
    }

    /** Passender Vanilla-Klick für Hebel, Knopf, Platte, Komparator oder Fackel. */
    static void click(ClientLevel level, BlockPos pos, float pitch) {
        BlockState s = level.getBlockState(pos);
        Block b = s.getBlock();
        boolean on = pitch > 0.55f;
        String end = on ? ".click_on" : ".click_off";
        String name;
        if (b instanceof ButtonBlock) name = (s.is(BlockTags.WOODEN_BUTTONS) ? "block.wooden_button" : "block.stone_button") + end;
        else if (b instanceof WeightedPressurePlateBlock) name = "block.metal_pressure_plate" + end;
        else if (b instanceof PressurePlateBlock)
            name = (s.is(BlockTags.WOODEN_PRESSURE_PLATES) ? "block.wooden_pressure_plate" : "block.stone_pressure_plate") + end;
        else if (b instanceof ComparatorBlock) name = "block.comparator.click";
        else if (b instanceof RedstoneTorchBlock) name = "block.redstone_torch.burnout";
        else name = "block.lever.click";
        Sounds.block(level, pos, name, 0.5f, b instanceof LeverBlock ? pitch : 1);
    }

    /** building = die Basis baut sich noch auf, dann bleibt alles wie gespeichert. */
    static void tick(ClientLevel level, LocalPlayer player, boolean building) {
        if (building) { touched.clear(); return; }
        if (fresh) init(level);
        stepOnPlate(level, player);
        itemsOnPlates(level);
        if (player.position().distanceToSqr(lastStep) > 0.3) {
            lastStep = player.position();
            if (!player.isCrouching()) vibrate(level, player.blockPosition());
        }
        release(level);
        runDue(level, player);
        if (!touched.isEmpty()) {
            List<BlockPos> changed = new ArrayList<>(touched);
            touched.clear();
            reshape(level, changed);
            wires(level, changed);
            Set<BlockPos> all = new HashSet<>(changed);
            all.addAll(touched); // inklusive gerade geändertem Staub
            components(level, around(all));
        }
        watch(level);
    }

    /** Nach dem Aufbau: gespeicherte Zustände übernehmen, ohne etwas auszulösen. */
    private static void init(ClientLevel level) {
        fresh = false;
        for (BlockPos p : new ArrayList<>(parts)) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof SculkSensorBlock) // gespeicherte Sensoren beginnen in Ruhe
                FakeBase.set(p, s.setValue(BlockStateProperties.SCULK_SENSOR_PHASE, SculkSensorPhase.INACTIVE)
                        .setValue(BlockStateProperties.POWER, 0));
            if (s.getBlock() instanceof ComparatorBlock && level.getBlockEntity(p) instanceof ComparatorBlockEntity be)
                be.setOutputSignal(compare(level, p, s));
            if (s.getBlock() instanceof ObserverBlock)
                seen.put(p, level.getBlockState(p.relative(s.getValue(BlockStateProperties.FACING))));
        }
        touched.clear();
    }

    private static void schedule(BlockPos pos, int ticks) {
        due.putIfAbsent(pos.immutable(), ticks);
    }

    /** Observer und Komparatoren jeden Tick prüfen (auch Behälterinhalte ändern sich). */
    private static void watch(ClientLevel level) {
        for (BlockPos p : watchers) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof ObserverBlock) {
                BlockState now = level.getBlockState(p.relative(s.getValue(BlockStateProperties.FACING)));
                BlockState before = seen.put(p, now);
                if (before != null && before != now && !s.getValue(BlockStateProperties.POWERED)) schedule(p, 2);
            } else if (s.getBlock() instanceof ComparatorBlock
                    && level.getBlockEntity(p) instanceof ComparatorBlockEntity be) {
                int out = compare(level, p, s);
                if (out != be.getOutputSignal() || s.getValue(BlockStateProperties.POWERED) != (out > 0)) schedule(p, 2);
            }
        }
    }

    private static void runDue(ClientLevel level, LocalPlayer player) {
        List<BlockPos> now = new ArrayList<>();
        var it = due.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            e.setValue(e.getValue() - 1);
            if (e.getValue() <= 0) {
                now.add(e.getKey());
                it.remove();
            }
        }
        time++;
        now.sort(Comparator.comparingInt(p -> priority(level, p))); // stabil: sonst gilt die Planungsreihenfolge
        for (BlockPos p : now) {
            // Staub schaltet in Vanilla sofort: der nächste Baustein muss den neuen Stand sehen
            if (!touched.isEmpty()) wires(level, new ArrayList<>(touched));
            BlockState s = level.getBlockState(p);
            Block b = s.getBlock();
            if (b instanceof RedstoneTorchBlock) {
                boolean lit = torchLit(level, p, s);
                Deque<Integer> history = toggles.computeIfAbsent(p, k -> new ArrayDeque<>());
                while (!history.isEmpty() && time - history.peek() > 60) history.poll();
                if (s.getValue(BlockStateProperties.LIT) != lit) {
                    if (lit && history.size() >= 8) { // zu oft geschaltet: Fackel brennt durch
                        click(level, p, 2f);
                        schedule(p, 160);
                        continue;
                    }
                    if (!lit) history.add(time);
                    FakeBase.set(p, s.setValue(BlockStateProperties.LIT, lit));
                }
            } else if (b instanceof RedstoneLampBlock) {
                if (s.getValue(BlockStateProperties.LIT) && !level.hasNeighborSignal(p))
                    FakeBase.set(p, s.setValue(BlockStateProperties.LIT, false));
            } else if (b instanceof RepeaterBlock) {
                if (s.getValue(BlockStateProperties.LOCKED)) continue;
                boolean on = input(level, p, s) > 0, powered = s.getValue(BlockStateProperties.POWERED);
                if (powered && !on) FakeBase.set(p, s.setValue(BlockStateProperties.POWERED, false));
                else if (!powered) {
                    FakeBase.set(p, s.setValue(BlockStateProperties.POWERED, true));
                    if (!on) schedule(p, s.getValue(BlockStateProperties.DELAY) * 2); // kurzer Impuls wird verlängert
                }
            } else if (b instanceof ComparatorBlock && level.getBlockEntity(p) instanceof ComparatorBlockEntity be) {
                int out = compare(level, p, s);
                be.setOutputSignal(out);
                FakeBase.set(p, s.setValue(BlockStateProperties.POWERED, out > 0));
                touched.add(p); // Stärke kann sich ohne Zustandswechsel ändern
            } else if (b instanceof ObserverBlock) {
                boolean on = !s.getValue(BlockStateProperties.POWERED);
                FakeBase.set(p, s.setValue(BlockStateProperties.POWERED, on));
                if (on) schedule(p, 2);
            } else if (b instanceof SculkSensorBlock) {
                SculkSensorPhase phase = s.getValue(BlockStateProperties.SCULK_SENSOR_PHASE);
                if (phase == SculkSensorPhase.ACTIVE) {
                    FakeBase.set(p, s.setValue(BlockStateProperties.SCULK_SENSOR_PHASE, SculkSensorPhase.COOLDOWN)
                            .setValue(BlockStateProperties.POWER, 0));
                    due.put(p, 10);
                } else FakeBase.set(p, s.setValue(BlockStateProperties.SCULK_SENSOR_PHASE, SculkSensorPhase.INACTIVE));
            } else if (b instanceof PistonBaseBlock) {
                piston(level, player, p, s);
            }
        }
    }

    /** Wie in Vanilla: Repeater vor Dioden zuerst, dann ausschaltende, dann die übrigen. */
    private static int priority(ClientLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (!(s.getBlock() instanceof DiodeBlock)) return 0;
        Direction out = s.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite();
        BlockState front = level.getBlockState(p.relative(out));
        if (front.getBlock() instanceof DiodeBlock && front.getValue(BlockStateProperties.HORIZONTAL_FACING) != out)
            return -3;
        if (s.getBlock() instanceof RepeaterBlock) return s.getValue(BlockStateProperties.POWERED) ? -2 : -1;
        return 0;
    }

    private static boolean torchLit(ClientLevel level, BlockPos p, BlockState s) {
        Direction to = s.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                ? s.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite() : Direction.DOWN;
        return !level.hasSignal(p.relative(to), to);
    }

    /** Eingang von Repeater und Komparator; FACING zeigt zur Eingangsseite. */
    private static int input(ClientLevel level, BlockPos p, BlockState s) {
        Direction facing = s.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos from = p.relative(facing);
        int power = level.getSignal(from, facing);
        BlockState back = level.getBlockState(from);
        if (back.getBlock() instanceof RedStoneWireBlock) power = Math.max(power, back.getValue(BlockStateProperties.POWER));
        return Math.min(15, power);
    }

    private static int side(ClientLevel level, BlockPos p, BlockState s, boolean diodesOnly) {
        Direction facing = s.getValue(BlockStateProperties.HORIZONTAL_FACING);
        Direction a = facing.getClockWise(), b = facing.getCounterClockWise();
        return Math.max(level.getControlInputSignal(p.relative(a), a, diodesOnly),
                level.getControlInputSignal(p.relative(b), b, diodesOnly));
    }

    private static int compare(ClientLevel level, BlockPos p, BlockState s) {
        Direction facing = s.getValue(BlockStateProperties.HORIZONTAL_FACING);
        BlockPos from = p.relative(facing);
        int in = input(level, p, s);
        int box = analog(level, from);
        if (box >= 0) in = box;
        else if (in < 15 && solid(level, from)) {
            int behind = analog(level, from.relative(facing));
            if (behind >= 0) in = behind;
        }
        int side = side(level, p, s, false);
        if (s.getValue(BlockStateProperties.MODE_COMPARATOR) == ComparatorMode.SUBTRACT) return Math.max(0, in - side);
        return side > in ? 0 : in;
    }

    /** Füllstand für Komparatoren, -1 wenn der Block keinen hat. */
    private static int analog(ClientLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        Block b = s.getBlock();
        if (b instanceof CopperBulbBlock) return s.getValue(BlockStateProperties.LIT) ? 15 : 0;
        if (b instanceof CrafterBlock) { // zählt belegte Felder
            Container grid = FakeBase.chests.get(p);
            int filled = 0;
            for (int i = 0; grid != null && i < 9; i++) if (!grid.getItem(i).isEmpty()) filled++;
            return filled;
        }
        if (b instanceof ComposterBlock) return s.getValue(BlockStateProperties.LEVEL_COMPOSTER);
        if (b instanceof CakeBlock) return (7 - s.getValue(BlockStateProperties.BITES)) * 2;
        if (!(b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock
                || b instanceof HopperBlock || b instanceof DispenserBlock || b instanceof AbstractFurnaceBlock)) return -1;
        Container box = FakeBase.chests.get(p);
        if (b instanceof ChestBlock && s.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            Container other = FakeBase.chests.get(p.relative(ChestBlock.getConnectedDirection(s)));
            if (box == null && other == null) return 0;
            box = new CompoundContainer(box != null ? box : new SimpleContainer(27),
                    other != null ? other : new SimpleContainer(27));
        }
        return box == null ? 0 : AbstractContainerMenu.getRedstoneSignalFromContainer(box);
    }

    private static boolean pistonPowered(ClientLevel level, BlockPos p, Direction facing) {
        for (Direction d : Direction.values())
            if (d != facing && level.hasSignal(p.relative(d), d)) return true;
        if (level.hasSignal(p, Direction.DOWN)) return true;
        BlockPos above = p.above(); // Quasi-Konnektivität wie in Java
        for (Direction d : Direction.values())
            if (d != Direction.DOWN && level.hasSignal(above.relative(d), d)) return true;
        return false;
    }

    private static void piston(ClientLevel level, LocalPlayer player, BlockPos pos, BlockState s) {
        Direction facing = s.getValue(BlockStateProperties.FACING);
        boolean on = pistonPowered(level, pos, facing);
        if (on == s.getValue(BlockStateProperties.EXTENDED)) return;
        // Kurzer Impuls: Kolben noch beim Ausfahren -> sofort fertig, klebriger Kolben lässt den Block liegen
        boolean early = Anim.finishOf(level, pos);
        boolean sticky = s.is(Blocks.STICKY_PISTON);
        BlockPos front = pos.relative(facing);
        BlockState air = Blocks.AIR.defaultBlockState();
        if (on) {
            if (!push(level, pos, facing, true)) return;
            Anim.slide(level, front, Blocks.PISTON_HEAD.defaultBlockState()
                    .setValue(BlockStateProperties.FACING, facing)
                    .setValue(BlockStateProperties.PISTON_TYPE, sticky ? PistonType.STICKY : PistonType.DEFAULT),
                    facing, true, true, pos);
            FakeBase.set(pos, s.setValue(BlockStateProperties.EXTENDED, true));
        } else {
            // Der Kopf fährt sichtbar in die Basis zurück
            Anim.slide(level, pos, s.setValue(BlockStateProperties.EXTENDED, false), facing, false, true, pos);
            if (level.getBlockState(front).is(Blocks.PISTON_HEAD)) FakeBase.set(front, air);
            BlockPos far = front.relative(facing);
            BlockState t = level.getBlockState(far);
            if (sticky && !early && !t.isAir() && PistonBaseBlock.isPushable(t, level, far, facing.getOpposite(), false, facing)
                    && (t.getPistonPushReaction() == PushReaction.NORMAL || t.getBlock() instanceof PistonBaseBlock))
                push(level, pos, facing, false);
        }
        level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                on ? SoundEvents.PISTON_EXTEND : SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 0.5f, 0.7f, false);
    }

    /**
     * Schiebt oder zieht die ganze Struktur. Die Vanilla-Berechnung kennt Schleim- und Honigblöcke
     * und das Limit von 12 Blöcken. false = blockiert, dann passiert nichts.
     */
    private static boolean push(ClientLevel level, BlockPos pos, Direction facing, boolean extending) {
        PistonStructureResolver resolver = new PistonStructureResolver(level, pos, facing, extending);
        if (!resolver.resolve()) return false;
        Direction dir = resolver.getPushDirection();
        List<BlockPos> from = resolver.getToPush();
        for (BlockPos p : from)
            if (!FakeBase.inside(p) || !FakeBase.inside(p.relative(dir))) return false;
        BlockState air = Blocks.AIR.defaultBlockState();
        for (BlockPos p : resolver.getToDestroy())
            if (FakeBase.inside(p)) FakeBase.set(p, air);
        // erst alle Zustände merken und wegnehmen, damit sich Äste nicht gegenseitig überschreiben
        List<BlockState> states = new ArrayList<>();
        for (BlockPos p : from) states.add(level.getBlockState(p));
        for (BlockPos p : from) FakeBase.set(p, air);
        for (int i = 0; i < from.size(); i++) {
            BlockPos to = from.get(i).relative(dir);
            Anim.slide(level, to, states.get(i), facing, extending, false, pos);
            if (states.get(i).getBlock() instanceof ObserverBlock) { // bewegte Observer geben einen Impuls
                seen.remove(to);
                schedule(to, 5);
            }
        }
        return true;
    }

    private static void stepOnPlate(ClientLevel level, LocalPlayer player) {
        BlockPos pos = player.blockPosition();
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof BasePressurePlateBlock) || !parts.contains(pos)) return;
        BlockState down = s.hasProperty(BlockStateProperties.POWERED)
                ? s.setValue(BlockStateProperties.POWERED, true) : s.setValue(BlockStateProperties.POWER, 1);
        if (down != s) {
            FakeBase.set(pos, down);
            click(level, pos, 0.6f);
        }
        timers.put(pos.immutable(), 10);
    }

    private static void release(ClientLevel level) {
        var it = timers.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            e.setValue(e.getValue() - 1);
            if (e.getValue() > 0) continue;
            BlockPos pos = e.getKey();
            BlockState s = level.getBlockState(pos);
            if (s.getBlock() instanceof ButtonBlock || s.getBlock() instanceof PressurePlateBlock) {
                FakeBase.set(pos, s.setValue(BlockStateProperties.POWERED, false));
                click(level, pos, 0.5f);
            } else if (s.getBlock() instanceof WeightedPressurePlateBlock) {
                FakeBase.set(pos, s.setValue(BlockStateProperties.POWER, 0));
                click(level, pos, 0.5f);
            }
            it.remove();
        }
    }

    /** Staub verbindet sich neu; was seinen Halt verliert, fällt ab. */
    private static void reshape(ClientLevel level, List<BlockPos> changed) {
        Set<BlockPos> near = new HashSet<>();
        for (BlockPos c : changed)
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-1, -1, -1), c.offset(1, 1, 1)))
                if (parts.contains(p)) near.add(p.immutable());
        for (BlockPos p : near) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof PistonHeadBlock) {
                Direction f = s.getValue(BlockStateProperties.FACING);
                BlockState base = level.getBlockState(p.relative(f.getOpposite()));
                if (!(base.getBlock() instanceof PistonBaseBlock && base.getValue(BlockStateProperties.EXTENDED)
                        && base.getValue(BlockStateProperties.FACING) == f))
                    FakeBase.set(p, Blocks.AIR.defaultBlockState());
                continue;
            }
            if (s.getBlock() instanceof PistonBaseBlock && s.getValue(BlockStateProperties.EXTENDED)) {
                BlockState head = level.getBlockState(p.relative(s.getValue(BlockStateProperties.FACING)));
                if (!(head.getBlock() instanceof PistonHeadBlock) && !head.is(Blocks.MOVING_PISTON)) FakeBase.set(p, Blocks.AIR.defaultBlockState());
                continue;
            }
            if (!(s.getBlock() instanceof RedStoneWireBlock) && !(s.getBlock() instanceof NoteBlock)
                    && !attached(s.getBlock())) continue;
            BlockState next = Block.updateFromNeighbourShapes(s, level, p);
            if (next != s) FakeBase.set(p, next);
        }
    }

    private static boolean wire(ClientLevel level, BlockPos p) {
        return level.getBlockState(p).getBlock() instanceof RedStoneWireBlock;
    }

    private static boolean solid(ClientLevel level, BlockPos p) {
        return level.getBlockState(p).isRedstoneConductor(level, p);
    }

    /** Signal, das ein Staub direkt aus Quellen bekommt, also ohne anderen Staub. */
    private static int source(ClientLevel level, BlockPos pos) {
        int power = 0;
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (wire(level, n)) continue;
            power = Math.max(power, level.getBlockState(n).getSignal(level, n, d));
            if (!solid(level, n)) continue;
            for (Direction e : Direction.values()) {
                BlockPos m = n.relative(e);
                if (!wire(level, m)) power = Math.max(power, level.getBlockState(m).getDirectSignal(level, m, e));
            }
        }
        return Math.min(15, power);
    }

    private static int wirePower(Map<BlockPos, Integer> power, BlockPos p) {
        return power.getOrDefault(p, 0) - 1;
    }

    /** Alle Bauteile höchstens zwei Schritte von einer Änderung entfernt. */
    private static Set<BlockPos> around(Collection<BlockPos> changed) {
        Set<BlockPos> near = new LinkedHashSet<>();
        for (BlockPos c : changed)
            for (int x = -2; x <= 2; x++)
                for (int y = -2; y <= 2; y++)
                    for (int z = -2; z <= 2; z++) {
                        if (Math.abs(x) + Math.abs(y) + Math.abs(z) > 2) continue;
                        BlockPos p = c.offset(x, y, z);
                        if (parts.contains(p)) near.add(p);
                    }
        return near;
    }

    /** Rechnet nur die Staubnetze neu, die an eine Änderung grenzen. */
    private static void wires(ClientLevel level, Collection<BlockPos> changed) {
        Map<BlockPos, Integer> power = new HashMap<>();
        Deque<BlockPos> open = new ArrayDeque<>();
        Set<BlockPos> network = new HashSet<>();
        for (BlockPos p : around(changed)) if (wire(level, p) && network.add(p)) open.add(p);
        while (!open.isEmpty()) {
            BlockPos p = open.poll();
            for (Direction d : Direction.Plane.HORIZONTAL)
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos n = p.relative(d).above(dy);
                    if (parts.contains(n) && wire(level, n) && network.add(n)) open.add(n);
                }
        }
        for (BlockPos p : network) power.put(p, source(level, p));
        for (boolean again = true; again; ) {
            again = false;
            for (var e : power.entrySet()) {
                BlockPos p = e.getKey();
                int best = e.getValue();
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos n = p.relative(d);
                    best = Math.max(best, wirePower(power, n));
                    if (solid(level, n)) {
                        if (!solid(level, p.above())) best = Math.max(best, wirePower(power, n.above()));
                    } else best = Math.max(best, wirePower(power, n.below()));
                }
                if (best != e.getValue()) { e.setValue(best); again = true; }
            }
        }
        power.forEach((p, value) -> {
            BlockState s = level.getBlockState(p);
            if (s.getValue(BlockStateProperties.POWER) != value.intValue())
                FakeBase.set(p, s.setValue(BlockStateProperties.POWER, value));
        });
    }

    private static void components(ClientLevel level, Set<BlockPos> area) {
        Map<BlockPos, BlockState> next = new HashMap<>();
        List<BlockPos> ignite = new ArrayList<>();
        for (BlockPos p : area) {
            BlockState s = level.getBlockState(p);
            Block b = s.getBlock();
            if (b instanceof TntBlock) {
                if (level.hasNeighborSignal(p)) ignite.add(p);
            } else if (b instanceof NoteBlock) {
                // der Zustandswechsel ist wichtig: Observer reagieren darauf
                boolean on = level.hasNeighborSignal(p);
                if (s.getValue(BlockStateProperties.POWERED) != on) {
                    next.put(p, s.setValue(BlockStateProperties.POWERED, on));
                    if (on) note(level, p, s);
                }
            } else if (b instanceof BellBlock) {
                boolean on = level.hasNeighborSignal(p);
                if (s.getValue(BlockStateProperties.POWERED) != on) {
                    next.put(p, s.setValue(BlockStateProperties.POWERED, on));
                    if (on) ring(level, p, s);
                }
            } else if (b instanceof PoweredRailBlock) {
                boolean on = railPowered(level, p);
                if (s.getValue(BlockStateProperties.POWERED) != on) next.put(p, s.setValue(BlockStateProperties.POWERED, on));
            } else if (b instanceof CopperBulbBlock) {
                boolean on = level.hasNeighborSignal(p);
                if (s.getValue(BlockStateProperties.POWERED) != on) {
                    BlockState flipped = s.setValue(BlockStateProperties.POWERED, on);
                    if (on) flipped = flipped.cycle(BlockStateProperties.LIT);
                    next.put(p, flipped);
                }
            } else if (b instanceof RedstoneTorchBlock) {
                if (s.getValue(BlockStateProperties.LIT) != torchLit(level, p, s)) schedule(p, 2);
            } else if (b instanceof RedstoneLampBlock) {
                boolean on = level.hasNeighborSignal(p);
                if (on && !s.getValue(BlockStateProperties.LIT)) next.put(p, s.setValue(BlockStateProperties.LIT, true));
                else if (!on && s.getValue(BlockStateProperties.LIT)) schedule(p, 4);
            } else if (b instanceof RepeaterBlock) {
                // nur Repeater und Komparatoren von der Seite sperren
                boolean locked = side(level, p, s, true) > 0;
                if (s.getValue(BlockStateProperties.LOCKED) != locked)
                    next.put(p, s.setValue(BlockStateProperties.LOCKED, locked));
                if (!locked && s.getValue(BlockStateProperties.POWERED) != (input(level, p, s) > 0))
                    schedule(p, s.getValue(BlockStateProperties.DELAY) * 2);
            } else if (b instanceof PistonBaseBlock) {
                if (s.getValue(BlockStateProperties.EXTENDED)
                        != pistonPowered(level, p, s.getValue(BlockStateProperties.FACING))) schedule(p, 1);
            } else if (b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock) {
                boolean on = level.hasNeighborSignal(p);
                if (b instanceof DoorBlock) {
                    boolean lower = s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER;
                    on |= level.hasNeighborSignal(lower ? p.above() : p.below());
                }
                if (s.getValue(BlockStateProperties.POWERED) != on)
                {
                    next.put(p, s.setValue(BlockStateProperties.POWERED, on).setValue(BlockStateProperties.OPEN, on));
                    if (s.getValue(BlockStateProperties.OPEN) != on
                            && !(b instanceof DoorBlock && s.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER))
                        Sounds.door(level, p, s, on);
                }
            }
        }
        next.forEach(FakeBase::set);
        for (BlockPos p : ignite) Explosions.prime(level, p, 80);
    }
}

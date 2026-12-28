package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Vanilla-Sounds über ihren Namen, nur lokal. */
final class Sounds {
    static void play(ClientLevel level, Vec3 at, String name, float volume, float pitch) {
        SoundEvent sound = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("minecraft", name));
        SoundSource source = name.startsWith("block.") ? SoundSource.BLOCKS : SoundSource.PLAYERS;
        level.playLocalSound(at.x, at.y, at.z, sound, source, volume, pitch, false);
    }

    static void block(ClientLevel level, BlockPos pos, String name, float volume, float pitch) {
        play(level, Vec3.atCenterOf(pos), name, volume, pitch);
    }

    static void place(ClientLevel level, BlockPos pos, BlockState state) {
        SoundType type = state.getSoundType();
        level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, type.getPlaceSound(),
                SoundSource.BLOCKS, (type.getVolume() + 1) / 2, type.getPitch() * 0.8f, false);
    }

    static void hit(ClientLevel level, BlockPos pos, BlockState state) {
        SoundType type = state.getSoundType();
        level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, type.getHitSound(),
                SoundSource.BLOCKS, (type.getVolume() + 1) / 8, type.getPitch() * 0.5f, false);
    }

    /** Tür, Falltür oder Zauntor. */
    static void door(ClientLevel level, BlockPos pos, BlockState state, boolean open) {
        Block b = state.getBlock();
        String id = BuiltInRegistries.BLOCK.getKey(b).getPath();
        String kind = b instanceof DoorBlock ? "door" : b instanceof TrapDoorBlock ? "trapdoor" : "fence_gate";
        String material = id.startsWith("iron") ? "iron_" : id.contains("copper") ? "copper_"
                : id.startsWith("bamboo") ? "bamboo_wood_" : id.startsWith("cherry") ? "cherry_wood_"
                : id.startsWith("crimson") || id.startsWith("warped") ? "nether_wood_"
                : kind.equals("fence_gate") ? "" : "wooden_";
        block(level, pos, "block." + material + kind + (open ? ".open" : ".close"), 1, 0.95f);
    }
}

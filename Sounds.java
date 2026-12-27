package dev.fakebase;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Spielt Vanilla-Sounds über ihren Namen, nur lokal. */
final class Sounds {
    static void play(ClientLevel level, Vec3 at, String name, float volume, float pitch) {
        SoundEvent sound = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("minecraft", name));
        level.playLocalSound(at.x, at.y, at.z, sound, SoundSource.PLAYERS, volume, pitch, false);
    }
}

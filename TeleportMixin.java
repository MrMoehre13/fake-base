package dev.fakebase.mixin;

import dev.fakebase.FakeBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class TeleportMixin {
    @Inject(method = "handleMovePlayer", at = @At("HEAD"))
    private void fakebase$leave(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) FakeBase.disable(Minecraft.getInstance(), "Teleport");
    }
}

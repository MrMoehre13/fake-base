package dev.fakebase.mixin;

import dev.fakebase.FakeBase;
import dev.fakebase.Survival;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class HealthMixin {
    @Inject(method = "handleSetHealth", at = @At("HEAD"), cancellable = true)
    private void fakebase$health(ClientboundSetHealthPacket packet, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread() && FakeBase.active
                && Survival.serverHealth(packet.getHealth(), packet.getFood(), packet.getSaturation())) ci.cancel();
    }

    @Inject(method = "handleDamageEvent", at = @At("HEAD"))
    private void fakebase$hit(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread() && mc.player != null && packet.entityId() == mc.player.getId())
            FakeBase.disable(mc, "Treffer");
    }
}

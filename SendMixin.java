package dev.fakebase.mixin;

import dev.fakebase.FakeBase;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientCommonPacketListenerImpl.class)
public class SendMixin {
    @Inject(method = "send", at = @At("HEAD"), cancellable = true)
    private void fakebase$hold(Packet<?> p, CallbackInfo ci) {
        if (FakeBase.active && (p instanceof ServerboundMovePlayerPacket
                || p instanceof ServerboundPlayerInputPacket
                || p instanceof ServerboundPlayerCommandPacket
                || p instanceof ServerboundPlayerActionPacket
                || p instanceof ServerboundUseItemOnPacket
                || p instanceof ServerboundUseItemPacket
                || p instanceof ServerboundInteractPacket
                || p instanceof ServerboundSwingPacket
                || p instanceof ServerboundPlayerAbilitiesPacket
                || p instanceof ServerboundContainerClickPacket
                || p instanceof ServerboundContainerClosePacket
                || p instanceof ServerboundContainerButtonClickPacket
                || p instanceof ServerboundSetCreativeModeSlotPacket
                || p instanceof ServerboundSetCarriedItemPacket
                || p instanceof ServerboundPlaceRecipePacket
                || p instanceof ServerboundRenameItemPacket
                || p instanceof ServerboundSignUpdatePacket
                || p instanceof ServerboundEditBookPacket
                || p instanceof ServerboundPickItemFromBlockPacket
                || p instanceof ServerboundContainerSlotStateChangedPacket)) {
            ci.cancel();
        }
    }
}

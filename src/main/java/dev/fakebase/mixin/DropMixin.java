package dev.fakebase.mixin;

import dev.fakebase.Drops;
import dev.fakebase.FakeBase;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LocalPlayer.class)
public class DropMixin {
    @Inject(method = "drop", at = @At("HEAD"))
    private void fakebase$drop(boolean all, CallbackInfoReturnable<Boolean> cir) {
        if (FakeBase.active) Drops.thrown((LocalPlayer) (Object) this, all);
    }
}

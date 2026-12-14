package dev.abyss.parkour.mixin;

import com.pla.spiral_abyss.world.ArenaSession;
import dev.abyss.parkour.Parkour;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ArenaSession.class, remap = false)
abstract class ArenaSessionMixin {
    // The native lastSafe cache would otherwise turn every platform into a checkpoint.
    @Inject(method = "containPlayer", at = @At("HEAD"), cancellable = true)
    private void parkour$contain(ServerPlayer player, CallbackInfo ci) {
        if (Parkour.contain((ArenaSession)(Object)this, player)) ci.cancel();
    }

    @Inject(method = "remove", at = @At("HEAD"))
    private void parkour$leave(UUID id, CallbackInfo ci) {
        Parkour.leave((ArenaSession)(Object)this, id);
    }
}

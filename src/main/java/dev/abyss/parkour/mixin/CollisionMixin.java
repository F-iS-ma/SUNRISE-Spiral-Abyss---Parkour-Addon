package dev.abyss.parkour.mixin;

import dev.abyss.parkour.Parkour;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Entity.class, remap = false)
abstract class CollisionMixin {
    @Inject(method = {"push(Lnet/minecraft/world/entity/Entity;)V", "m_7334_(Lnet/minecraft/world/entity/Entity;)V"},
            at = @At("HEAD"), cancellable = true, require = 1)
    private void parkour$push(Entity other, CallbackInfo ci) {
        if ((Object)this instanceof ServerPlayer a && other instanceof ServerPlayer b &&
                Parkour.noCollision(a, b)) ci.cancel();
    }
}

package dev.abyss.parkour.mixin;

import com.pla.spiral_abyss.encounter.RewardPreviews;
import com.pla.spiral_abyss.encounter.data.FloorCatalog;
import com.pla.spiral_abyss.network.AbyssNetwork;
import dev.abyss.parkour.Parkour;
import dev.abyss.parkour.config.Config;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Mixin(value = AbyssNetwork.class, remap = false)
abstract class FloorPreviewMixin {
    @Inject(method = "previews", at = @At("RETURN"), cancellable = true)
    private static void parkour$previews(ServerPlayer player,
            CallbackInfoReturnable<List<AbyssNetwork.FloorPreview>> ci) {
        var config = Parkour.snapshot();
        if (config == null || config.assignments().isEmpty()) return;
        var previews = new ArrayList<>(ci.getReturnValue());
        var catalog = FloorCatalog.snapshot().floors();
        var rewards = new RewardPreviews(player.serverLevel().getServer());
        for (int i = 0; i < previews.size(); i++) {
            var preview = previews.get(i);
            var floor = catalog.get(preview.floor());
            if (!Parkour.assigned(config, floor)) continue;
            var waves = new ArrayList<AbyssNetwork.WavePreview>();
            for (var wave : preview.waves()) {
                var pool = config.assignments().get(new Config.Slot(preview.floor(), wave.wave()));
                List<Component> goals;
                if (pool.courses().size() == 1) {
                    var course = config.courses().get(pool.courses().get(0));
                    goals = List.of(Component.translatable("parkour.course", course.displayName()),
                            Component.translatable("parkour.two", course.stars().twoSeconds()),
                            Component.translatable("parkour.three", course.stars().threeSeconds()));
                } else goals = List.of(Component.translatable("parkour.random"));
                waves.add(new AbyssNetwork.WavePreview(wave.wave(), wave.stars(), List.of(), goals));
            }
            previews.set(i, new AbyssNetwork.FloorPreview(preview.floor(), waves,
                    rewards.floor(floor.rewards(), Set.of())));
        }
        ci.setReturnValue(previews);
    }
}

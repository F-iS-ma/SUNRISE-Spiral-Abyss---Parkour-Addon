package dev.abyss.parkour.mixin;

import com.pla.spiral_abyss.encounter.FloorController;
import com.pla.spiral_abyss.encounter.WaveChallenges;
import com.pla.spiral_abyss.encounter.FloorClock;
import com.pla.spiral_abyss.encounter.data.FloorCatalog;
import com.pla.spiral_abyss.network.AbyssNetwork;
import java.util.function.Supplier;
import com.pla.spiral_abyss.encounter.data.FloorDefinition;
import com.pla.spiral_abyss.world.ArenaSession;
import dev.abyss.parkour.Parkour;
import dev.abyss.parkour.config.Config;
import dev.abyss.parkour.core.WaveProgress;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = FloorController.class, remap = false)
abstract class FloorControllerMixin {
    @Shadow @Final private ArenaSession session;
    @Shadow @Final private int[] attemptStars;
    @Shadow private FloorDefinition floor;
    @Shadow private int waveIndex;
    @Shadow private int waveEnemies;
    @Shadow @Final private FloorClock clock;
    @Shadow @Final private Supplier<FloorCatalog.Snapshot> catalog;
    @Shadow private FloorController.State state;
    @Shadow private int delayTicks;
    @Shadow private void complete() { throw new AssertionError(); }
    @Shadow private void fail(String reason) { throw new AssertionError(); }

    @Unique private Config parkour$config;
    @Unique private boolean parkour$running;
    @Unique private int parkour$checkedWave = -1;

    @Inject(method = "start", at = @At("HEAD"), cancellable = true)
    private void parkour$guardPreview(ServerPlayer player, Vec3 key, CallbackInfoReturnable<Boolean> ci) {
        if (Parkour.previewing(session)) ci.setReturnValue(false);
    }

    // startWave is called once per wave, including an unmodified first combat wave.
    @Inject(method = "startWave", at = @At("HEAD"))
    private void parkour$freeze(ServerPlayer player, CallbackInfoReturnable<Boolean> ci) {
        if (!session.endless() && waveIndex == 0) {
            parkour$config = Parkour.snapshot();
            parkour$checkedWave = -1;
        }
    }

    // Still inside startWave's try/catch. A placement error goes through fail("spawn_failed").
    @Inject(method = "spawnStage", at = @At("HEAD"), cancellable = true)
    private void parkour$spawn(ServerPlayer target, CallbackInfo ci) {
        if (session.endless() || parkour$config == null || parkour$checkedWave == waveIndex) return;
        parkour$checkedWave = waveIndex;
        if (Parkour.begin(session, parkour$config, floor, waveIndex)) {
            parkour$running = true;
            waveEnemies = 0;
            ci.cancel();
        }
    }

    @Inject(method = "hudStatus", at = @At("RETURN"), cancellable = true)
    private void parkour$hud(ServerPlayer viewer, CallbackInfoReturnable<AbyssNetwork.EncounterStatus> ci) {
        var status = ci.getReturnValue();
        if (session.endless() || !status.active()) return;
        boolean ready = status.preparing();
        if (ready ? Parkour.assigned(Parkour.snapshot(), catalog.get().floors().get(status.floor()))
                : Parkour.assigned(parkour$config, floor)) {
            ci.setReturnValue(Parkour.hud(session, status, ready ? 0 : attemptStars[waveIndex]));
        }
    }

    // Native abandonment and peaceful-mode checks have already run. Spend only playable ticks.
    @Inject(method = "tick", cancellable = true, at = @At(value = "INVOKE",
            target = "Lcom/pla/spiral_abyss/encounter/FloorClock;tick(Z)Z"))
    private void parkour$step(CallbackInfo ci) {
        if (!parkour$running) return;
        ci.cancel();
        if (!Parkour.transitioning(session) && clock.tick(true)) {
            parkour$running = false;
            fail("time_up");
            return;
        }
        var outcome = Parkour.tick(session);
        WaveProgress.Result result = outcome.result();
        if (result == WaveProgress.Result.RUNNING) return;
        parkour$running = false;
        if (result != WaveProgress.Result.FINISHED) {
            fail(result == WaveProgress.Result.TIMEOUT ? "time_up" :
                    result == WaveProgress.Result.NO_PARTY ? "abandoned" : "spawn_failed");
            return;
        }
        // Only a successfully restored course can reach the original reward path.
        attemptStars[waveIndex] = outcome.stars();
        if (waveIndex + 1 == floor.waves().size()) {
            parkour$config = null;
            complete();
        } else {
            state = FloorController.State.BETWEEN_WAVES;
            delayTicks = WaveChallenges.TRANSITION_TICKS;
            session.reviveForNextWave();
        }
    }

    @Inject(method = "cleanup", at = @At("HEAD"))
    private void parkour$close(CallbackInfo ci) {
        parkour$running = false;
        parkour$config = null;
        Parkour.close(session);
    }
}

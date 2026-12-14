package dev.abyss.parkour.mixin;

import com.pla.spiral_abyss.encounter.FloorController;
import com.pla.spiral_abyss.encounter.WaveChallenges;
import com.pla.spiral_abyss.encounter.challenge.ChallengeTracker;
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
    @Shadow private ChallengeTracker challengeTracker;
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

    // The original deadline, abandonment and challenge updates have already run.
    @Inject(method = "tick", cancellable = true, at = @At(value = "INVOKE",
            target = "Lcom/pla/spiral_abyss/encounter/EncounterReinforcements;discover(Ljava/util/UUID;Ljava/util/function/Consumer;)V"))
    private void parkour$step(CallbackInfo ci) {
        if (!parkour$running) return;
        ci.cancel();
        WaveProgress.Result result = Parkour.tick(session);
        if (result == WaveProgress.Result.RUNNING) return;
        parkour$running = false;
        if (result != WaveProgress.Result.FINISHED) {
            fail(result == WaveProgress.Result.TIMEOUT ? "time_up" :
                    result == WaveProgress.Result.NO_PARTY ? "abandoned" : "spawn_failed");
            return;
        }
        // 1.0.9 has no completeWave API. Use the original tracker, transition and finalizer.
        attemptStars[waveIndex] = challengeTracker.stars();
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

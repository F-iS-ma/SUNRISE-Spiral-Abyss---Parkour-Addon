package dev.abyss.parkour;

import dev.abyss.parkour.config.Settings;
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import java.util.UUID;

/** Keep timed effects on the player so duration, upgrades and expiry still belong to Minecraft. */
final class Movement {
    private final ServerPlayer player;
    private final Settings settings;
    private static final UUID SPEED_MASK = UUID.fromString("2694c20e-b22f-4567-a178-1608daf9654a");
    private boolean sentFlight, hidJump;
    private int age;

    Movement(ServerPlayer player, Settings settings) {
        this.player = player;
        this.settings = settings;
    }

    void enforce() {
        var abilities = player.getAbilities();
        if (!settings.allowFlight() && (abilities.flying || abilities.mayfly && age % 20 == 0)) {
            abilities.flying = false;
            boolean mayfly = abilities.mayfly;
            try {
                abilities.mayfly = false;
                player.connection.send(new ClientboundPlayerAbilitiesPacket(abilities));
                sentFlight = true;
            } finally { abilities.mayfly = mayfly; }
        }
        if (!settings.allowElytra() && player.isFallFlying()) player.stopFallFlying();
        if (!settings.allowJumpBoost() && player.hasEffect(MobEffects.JUMP) && (!hidJump || age % 10 == 0)) {
            player.connection.send(new ClientboundRemoveMobEffectPacket(player.getId(), MobEffects.JUMP));
            hidJump = true;
        }
        if (!settings.allowSpeed()) {
            var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
            var base = MobEffects.MOVEMENT_SPEED.getAttributeModifiers().get(Attributes.MOVEMENT_SPEED);
            if (speed != null && base != null) {
                var actual = speed.getModifier(base.getId());
                var mask = speed.getModifier(SPEED_MASK);
                // Neutralize only Speed's multiplier. The effect and its original modifier remain intact.
                double factor = actual != null && player.hasEffect(MobEffects.MOVEMENT_SPEED)
                        && actual.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL
                        && actual.getAmount() > 0 ? 1.0 / (1.0 + actual.getAmount()) - 1.0 : 0;
                if (mask != null && factor != mask.getAmount()) speed.removeModifier(SPEED_MASK);
                if (factor != 0 && (mask == null || factor != mask.getAmount()))
                    speed.addTransientModifier(new AttributeModifier(SPEED_MASK, "Parkour Speed adjustment",
                            factor, AttributeModifier.Operation.MULTIPLY_TOTAL));
            }
        }
        age++;
    }

    void release() {
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (!settings.allowSpeed() && speed != null) speed.removeModifier(SPEED_MASK);
        if (player.hasDisconnected()) return;
        if (sentFlight) player.onUpdateAbilities();
        var jump = player.getEffect(MobEffects.JUMP);
        if (hidJump && jump != null)
            player.connection.send(new ClientboundUpdateMobEffectPacket(player.getId(), jump));
    }
}

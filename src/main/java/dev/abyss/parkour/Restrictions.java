package dev.abyss.parkour;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Items;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = Parkour.ID)
public final class Restrictions {
    private static Round round(Entity entity) {
        return entity instanceof ServerPlayer player ? Parkour.playing(player) : null;
    }

    @SubscribeEvent
    public static void place(BlockEvent.EntityPlaceEvent event) {
        Round round = round(event.getEntity());
        if (round != null && (round.transitioning() || !round.settings.allowPlace() || !round.terrain.includes(event.getPos())))
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void destroy(BlockEvent.BreakEvent event) {
        Round round = round(event.getPlayer());
        if (round != null && (round.transitioning() || !round.settings.allowBreak() || !round.terrain.includes(event.getPos())))
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void item(PlayerInteractEvent.RightClickItem event) { checkItem(event); }

    @SubscribeEvent
    public static void block(PlayerInteractEvent.RightClickBlock event) { checkItem(event); }

    private static void checkItem(PlayerInteractEvent event) {
        Round round = round(event.getEntity());
        if (round == null) return;
        var stack = event.getItemStack();
        if (!round.settings.allowPlace() && (stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE)
                || stack.is(Items.TNT))) event.setCanceled(true);
        if (!round.settings.allowPearls() && stack.is(Items.ENDER_PEARL)) event.setCanceled(true);
        for (var key : round.settings.blockedItems()) {
            if (key.startsWith("#") ? stack.is(TagKey.create(Registries.ITEM, new ResourceLocation(key.substring(1))))
                    : key.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())) {
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void teleport(EntityTeleportEvent event) {
        Round round = round(event.getEntity());
        if (round == null) return;
        if (event instanceof EntityTeleportEvent.EnderPearl ? !round.settings.allowPearls()
                : !round.settings.allowTeleport()) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void jump(LivingEvent.LivingJumpEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Round round = Parkour.playing(player);
        if (round != null && !round.settings.allowJumpBoost() && player.hasEffect(MobEffects.JUMP)) {
            var v = player.getDeltaMovement();
            if (v.y > 0.42) player.setDeltaMovement(v.x, 0.42, v.z);
        }
    }

    @SubscribeEvent
    public static void fall(LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Round round = Parkour.playing(player);
        if (round != null && (round.transitioning() || !round.settings.allowFallDamage() || round.falling(player)))
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void damage(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Round round = Parkour.playing(player);
        if (round == null) return;
        if (event.getSource().is(DamageTypes.FELL_OUT_OF_WORLD) || event.getSource().is(DamageTypeTags.IS_FALL)
                && (round.transitioning() || !round.settings.allowFallDamage() || round.falling(player))) event.setCanceled(true);
    }
}

package dev.abyss.parkour.config;

import com.electronwill.nightconfig.toml.TomlParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public record Settings(boolean allowBossReplacement, boolean rerollOnRetry,
                       boolean allowPlace, boolean allowBreak, boolean allowFlight, boolean allowElytra,
                       boolean allowPearls, boolean allowTeleport, boolean allowCollision, boolean allowFallDamage,
                       boolean allowJumpBoost, boolean allowSpeed, List<String> blockedItems) {
    private static final Pattern ITEM = Pattern.compile("#?[a-z0-9_.-]+:[a-z0-9_./-]+");

    public Settings {
        blockedItems = List.copyOf(blockedItems);
    }

    static Settings parse(String text) {
        var fields = new TomlParser().parse(text).valueMap();
        if (!(fields.remove("blocked_items") instanceof List<?> entries))
            throw new IllegalArgumentException("blocked_items must be an array of item IDs or #tags");
        var items = new ArrayList<String>();
        for (var entry : entries) {
            if (!(entry instanceof String id) || !ITEM.matcher(id).matches())
                throw new IllegalArgumentException("blocked_items[" + items.size() + "] invalid ID or #tag " + entry);
            items.add(id);
        }
        var settings = new Settings(flag(fields, "allow_boss_replacement"), flag(fields, "reroll_on_retry"),
                flag(fields, "allow_place"), flag(fields, "allow_break"), flag(fields, "allow_flight"),
                flag(fields, "allow_elytra"), flag(fields, "allow_pearls"), flag(fields, "allow_teleport"),
                flag(fields, "allow_collision"), flag(fields, "allow_fall_damage"), flag(fields, "allow_jump_boost"),
                flag(fields, "allow_speed"), items);
        if (!fields.isEmpty()) throw new IllegalArgumentException("unknown setting " + fields.keySet());
        return settings;
    }

    private static boolean flag(Map<String, Object> fields, String field) {
        if (fields.remove(field) instanceof Boolean value) return value;
        throw new IllegalArgumentException(field + " must be true or false");
    }
}

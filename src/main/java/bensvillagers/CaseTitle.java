package bensvillagers;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;

import net.minecraft.network.chat.Component;

/**
 * What the inspector calls a case: by how they died, their trade, where and at what hour.
 *
 * @param name  which title, as "zombie.3"
 * @param place where it happened, as "moor"
 * @param hour  as "midnight", or "-" where that wasn't written down
 */
record CaseTitle(String name, String place, String hour) {
    /** How many titles there are of each kind. Besides those for the cause there are some for any case. */
    static final Map<String, Integer> TITLES = Map.ofEntries(Map.entry("any", 8), Map.entry("place", 6), Map.entry("hour", 5), 
            Map.entry("fell", 6), Map.entry("drowned", 6), Map.entry("zombie", 8), Map.entry("turned", 5), 
            Map.entry("raid", 6), Map.entry("lava", 5), Map.entry("lightning", 5), Map.entry("player", 6), Map.entry("other", 4));

    /** One at random, of those the fewest other cases have. Half of the time it is one for the cause, where there are any left. */
    static CaseTitle choose(Death.Cause cause, String place, String hour, Collection<CaseTitle> others, RandomGenerator random) {
        List<String> own = names(cause.name().toLowerCase(java.util.Locale.ROOT)), any = new ArrayList<>(names("any"));
        any.addAll(names("place"));
        if (!hour.equals("-")) any.addAll(names("hour"));
        List<String> first = random.nextBoolean() ? own : any, second = first == own ? any : own;
        for (int uses = 0; ; uses++) {
            for (List<String> names : List.of(first, second)) {
                int most = uses;
                List<String> fresh = names.stream()
                        .filter(name -> others.stream().filter(other -> other.name.equals(name)).count() <= most).toList();
                if (!fresh.isEmpty()) return new CaseTitle(fresh.get(random.nextInt(fresh.size())), place, hour);
            }
        }
    }

    private static List<String> names(String kind) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < TITLES.get(kind); i++) names.add(kind + "." + i);
        return names;
    }

    static String hourAt(long time) {
        long t = Math.floorMod(time, 24000L);
        return t < 1500 || t >= 22500 ? "dawn" : t < 4500 ? "morning" : t < 7500 ? "noon" : t < 11000 ? "afternoon"
                : t < 13500 ? "dusk" : t < 16500 ? "evening" : "midnight";
    }

    /** @param biome the name of the biome, as "old_growth_pine_taiga", also one of another mod */
    static String placeIn(String biome, boolean underground) {
        if (underground || has(biome, "cave", "deep_dark")) return "cavern";
        if (has(biome, "river")) return "river";
        if (has(biome, "ocean")) return "sea";
        if (has(biome, "beach", "shore")) return "shore";
        if (has(biome, "swamp", "bog", "marsh")) return "fen";
        if (has(biome, "desert", "dune")) return "sands";
        if (has(biome, "badlands", "canyon")) return "canyon";
        if (has(biome, "peak", "hills", "slope", "mountain")) return "heights";
        if (has(biome, "taiga", "pine")) return "pines";
        if (has(biome, "snow", "ice", "frozen")) return "snow";
        if (has(biome, "savanna")) return "grassland";
        if (has(biome, "jungle")) return "jungle";
        if (has(biome, "forest", "wood", "grove", "garden")) return "wood";
        return "moor";
    }

    private static boolean has(String biome, String... words) {
        for (String word : words) if (biome.contains(word)) return true;
        return false;
    }

    Component text(Component trade) {
        return Component.translatable("case.bens-villagers." + name, trade, Component.translatable("case.bens-villagers.at." + place),
                hour.equals("-") ? "" : Component.translatable("case.bens-villagers.time." + hour));
    }

    String write() {
        return name + "," + place + "," + hour;
    }

    /** @return null for one that isn't known, which then gets a new title */
    static CaseTitle read(String line) {
        String[] f = line.split(",", -1);
        int dot = f[0].indexOf('.');
        if (f.length != 3 || dot < 0) return null;
        try {
            return Integer.parseInt(f[0].substring(dot + 1)) < TITLES.getOrDefault(f[0].substring(0, dot), 0) ? new CaseTitle(f[0], f[1], f[2]) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

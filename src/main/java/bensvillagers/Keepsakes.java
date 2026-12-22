package bensvillagers;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What each villager leaves behind: one of the things of their job, with a ribbon in one of these colors. */
final class Keepsakes {
    private static final List<String> NO_JOB = List.of("bowl", "berries", "stick");
    /** Every one has a model in models/item/keepsake and a name in the language file. */
    static final Map<String, List<String>> THINGS = Map.ofEntries(
            Map.entry("minecraft:none", NO_JOB),
            Map.entry("minecraft:nitwit", List.of("cookie", "egg", "slimeball")),
            Map.entry("minecraft:farmer", List.of("hoe", "bread", "carrot", "wheat")),
            Map.entry("minecraft:fisherman", List.of("fishing_rod", "cod", "shell", "salmon")),
            Map.entry("minecraft:fletcher", List.of("bow", "arrow", "flint")),
            Map.entry("minecraft:librarian", List.of("book", "book_and_quill", "lantern")),
            Map.entry("minecraft:cartographer", List.of("map", "compass", "globe")),
            Map.entry("minecraft:cleric", List.of("bottle", "lapis", "pearl")),
            Map.entry("minecraft:armorer", List.of("helmet", "chestplate", "boots")),
            Map.entry("minecraft:weaponsmith", List.of("sword", "axe", "stone_sword")),
            Map.entry("minecraft:toolsmith", List.of("pickaxe", "shovel", "lighter")),
            Map.entry("minecraft:butcher", List.of("porkchop", "stew", "chicken")),
            Map.entry("minecraft:leatherworker", List.of("saddle", "leather", "hide")),
            Map.entry("minecraft:mason", List.of("brick", "clay", "quartz")),
            Map.entry("minecraft:shepherd", List.of("shears", "painting", "string")),
            Map.entry("bens-villagers:registrar", List.of("name_tag", "feather", "paper")),
            Map.entry("bens-villagers:witch_doctor", List.of("bone", "amethyst", "wart")),
            Map.entry("bens-villagers:inspector", List.of("spyglass", "clock", "horn")));
    private static final int[] RIBBONS = {0xB02E26, 0xF9801D, 0xFED83D, 0x80C71F, 0x5E7C16, 0x169C9C, 0x3AB3DA, 0x3C44AA,
            0x8932B8, 0xC74EBD, 0xF38BAA, 0xF9FFFE};

    private Keepsakes() {}

    /** The same villager always leaves the same thing. */
    static String thing(UUID villager, String profession) {
        List<String> things = THINGS.getOrDefault(profession, NO_JOB);
        return things.get(Math.floorMod(villager.hashCode(), things.size()));
    }

    static int ribbon(UUID villager) {
        return 0xFF000000 | RIBBONS[Math.floorMod(villager.hashCode() / 64, RIBBONS.length)];
    }
}

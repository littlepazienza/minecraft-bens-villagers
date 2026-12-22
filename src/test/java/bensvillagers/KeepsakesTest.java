package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class KeepsakesTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets/bens-villagers");

    @Test
    void everyThingHasAModelAndAName() throws Exception {
        String names = Files.readString(ASSETS.resolve("lang/en_us.json")), item = Files.readString(ASSETS.resolve("items/keepsake.json"));
        Set<String> seen = new HashSet<>();
        for (List<String> things : Keepsakes.THINGS.values()) {
            assertTrue(things.size() >= 3);
            for (String thing : things) {
                assertTrue(seen.add(thing), thing + " belongs to one job only");
                assertTrue(Files.exists(ASSETS.resolve("models/item/keepsake/" + thing + ".json")), thing);
                assertTrue(names.contains("\"keepsake.bens-villagers." + thing + "\""), thing);
                assertTrue(item.contains("\"when\": \"" + thing + "\""), thing);
            }
        }
    }

    @Test
    void differsBetweenVillagersButNotForOne() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            UUID id = new UUID(i * 0x9E3779B97F4A7C15L, i * 31L);
            String thing = Keepsakes.thing(id, "minecraft:farmer");
            assertEquals(thing, Keepsakes.thing(id, "minecraft:farmer"));
            seen.add(thing + Keepsakes.ribbon(id));
        }
        assertEquals(4 * 12, seen.size());
        assertTrue(Keepsakes.THINGS.get("minecraft:none").contains(Keepsakes.thing(UUID.randomUUID(), "somemod:baker")));
    }
}

package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CaseTitleTest {
    @TempDir Path dir;

    @Test
    void everyTitlePlaceAndHourHasItsWords() throws Exception {
        JsonObject words;
        try (var in = CaseTitleTest.class.getResourceAsStream("/assets/bens-villagers/lang/en_us.json")) {
            words = JsonParser.parseString(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        }
        for (Death.Cause cause : Death.Cause.values()) assertTrue(CaseTitle.TITLES.containsKey(cause.name().toLowerCase()), cause.name());
        CaseTitle.TITLES.forEach((kind, count) -> {
            for (int i = 0; i < count; i++) {
                String title = words.get("case.bens-villagers." + kind + "." + i).getAsString();
                assertTrue(title.length() <= 40, title);
                assertEquals(kind.equals("hour"), title.contains("%3$s"), title);
                assertEquals(kind.equals("place"), title.contains("%2$s"), title);
            }
            assertTrue(!words.has("case.bens-villagers." + kind + "." + count), kind);
        });
        for (int t = 0; t < 24000; t += 100) assertTrue(words.has("case.bens-villagers.time." + CaseTitle.hourAt(t)));
        for (String biome : List.of("plains", "forest", "taiga", "swamp", "desert", "snowy_plains", "stony_peaks", "river", "beach",
                "deep_ocean", "lush_caves", "jungle", "badlands", "savanna", "anything")) {
            assertTrue(words.has("case.bens-villagers.at." + CaseTitle.placeIn(biome, false)), biome);
        }
        assertEquals("cavern", CaseTitle.placeIn("plains", true));
    }

    @Test
    void noTitleComesTwiceWhileThereAreOthers() {
        for (int seed = 0; seed < 50; seed++) {
            Random random = new Random(seed);
            List<CaseTitle> cases = new ArrayList<>();
            for (int i = 0; i < 27; i++) cases.add(CaseTitle.choose(Death.Cause.ZOMBIE, "moor", "midnight", cases, random));
            assertEquals(27, new HashSet<>(cases).size());
            for (int i = 0; i < 60; i++) cases.add(CaseTitle.choose(Death.Cause.ZOMBIE, "moor", "-", cases, random));
            assertEquals(87, cases.size());
        }
    }

    @Test
    void anHourThatIsNotKnownIsNotInTheTitle() {
        Random random = new Random(1);
        for (int i = 0; i < 300; i++) assertTrue(!CaseTitle.choose(Death.Cause.FELL, "fen", "-", List.of(), random).name().startsWith("hour"));
    }

    @Test
    void aCaseKeepsItsTitle() {
        UUID dead = new UUID(0, 1);
        CaseTitle title = new CaseTitle("zombie.3", "moor", "midnight");
        new VillageStore(dir.resolve("names.properties")).setCaseTitle(dead, title);
        assertEquals(title, new VillageStore(dir.resolve("names.properties")).caseTitle(dead));
        assertEquals(List.of(), new VillageStore(dir.resolve("names.properties")).caseTitlesBut(dead));
        assertNull(CaseTitle.read("zombie.99,moor,dawn"));
        assertNull(CaseTitle.read("nonsense"));
    }
}

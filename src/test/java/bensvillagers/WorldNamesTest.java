package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorldNamesTest {
    private static final UUID BOB = UUID.randomUUID();

    @TempDir Path game;
    private Path shared, one, two;

    @BeforeEach
    void makeWorlds() throws Exception {
        shared = game.resolve(VillageStore.FILE_NAME);
        one = Files.createDirectories(game.resolve("saves/one"));
        two = Files.createDirectories(game.resolve("saves/two"));
    }

    private String bob(Path world, boolean newWorld) {
        return VillageStore.forWorld(world, game, newWorld).villagerName(BOB);
    }

    @Test
    void oldWorldsKeepTheirNamesThenGoSeparateWays() throws Exception {
        new VillageStore(shared).setVillagerName(BOB, "Bob");
        String before = Files.readString(shared);
        assertTrue(VillageStore.forWorld(one, game, false).setVillagerName(BOB, "Robert"));
        assertEquals("Robert", bob(one, false), "its own file must not be overwritten by the old one");
        assertEquals("Bob", bob(two, false));
        assertEquals(before, Files.readString(shared));
    }

    @Test
    void newWorldStartsEmptyAndStaysThatWay() {
        new VillageStore(shared).setVillagerName(BOB, "Bob");
        assertNull(bob(one, true));
        assertNull(bob(one, false), "reopened later, when it is no longer new");
    }

    @Test
    void oldBackupIsUsedWhenTheOldFileIsMissing() throws Exception {
        new VillageStore(shared).setVillagerName(BOB, "Bob");
        Files.move(shared, game.resolve(VillageStore.FILE_NAME + ".bak"));
        assertEquals("Bob", bob(one, false));
    }

    @Test
    void worksWithoutAnyOldNames() {
        assertNull(bob(one, false));
        assertFalse(Files.exists(shared));
    }

    @Test
    void joiningAWorldForgetsTheLastOnesNames() {
        ClientMapData data = new ClientMapData();
        data.setVillageName(1, "Oldtown");
        data.setVillagerName(BOB, "Bob");
        data.setRegionName(BOB, "Farm");
        data.hasOpenAnchor = data.anchorLatched = true;
        data.reset();
        assertTrue(data.villageNames.isEmpty() && data.villagerNames.isEmpty() && data.regionNames.isEmpty());
        assertFalse(data.hasOpenAnchor || data.anchorLatched);
    }
}

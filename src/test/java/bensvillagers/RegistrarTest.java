package bensvillagers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.minecraft.network.chat.Component;

class RegistrarTest {
    private static final UUID ANN = new UUID(1, 1), BOB = new UUID(1, 2);

    @TempDir Path dir;

    private VillageStore open() {
        return new VillageStore(dir.resolve(VillageStore.FILE_NAME));
    }

    @Test
    void registrarsAndDeedsSurviveARestart() {
        Registrar ann = new Registrar(ANN, 474, 85, -600, "Ann, the Elder");
        Deed deed = new Deed(1, 2, 3, Deed.Kind.BED, BOB, "Bob");
        open().setRegistrar(ann);
        open().setDeed(deed, null);
        assertEquals(List.of(ann), open().allRegistrars());
        assertEquals(List.of(deed), open().allDeeds());
    }

    @Test
    void aTownMapHasOneRegistrarAndARegistrarHasOneTownMap() {
        VillageStore store = open();
        store.setRegistrar(new Registrar(ANN, 0, 64, 0, "Ann"));
        store.setRegistrar(new Registrar(BOB, 0, 64, 0, "Bob"));
        assertEquals(List.of(new Registrar(BOB, 0, 64, 0, "Bob")), store.allRegistrars());
        store.setRegistrar(new Registrar(BOB, 9, 64, 9, "Bob"));
        assertEquals(List.of(new Registrar(BOB, 9, 64, 9, "Bob")), store.allRegistrars());
    }

    @Test
    void losingTheRegistrarLeavesTheDeeds() {
        VillageStore store = open();
        store.setDeed(new Deed(1, 2, 3, Deed.Kind.BED, BOB, "Bob"), null);
        store.setRegistrar(new Registrar(ANN, 0, 64, 0, "Ann"));
        assertTrue(store.removeRegistrar(ANN));
        assertFalse(store.removeRegistrar(ANN));
        assertEquals(1, open().allDeeds().size());
        assertEquals(List.of(), open().allRegistrars());
    }

    @Test
    void aBadLineIsSkipped() throws Exception {
        Files.writeString(dir.resolve(VillageStore.FILE_NAME),
                "registrar.nobody=1,2,3,X\nregistrar." + ANN + "=1,2\nregistrar." + BOB + "=1,2,3,Bob\n");
        assertEquals(List.of(new Registrar(BOB, 1, 2, 3, "Bob")), open().allRegistrars());
    }

    @Test
    void aRegistrarReachesAcrossALargeVillage() {
        Registrar ann = new Registrar(ANN, 474, 85, 600, "Ann");
        assertTrue(ann.keeps(324, 630) && ann.keeps(686, 640)); // both ends of torta ville
        assertFalse(ann.keeps(474, 857));
    }

    @Test
    void bookPagesNeverOverflowOrSplitAnOwner() {
        List<List<Component>> blocks = new ArrayList<>();
        blocks.add(List.of(Component.literal("Deed Book"), Component.literal("Kept by Ann")));
        for (int i = 0; i < 30; i++) {
            blocks.add(List.of(Component.literal("<" + i), Component.literal("Bed 1000, 100, -1000"), Component.literal(i + ">")));
        }
        List<Component> tall = new ArrayList<>();
        for (int i = 0; i < 40; i++) tall.add(Component.literal("Bed " + i));
        blocks.add(tall);
        int seen = 0;
        for (Component page : DeedPages.of(blocks)) {
            int lines = 0;
            for (String line : page.getString().split("\n", -1)) {
                lines += DeedPages.height(Component.literal(line));
                if (line.startsWith("Bed ")) seen++;
            }
            assertTrue(lines <= DeedPages.LINES, page.getString());
            assertEquals(page.getString().chars().filter(c -> c == '<').count(),
                    page.getString().chars().filter(c -> c == '>').count(), page.getString());
        }
        assertEquals(70, seen);
    }
}

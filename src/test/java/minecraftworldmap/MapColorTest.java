package minecraftworldmap;

import net.minecraft.world.level.material.MapColor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;

/**
 * Verifies vanilla {@link MapColor} values for key blocks, so the terrain path's
 * "every block turns into a color" model is validated at build time without
 * launching Minecraft or bootstrapping the registry.
 */
@DisplayName("Vanilla map colors")
class MapColorTest {

    @Test
    @DisplayName("grass map color is green, not brown")
    void grassIsGreen() {
        int col = MapColor.GRASS.col;
        System.out.println("[WorldMap][test] MapColor.GRASS.col=0x" + Integer.toHexString(col));
        int rgb = col & 0xFFFFFF;
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        assertTrue(g > r && g > b, "grass map color should be green-dominant, was 0x" + Integer.toHexString(col));
    }

    @Test
    @DisplayName("dirt and wood map colors are brown/earthy")
    void dirtAndWoodAreEarthy() {
        int dirt = MapColor.DIRT.col & 0xFFFFFF;
        int wood = MapColor.WOOD.col & 0xFFFFFF;
        System.out.println("[WorldMap][test] MapColor.DIRT.col=0x" + Integer.toHexString(dirt)
                + " MapColor.WOOD.col=0x" + Integer.toHexString(wood));
        assertTrue(((dirt >> 16) & 0xFF) > ((dirt) & 0xFF), "dirt should be reddish-brown, was 0x" + Integer.toHexString(dirt));
        assertNotEquals(dirt, wood, "dirt and wood should differ");
    }

    @Test
    @DisplayName("stone map color is gray")
    void stoneIsGray() {
        int col = MapColor.STONE.col & 0xFFFFFF;
        System.out.println("[WorldMap][test] MapColor.STONE.col=0x" + Integer.toHexString(col));
        int r = (col >> 16) & 0xFF;
        int g = (col >> 8) & 0xFF;
        int b = col & 0xFF;
        assertTrue(Math.abs(r - g) <= 30 && Math.abs(g - b) <= 30, "stone should be gray, was 0x" + Integer.toHexString(col));
    }

    @Test
    @DisplayName("water map color is blue")
    void waterIsBlue() {
        int col = MapColor.WATER.col & 0xFFFFFF;
        System.out.println("[WorldMap][test] MapColor.WATER.col=0x" + Integer.toHexString(col));
        int r = (col >> 16) & 0xFF;
        int g = (col >> 8) & 0xFF;
        int b = col & 0xFF;
        assertTrue(b > r && b > g, "water should be blue-dominant, was 0x" + Integer.toHexString(col));
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) throw new org.opentest4j.AssertionFailedError(message);
    }

    private static void assertNotEquals(int a, int b, String message) {
        if (a == b) throw new org.opentest4j.AssertionFailedError(message);
    }
}

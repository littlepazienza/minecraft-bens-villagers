package bensvillagers;

/**
 * Which part of the world the spyglass shows. The lens is a square, as in vanilla's scope
 * texture, and {@link #clamp} keeps it over loaded terrain so there is never a gap in it.
 * Pure math, so it is unit-testable without a game.
 */
final class MapView {
    /** Vanilla's scope at rest is this much larger than the screen's shorter side. */
    static final float SCOPE_SCALE = 1.125f;
    /** The scope texture is 256 wide and see-through from pixel 18 up to 238. */
    private static final double OPENING_START = 18 / 256.0;
    private static final double OPENING_END = 238 / 256.0;
    private static final double MAX_ZOOM = 8;

    /** The lens opening on screen. */
    int left, top, size;
    /** World position in the middle of the lens. */
    double centerX, centerZ;
    /** Screen pixels per block. */
    double zoom = 1;

    void resize(int screenWidth, int screenHeight) {
        int side = (int) Math.floor(Math.min(screenWidth, screenHeight) * SCOPE_SCALE);
        int start = (int) Math.floor(side * OPENING_START);
        left = (screenWidth - side) / 2 + start;
        top = (screenHeight - side) / 2 + start;
        int newSize = (int) Math.ceil(side * OPENING_END) - start;
        if (size > 0) zoom *= (double) newSize / size; // keep showing the same blocks
        size = newSize;
    }

    /** Looks at a point, with about this many blocks from there to the edge of the lens. */
    void lookAt(double x, double z, double blocksToEdge) {
        centerX = x;
        centerZ = z;
        zoom = size / (2 * blocksToEdge);
    }

    /** Limits zoom and position so the whole lens shows blocks inside the given area. */
    void clamp(TerrainArea area) {
        double minZoom = (double) size / Math.min(area.width(), area.height());
        zoom = Math.max(minZoom, Math.min(Math.max(minZoom, MAX_ZOOM), zoom));
        double half = halfSpan();
        centerX = clamp(centerX, area.minX() + half, area.maxX() - half);
        centerZ = clamp(centerZ, area.minZ() + half, area.maxZ() - half);
    }

    private static double clamp(double value, double min, double max) {
        // Rounding can put min a hair above max when the lens exactly fills the area.
        return min > max ? (min + max) / 2 : Math.max(min, Math.min(max, value));
    }

    void pan(double screenDx, double screenDy) {
        centerX -= screenDx / zoom;
        centerZ -= screenDy / zoom;
    }

    /** Zooms by a factor while the world point under the mouse stays put. */
    void zoomAt(double screenX, double screenY, double factor, TerrainArea area) {
        double x = worldX(screenX), z = worldZ(screenY);
        zoom *= factor;
        clamp(area);
        centerX += x - worldX(screenX);
        centerZ += z - worldZ(screenY);
        clamp(area);
    }

    double halfSpan() {
        return size / 2.0 / zoom;
    }

    double worldX(double screenX) {
        return centerX + (screenX - left - size / 2.0) / zoom;
    }

    double worldZ(double screenY) {
        return centerZ + (screenY - top - size / 2.0) / zoom;
    }

    int screenX(double worldX) {
        return (int) Math.round(left + size / 2.0 + (worldX - centerX) * zoom);
    }

    int screenY(double worldZ) {
        return (int) Math.round(top + size / 2.0 + (worldZ - centerZ) * zoom);
    }

    boolean contains(int screenX, int screenY) {
        return screenX >= left && screenX < left + size && screenY >= top && screenY < top + size;
    }
}

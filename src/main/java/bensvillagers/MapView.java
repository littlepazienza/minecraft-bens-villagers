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
    private static final double FAR_ZOOM = 0.8;
    private static final double FAR_SHARE = 0.8;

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

    /** Limits zoom and position so the whole lens, corners included, shows blocks inside the area. */
    void clamp(TerrainArea area) {
        double minZoom = size / (2 * area.widest());
        zoom = Math.max(minZoom, Math.min(Math.max(minZoom, MAX_ZOOM), zoom));
        double half = halfSpan(), radius = area.radius();
        double dx = centerX - area.centerX(), dz = centerZ - area.centerZ();
        // The lens corner farthest from the middle of the area.
        double x = Math.abs(dx) + half, z = Math.abs(dz) + half;
        double distance = Math.hypot(x, z);
        if (distance <= radius) return;
        x *= radius / distance;
        z *= radius / distance;
        double most = Math.sqrt(Math.max(0, radius * radius - half * half));
        if (x < half) {
            x = half;
            z = most;
        } else if (z < half) {
            z = half;
            x = most;
        }
        centerX = area.centerX() + Math.copySign(Math.max(0, x - half), dx);
        centerZ = area.centerZ() + Math.copySign(Math.max(0, z - half), dz);
    }

    /**
     * Whether the view is so wide that the village is only its name: too few pixels per block to
     * tell things apart, or nearly zoomed all the way out, whatever the GUI scale.
     */
    boolean isFar(TerrainArea area) {
        return zoom < FAR_ZOOM || halfSpan() >= area.widest() * FAR_SHARE;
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

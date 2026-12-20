package bensvillagers;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/**
 * The village map, seen through vanilla's spyglass scope. Drag or WASD to move, wheel to
 * zoom, click a villager or their bed or job site to follow just that one. Drag an area's name
 * to move the area, or click it and press Delete to remove it. ESC goes back to the Town Map window.
 */
public class MapScreen extends Screen {
    private static final Identifier SCOPE = Identifier.withDefaultNamespace("textures/misc/spyglass_scope.png");

    private static final int BLACK = 0xFF000000;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int VILLAGER = 0xFF00FF00;
    private static final int LONGEST_COMMUTE = 0xFFFF2020;
    private static final int BED = 0xFF5AB0FF;
    private static final int JOB_SITE = 0xFFE0A860;
    private static final int BELL = 0xFFFFD700;
    private static final int AREA_NAME = 0xFFFFE8A8;
    private static final int SELECTED = 0xFFFFFF55;
    private static final int REFUSED = 0xFFFF5555;

    /** From this many pixels per block, individual villagers are shown. */
    private static final double DETAIL_ZOOM = 3;
    private static final int BELL_RADIUS = 48;
    /** Blocks kept in view around the village. */
    private static final int VILLAGE_MARGIN = 16;
    private static final int PAN_STEP = 24;
    private static final int CLICK_REACH = 7;
    /** Keeps text off the scope's blurred inner rim. */
    private static final int LABEL_MARGIN = 6;

    private final MapView view = new MapView();
    private TerrainMap terrain;
    private float scopeScale = 0.5f;
    /** Once the player moves the view, it stops adjusting itself to newly loaded terrain. */
    private boolean moved;
    private boolean placingArea;
    private UUID selectedArea;
    private UUID selectedVillager;
    private boolean pressed;
    private double dragDistance;
    /** The area whose name was pressed, and where its center has been dragged to. */
    private UUID grabbedArea;
    private double grabbedX, grabbedZ;

    // Refreshed every tick from the latest server data.
    private ClientMapData.Village village;
    private VillageScope scope = VillageScope.EMPTY;
    private List<VillageQueries.Area> areas = List.of();

    /** Where this frame's labels are, so they don't cover each other. */
    private final List<MapLayout.Rect> labels = new ArrayList<>();
    private final List<AreaLabel> areaLabels = new ArrayList<>();

    private record AreaLabel(RegionRecord region, MapLayout.Rect rect) {}

    /** @param focus the list entry to look at, or null for the whole village */
    MapScreen(TownMapPanel.Entry focus) {
        super(Component.translatable("block.bens-villagers.town_map"));
        if (focus == null) return;
        switch (focus.kind()) {
            case VILLAGER -> selectedVillager = focus.id();
            case AREA -> selectedArea = focus.id();
            case NEW_AREA -> placingArea = true;
        }
    }

    static void playOpeningSound() {
        var player = Minecraft.getInstance().player;
        if (player != null) player.playSound(SoundEvents.SPYGLASS_USE, 1f, 1f);
    }

    @Override
    protected void init() {
        refresh();
    }

    @Override
    public void tick() {
        BensVillagersMod.tickPendingRenames();
        refresh();
    }

    private void refresh() {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        village = VillageQueries.currentVillage(data);
        scope = village == null ? VillageScope.EMPTY : VillageScope.of(village.id(), village.pois());
        areas = VillageQueries.areas(data, scope);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean isInGameUi() {
        return true;
    }

    @Override
    public void onClose() {
        // Same exit as a container, so an item held on the cursor is handed back.
        if (minecraft.player != null) minecraft.player.closeContainer();
        else super.onClose();
    }

    @Override
    public void removed() {
        if (terrain != null) terrain.close();
        terrain = null;
        super.removed();
    }

    // ---- Drawing ----

    /** The scope covers the whole screen, so there is nothing to dim behind it. */
    @Override
    public void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float deltaTicks) {
        ctx.fill(0, 0, width, height, BLACK);
        view.resize(width, height);
        if (updateTerrain()) {
            view.clamp(terrain.area());
            terrain.draw(ctx, view);
            labels.clear();
            areaLabels.clear();
            drawMarkers(ctx, mouseX, mouseY);
            if (isMovingArea() || !placingArea && areaLabelAt(mouseX, mouseY) != null) {
                ctx.requestCursor(CursorTypes.RESIZE_ALL);
            }
        } else {
            ctx.centeredText(font, "Loading…", width / 2, height / 2 - 4, WHITE);
        }
        ctx.nextStratum();
        // Same growth as vanilla's: starts at half size and eases out to full.
        scopeScale = Mth.lerp(Math.min(1f, 0.5f * deltaTicks), scopeScale, MapView.SCOPE_SCALE);
        drawScope(ctx);
    }

    /** Returns whether there is terrain to show. */
    private boolean updateTerrain() {
        if (village == null || minecraft.level == null || minecraft.player == null) return false;
        if (terrain == null) {
            var player = minecraft.player;
            double needed = Math.hypot(village.cx() - player.getX(), village.cz() - player.getZ())
                    + village.radius() + VILLAGE_MARGIN;
            terrain = new TerrainMap(player.getX(), player.getZ(), needed,
                    minecraft.options.getEffectiveRenderDistance());
        }
        if (terrain.update(minecraft.level) && !moved) frame();
        return terrain.area() != null;
    }

    /** Points the view at what the map was opened for. */
    private void frame() {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        var villager = selectedVillager == null ? null : VillageQueries.villager(data, selectedVillager);
        var region = selectedArea == null ? null : data.regionRecords.get(selectedArea);
        if (villager != null) view.lookAt(villager.x(), villager.z(), 24);
        else if (region != null) view.lookAt(region.centerX(), region.centerZ(), region.radius() + 8);
        else view.lookAt(village.cx(), village.cz(), village.radius() + VILLAGE_MARGIN);
    }

    /** Vanilla's scope overlay: its texture, and black out to the edges of the screen. */
    private void drawScope(GuiGraphicsExtractor ctx) {
        int side = Mth.floor(Math.min(width, height) * scopeScale);
        int x = (width - side) / 2, y = (height - side) / 2;
        ctx.blit(RenderPipelines.GUI_TEXTURED, SCOPE, x, y, 0f, 0f, side, side, side, side);
        ctx.fill(0, y + side, width, height, BLACK);
        ctx.fill(0, 0, width, y, BLACK);
        ctx.fill(0, y, x, y + side, BLACK);
        ctx.fill(x + side, y, width, y + side, BLACK);
    }

    private void drawMarkers(GuiGraphicsExtractor ctx, int mouseX, int mouseY) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        var followed = selectedVillager == null ? null : VillageQueries.villager(data, selectedVillager);
        if (followed != null) {
            drawFollowed(ctx, data, followed);
            return;
        }
        boolean far = view.isFar(terrain.area());
        if (!far) {
            drawRing(ctx, village.cx(), village.cz(), village.radius(), 0xC0C9A86A, true);
            drawConnections(ctx, data);
            for (var poi : village.pois()) dot(ctx, poi.x(), poi.z(), poiColor(poi));
            drawAreaNames(ctx, data);
            if (view.zoom >= DETAIL_ZOOM) drawVillagers(ctx, data);
        }
        // Other villages are only ever a dot and a name.
        for (var v : data.villages) {
            if (v.id() == village.id() && !far) continue;
            dot(ctx, v.cx(), v.cz(), BELL);
            label(ctx, data.villageName(v), v.cx(), v.cz(), WHITE);
        }
        if (placingArea) {
            double x = view.worldX(mouseX), z = view.worldZ(mouseY);
            boolean allowed = VillageQueries.canPlaceArea(data, village, scope, x, z,
                    RegionRecord.DEFAULT_RADIUS);
            drawRing(ctx, x, z, RegionRecord.DEFAULT_RADIUS, allowed ? WHITE : REFUSED, false);
        }
    }

    /** Only the followed villager, with lines to the bed and job site they use. */
    private void drawFollowed(GuiGraphicsExtractor ctx, ClientMapData data, MapPayload.VillagerRecord v) {
        boolean bed = v.bedX() != null, job = v.jobX() != null;
        if (bed) line(ctx, v.x(), v.z(), v.bedX(), v.bedZ(), BED);
        if (job) line(ctx, v.x(), v.z(), v.jobX(), v.jobZ(), JOB_SITE);
        if (bed) dot(ctx, v.bedX(), v.bedZ(), BED);
        if (job) dot(ctx, v.jobX(), v.jobZ(), JOB_SITE);
        dot(ctx, v.x(), v.z(), VILLAGER);
        label(ctx, data.villagerName(v), v.x(), v.z(), SELECTED);
        if (bed) label(ctx, "Bed", v.bedX(), v.bedZ(), BED);
        if (job) label(ctx, "Job site", v.jobX(), v.jobZ(), JOB_SITE);
    }

    private void drawConnections(GuiGraphicsExtractor ctx, ClientMapData data) {
        for (var link : data.poiLinks) {
            if (!scope.containsPoi(link.a()) || !scope.containsPoi(link.b())) continue;
            line(ctx, link.a().x(), link.a().z(), link.b().x(), link.b().z(),
                    link.dist() <= 32 ? 0xFF7CFC5A : 0xFFFFD447);
        }
        for (var poi : village.pois()) {
            if (poi.type().startsWith("bell")) drawRing(ctx, poi.x(), poi.z(), BELL_RADIUS, 0x80FFD447, false);
        }
    }

    private void drawVillagers(GuiGraphicsExtractor ctx, ClientMapData data) {
        MapPayload.VillagerRecord longest = null;
        for (var v : village.villagers()) {
            if (v.commuteDist() > (longest == null ? 0 : longest.commuteDist())) longest = v;
        }
        for (var v : village.villagers()) dot(ctx, v.x(), v.z(), v == longest ? LONGEST_COMMUTE : VILLAGER);
        for (var v : village.villagers()) {
            label(ctx, data.villagerName(v), v.x(), v.z(), v == longest ? 0xFFFF8080 : WHITE);
        }
    }

    private void drawAreaNames(GuiGraphicsExtractor ctx, ClientMapData data) {
        // The selected area first, so a neighbor's name can't push its own out.
        for (var area : areas) {
            RegionRecord region = area.region();
            if (!region.id().equals(selectedArea)) continue;
            boolean moving = isMovingArea();
            double x = moving ? grabbedX : region.centerX(), z = moving ? grabbedZ : region.centerZ();
            int color = !moving ? SELECTED
                    : VillageQueries.canPlaceArea(data, village, scope, x, z, region.radius()) ? WHITE : REFUSED;
            drawRing(ctx, x, z, region.radius(), color, false);
            areaLabel(ctx, data, region, x, z, color);
        }
        if (!ModSettings.get().groupLabels()) return;
        for (var area : areas) {
            RegionRecord region = area.region();
            if (region.id().equals(selectedArea)) continue;
            areaLabel(ctx, data, region, region.centerX(), region.centerZ(), AREA_NAME);
        }
    }

    private void areaLabel(GuiGraphicsExtractor ctx, ClientMapData data, RegionRecord region,
                           double worldX, double worldZ, int color) {
        MapLayout.Rect rect = label(ctx, VillageQueries.areaName(data, region), worldX, worldZ, color);
        if (rect != null) areaLabels.add(new AreaLabel(region, rect));
    }

    /** The area whose name is under the mouse, or null. */
    private RegionRecord areaLabelAt(double mouseX, double mouseY) {
        for (AreaLabel label : areaLabels) {
            MapLayout.Rect r = label.rect();
            if (mouseX >= r.x() && mouseX < r.right() && mouseY >= r.y() && mouseY < r.bottom()) return label.region();
        }
        return null;
    }

    private static int poiColor(MapPayload.PoiRecord poi) {
        boolean claimed = poi.claimed() == 1;
        if (poi.type().startsWith("bell")) return claimed ? BELL : 0xFF888888;
        if (poi.type().startsWith("bed")) return claimed ? BED : 0xFF2F5F8F;
        return claimed ? JOB_SITE : 0xFF6F5430;
    }

    /** A round marker with a black rim, the same size at every zoom. */
    private void dot(GuiGraphicsExtractor ctx, double worldX, double worldZ, int color) {
        int x = view.screenX(worldX), y = view.screenY(worldZ);
        if (!view.contains(x, y)) return;
        ctx.fill(x - 2, y - 3, x + 3, y + 4, BLACK);
        ctx.fill(x - 3, y - 2, x + 4, y + 3, BLACK);
        ctx.fill(x - 1, y - 2, x + 2, y + 3, color);
        ctx.fill(x - 2, y - 1, x + 3, y + 2, color);
    }

    /** Text above a point, or below it if another label is in the way; dropped if neither fits.
     *  Returns where it went, or null. */
    private MapLayout.Rect label(GuiGraphicsExtractor ctx, String text, double worldX, double worldZ, int color) {
        int x = view.screenX(worldX), y = view.screenY(worldZ);
        if (!view.contains(x, y)) return null;
        int w = font.width(text);
        int top = view.top + LABEL_MARGIN, bottom = view.top + view.size - LABEL_MARGIN - 9;
        int lx = Math.max(view.left + LABEL_MARGIN, Math.min(view.left + view.size - LABEL_MARGIN - w, x - w / 2));
        for (int wanted : new int[] {y - 14, y + 6}) {
            int ly = Math.max(top, Math.min(bottom, wanted));
            MapLayout.Rect r = new MapLayout.Rect(lx - 1, ly - 1, w + 1, 10);
            boolean free = true;
            for (MapLayout.Rect o : labels) {
                if (r.x() < o.right() && o.x() < r.right() && r.y() < o.bottom() && o.y() < r.bottom()) free = false;
            }
            if (!free) continue;
            labels.add(r);
            ctx.fill(r.x(), r.y(), r.right(), r.bottom(), 0x80000000); // as behind names on vanilla maps
            ctx.text(font, text, lx, ly, color);
            return r;
        }
        return null;
    }

    private void line(GuiGraphicsExtractor ctx, double x0, double z0, double x1, double z1, int color) {
        double sx = view.screenX(x0), sy = view.screenY(z0);
        screenLine(ctx, sx, sy, view.screenX(x1) - sx, view.screenY(z1) - sy, color);
    }

    /** One rotated rectangle, rather than a fill per pixel. */
    private static void screenLine(GuiGraphicsExtractor ctx, double x, double y, double dx, double dy, int color) {
        var pose = ctx.pose();
        pose.pushMatrix();
        pose.translate((float) x, (float) y);
        pose.rotate((float) Math.atan2(dy, dx));
        ctx.fill(0, 0, (int) Math.ceil(Math.hypot(dx, dy)), 1, color);
        pose.popMatrix();
    }

    private void drawRing(GuiGraphicsExtractor ctx, double worldX, double worldZ, double blocks, int color,
                          boolean dashed) {
        double cx = view.screenX(worldX), cy = view.screenY(worldZ), r = blocks * view.zoom;
        // About 6 pixels each, so dashes look the same at every zoom.
        int segments = Math.max(24, Math.min(240, (int) (Math.PI * r / 6) * 2));
        for (int i = 0; i < segments; i += dashed ? 2 : 1) {
            double a = 2 * Math.PI * i / segments, b = 2 * Math.PI * (i + 1) / segments;
            double x = cx + Math.cos(a) * r, y = cy + Math.sin(a) * r;
            screenLine(ctx, x, y, cx + Math.cos(b) * r - x, cy + Math.sin(b) * r - y, color);
        }
    }

    // ---- Input ----

    private boolean hasTerrain() {
        return terrain != null && terrain.area() != null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        pressed = true;
        dragDistance = 0;
        RegionRecord area = placingArea ? null : areaLabelAt(event.x(), event.y());
        grabbedArea = area == null ? null : area.id();
        if (area != null) {
            grabbedX = area.centerX();
            grabbedZ = area.centerZ();
        }
        return true;
    }

    /** A press that has moved this far is a drag, not a click. */
    private boolean isDrag() {
        return dragDistance >= 3;
    }

    private boolean isMovingArea() {
        return pressed && grabbedArea != null && isDrag();
    }

    /** Minecraft passes how far the mouse moved, not where it is. */
    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!pressed || !hasTerrain()) return false;
        dragDistance += Math.hypot(dx, dy);
        moved = true;
        if (grabbedArea != null) {
            grabbedX += dx / view.zoom;
            grabbedZ += dy / view.zoom;
            if (isDrag()) selectedArea = grabbedArea;
            return true;
        }
        view.pan(dx, dy);
        view.clamp(terrain.area());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!pressed) return false;
        pressed = false;
        if (!isDrag() && hasTerrain()) click(event.x(), event.y());
        else if (isDrag() && grabbedArea != null) moveArea(grabbedArea, grabbedX, grabbedZ);
        grabbedArea = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!hasTerrain() || scrollY == 0) return false;
        moved = true;
        view.zoomAt(mouseX, mouseY, Math.pow(1.15, scrollY), terrain.area());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape()) {
            minecraft.setScreenAndShow(new TownMapScreen(minecraft.player, selection()));
            return true;
        }
        if (event.key() == InputConstants.KEY_M || minecraft.options.keyInventory.matches(event)) {
            onClose();
            return true;
        }
        if (event.key() == InputConstants.KEY_DELETE) {
            if (selectedArea != null && !pressed) deleteArea(selectedArea);
            return true;
        }
        int dx = 0, dy = 0;
        switch (event.key()) {
            case InputConstants.KEY_W, InputConstants.KEY_UP -> dy = PAN_STEP;
            case InputConstants.KEY_S, InputConstants.KEY_DOWN -> dy = -PAN_STEP;
            case InputConstants.KEY_A, InputConstants.KEY_LEFT -> dx = PAN_STEP;
            case InputConstants.KEY_D, InputConstants.KEY_RIGHT -> dx = -PAN_STEP;
            default -> {
                return super.keyPressed(event);
            }
        }
        if (hasTerrain()) {
            moved = true;
            view.pan(dx, dy);
            view.clamp(terrain.area());
        }
        return true;
    }

    /** The villager or area being looked at, which the window then offers to rename; or null. */
    private TownMapPanel.Entry selection() {
        TownMapPanel.Entry entry = null;
        if (selectedVillager != null) {
            var v = VillageQueries.villager(BensVillagersMod.CLIENT_DATA, selectedVillager);
            if (v == null) return null;
            entry = new TownMapPanel.Entry(v.uuid(), TownMapPanel.Kind.VILLAGER,
                    BensVillagersMod.CLIENT_DATA.villagerName(v));
        } else if (selectedArea != null) {
            entry = new TownMapPanel.Entry(selectedArea, TownMapPanel.Kind.AREA, "");
        }
        return entry == null || VillageQueries.entryName(BensVillagersMod.CLIENT_DATA, entry) == null ? null : entry;
    }

    private void click(double mouseX, double mouseY) {
        if (village == null || !view.contains((int) mouseX, (int) mouseY)) return;
        if (placingArea) {
            placeArea(view.worldX(mouseX), view.worldZ(mouseY));
            return;
        }
        RegionRecord area = areaLabelAt(mouseX, mouseY);
        if (area != null) {
            selectedArea = area.id();
            moved = true;
            return;
        }
        // While following someone, any click shows the whole village again.
        selectedVillager = selectedVillager == null ? villagerAt(mouseX, mouseY) : null;
        selectedArea = null;
        moved = true;
    }

    /** The villager whose marker, bed or job site is under the mouse. */
    private UUID villagerAt(double mouseX, double mouseY) {
        if (view.isFar(terrain.area())) return null;
        UUID best = null;
        double bestDistance = CLICK_REACH;
        for (var v : village.villagers()) {
            double distance = Math.min(distance(v.bedX(), v.bedZ(), mouseX, mouseY),
                    distance(v.jobX(), v.jobZ(), mouseX, mouseY));
            if (view.zoom >= DETAIL_ZOOM) distance = Math.min(distance, distance(v.x(), v.z(), mouseX, mouseY));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = v.uuid();
            }
        }
        return best;
    }

    private double distance(Double worldX, Double worldZ, double mouseX, double mouseY) {
        if (worldX == null || worldZ == null) return Double.MAX_VALUE;
        return Math.hypot(view.screenX(worldX) - mouseX, view.screenY(worldZ) - mouseY);
    }

    /** Puts an area where it was dropped; where its ring was red, it stays where it came from. */
    private void moveArea(UUID id, double x, double z) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        RegionRecord region = data.regionRecords.get(id);
        if (region == null || village == null
                || !VillageQueries.canPlaceArea(data, village, scope, x, z, region.radius())) return;
        String name = VillageQueries.areaName(data, region);
        data.regionRecords.put(id, new RegionRecord(id, name, x, z, region.radius()));
        BensVillagersMod.sendPendingRegionEdit(
                new RegionEditPayload(id, RegionEditPayload.MOVE, name, x, z, region.radius()));
        refresh();
    }

    private void deleteArea(UUID id) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        selectedArea = null;
        if (data.regionRecords.remove(id) == null) return;
        data.setRegionName(id, null);
        BensVillagersMod.sendPendingRegionEdit(new RegionEditPayload(id, RegionEditPayload.DELETE, "", 0, 0, 0));
        refresh();
    }

    private void placeArea(double x, double z) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        if (!VillageQueries.canPlaceArea(data, village, scope, x, z, RegionRecord.DEFAULT_RADIUS)) {
            return; // the ring is already red
        }
        UUID id = UUID.randomUUID();
        String name = VillageQueries.nextAreaName(data);
        double radius = RegionRecord.DEFAULT_RADIUS;
        data.regionRecords.put(id, new RegionRecord(id, name, x, z, radius));
        data.setRegionName(id, name);
        BensVillagersMod.sendPendingRegionEdit(new RegionEditPayload(id, RegionEditPayload.CREATE, name, x, z, radius));
        placingArea = false;
        selectedArea = id;
        refresh();
    }
}

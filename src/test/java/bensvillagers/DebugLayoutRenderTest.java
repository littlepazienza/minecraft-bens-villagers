package bensvillagers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import java.io.File;
import java.io.IOException;

/**
 * Headless layout render: draws the EXACT widget geometry MapScreen computes
 * (MapLayout.compute + renderSidebar formulas) into PNGs so layout regressions
 * can be inspected without launching Minecraft. Read build/debug-layout-*.png.
 */
@DisplayName("Headless layout render")
class DebugLayoutRenderTest {

    private static int ROUND(float v) { return Math.round(v); }

    @Test
    @DisplayName("render layout snapshot sidebar closed")
    void snapshotClosed() throws IOException { render(1920, 1080, false, "debug-layout-closed"); }
    @Test
    @DisplayName("render layout snapshot sidebar open")
    void snapshotOpen() throws IOException { render(1920, 1080, true, "debug-layout-open"); }
    @Test
    @DisplayName("render layout snapshot narrow sidebar open")
    void snapshotNarrow() throws IOException { render(1280, 720, true, "debug-layout-narrow"); }

    private void render(int screenW, int screenH, boolean sidebarOpen, String name) throws IOException {
        MapLayout.Computed layout = MapLayout.compute(screenW, screenH, sidebarOpen);
        float uiScale = layout.uiScale();
        int winX = layout.window().x(), winY = layout.window().y();
        int winW = layout.window().w(), winH = layout.window().h();
        int uiLeft = layout.lens().x(), uiTop = layout.lens().y();
        int uiRight = layout.lens().right(), uiBottom = layout.lens().bottom();
        int sidebarX = layout.sidebar().x();
        int sidebarY = layout.sidebar().y();
        int sidebarW = layout.sidebar().w();
        int sidebarRight = layout.sidebar().right();
        int uiSidebarBottom = layout.sidebar().bottom();

        HeadlessCanvas c = new HeadlessCanvas(screenW, screenH);
        // world background hint
        c.fill(0, 0, screenW, screenH, 0xFF3a5a2a);

        // ---- pane window frame (cartography-table material proxy: parchment) ----
        c.fill(winX, winY, winX + winW, winY + winH, 0x8017120E);
        c.outline(winX, winY, winX + winW, winY + winH, 0xFF6B4F2A);

        // map icon button (top-right of pane)
        int hw = Math.max(16, ROUND(20 * uiScale));
        int hh = hw;
        int mhx = uiRight - hw - ROUND(2 * uiScale);
        int mhy = uiTop + ROUND(2 * uiScale);
        c.fill(mhx, mhy, mhx + hw, mhy + hh, 0xFFC9A86A);
        c.outline(mhx, mhy, mhx + hw, mhy + hh, 0xFF2E2110);

        // sidebar toggle
        int ttx, tty;
        if (sidebarOpen) {
            tty = uiTop + (uiBottom - uiTop - hh) / 2;
            ttx = sidebarRight + ROUND(2 * uiScale);
        } else {
            tty = uiBottom - hh - ROUND(2 * uiScale);
            ttx = uiRight - hw - ROUND(2 * uiScale);
        }
        c.fill(ttx, tty, ttx + hw, tty + hh, 0xFFDCC9A0);
        c.outline(ttx, tty, ttx + hw, tty + hh, 0xFF2E2110);

        if (sidebarOpen) {
            // sidebar backdrop
            int sbBottom = Math.min(uiSidebarBottom, screenH - 24);
            c.fill(sidebarX - 2, sidebarY - 2, sidebarX - 2 + sidebarW + 4, sbBottom + 4, 0xE8EAD9B8);
            c.outline(sidebarX - 2, sidebarY - 2, sidebarX - 2 + sidebarW + 4, sbBottom + 4, 0xFF6B4F2A);

            // tabs sticking out left edge of right panel
            int tabX = sidebarX - 35; // RecipeBookTabButton.WIDTH = 35
            int tabY = sidebarY + ROUND(6 * uiScale);
            int tabGap = ROUND(6 * uiScale);
            c.fill(tabX, tabY, tabX + 35, tabY + 27, 0xFFDCC9A0);
            c.outline(tabX, tabY, tabX + 35, tabY + 27, 0xFF2E2110);
            c.fill(tabX, tabY + 27 + tabGap, tabX + 35, tabY + 27 + tabGap + 27, 0xFFDCC9A0);
            c.outline(tabX, tabY + 27 + tabGap, tabX + 35, tabY + 27 + tabGap + 27, 0xFF2E2110);

            // search bar
            int contentX = sidebarX + ROUND(6 * uiScale);
            int contentW = sidebarW - ROUND(12 * uiScale);
            int sy = sidebarY;
            int searchH = Math.max(11, ROUND(14 * uiScale));
            c.fill(contentX, sy, contentX + contentW, sy + searchH, 0xFF8A6D3B);
            c.outline(contentX, sy, contentX + contentW, sy + searchH, 0xFF2E2110);
            sy += searchH + Math.max(3, ROUND(4 * uiScale));

            // sample rows
            int box = Math.max(18, ROUND(20 * uiScale));
            int gap = Math.max(2, ROUND(2 * uiScale));
            for (int i = 0; i < 6; i++) {
                c.fill(contentX, sy + i * (box + gap), contentX + box, sy + i * (box + gap) + box, 0xFFDCC9A0);
                c.outline(contentX, sy + i * (box + gap), contentX + box, sy + i * (box + gap) + box, 0xFF2E2110);
            }
        }

        File out = new File("build/" + name + ".png");
        out.getParentFile().mkdirs();
        c.savePng(out);
        System.out.println("[WorldMap][harness] wrote " + out.getAbsolutePath());
    }
}

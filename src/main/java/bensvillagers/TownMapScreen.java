package bensvillagers;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;

/**
 * The window a Town Map block opens: a vanilla workstation pane with the village name,
 * an anvil-style rename field (for a villager or area after looking at one on the map), the player's inventory, and the map and list buttons.
 * The list button opens {@link TownMapPanel} on the left, like the crafting table's recipe book.
 *
 * <p>It shows the player's own inventory menu, so slots behave and sync exactly as in
 * vanilla, but only the main inventory and hotbar slots are drawn and clickable.
 */
public class TownMapScreen extends AbstractContainerScreen<InventoryMenu> {
    private static final Identifier LOOM = Identifier.withDefaultNamespace("textures/gui/container/loom.png");
    private static final Identifier FIELD = Identifier.withDefaultNamespace("container/anvil/text_field");
    private static final Identifier FIELD_DISABLED =
            Identifier.withDefaultNamespace("container/anvil/text_field_disabled");
    private static final WidgetSprites MAP_SPRITES = new WidgetSprites(
            Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "town_map/button"),
            Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "town_map/button_highlighted"));

    private static final int LABEL_COLOR = 0xFF404040;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int ERROR_COLOR = 0xFFFF6060;
    private static final int MAX_NAME_LENGTH = 32;

    private static final int TICKS_BETWEEN_LIST_REFRESHES = 10;

    /** The side panel, or null while it is closed. */
    private TownMapPanel panel;
    private int refreshCooldown;
    private EditBox nameField;
    /** The villager or area the name field renames, or null for the village. */
    private TownMapPanel.Entry renaming;
    /** Select the whole name when the window first opens, so typing replaces it. */
    private boolean selectName;
    /** Current name of what the field renames, or null while the village is being worked out. */
    private String currentName;

    public TownMapScreen(Player player) {
        this(player, null);
    }

    /** @param renaming the villager or area to rename, or null for the village */
    TownMapScreen(Player player, TownMapPanel.Entry renaming) {
        super(player.inventoryMenu, player.getInventory(), Component.translatable("block.bens-villagers.town_map"),
                TownMapPane.WIDTH, TownMapPane.HEIGHT);
        this.renaming = renaming;
        selectName = renaming != null;
    }

    @Override
    protected void init() {
        super.init();
        // In a narrow window the panel would hide the name field.
        if (selectName && ModSettings.get().panelOpen() && !TownMapPane.sideBySide(width)) {
            ModSettings.get().toggle("panelOpen");
        }
        boolean panelOpen = ModSettings.get().panelOpen();
        leftPos = TownMapPane.windowLeft(width, panelOpen);
        String searched = panel == null ? "" : panel.search().getValue();
        boolean searching = panel != null && panel.search().isFocused();
        panel = null;
        if (panelOpen) {
            panel = new TownMapPanel(font, TownMapPane.panelLeft(width), topPos, this::openMapAt);
            panel.widgets().forEach(this::addRenderableWidget);
            panel.search().setValue(searched);
            if (searching) setFocused(panel.search());
        }

        MapLayout.Rect map = TownMapPane.MAP_BUTTON;
        ImageButton mapButton = addRenderableWidget(new ImageButton(leftPos + map.x(), topPos + map.y(), map.w(), map.h(),
                MAP_SPRITES, button -> openMap()));
        MapLayout.Rect book = TownMapPane.BOOK_BUTTON;
        ImageButton bookButton = addRenderableWidget(new ImageButton(leftPos + book.x(), topPos + book.y(), book.w(), book.h(),
                RecipeBookComponent.RECIPE_BUTTON_SPRITES, button -> togglePanel()));

        // Same inset and text size as the anvil's field.
        String typed = nameField != null && nameField.isFocused() ? nameField.getValue() : null;
        MapLayout.Rect field = TownMapPane.NAME_FIELD;
        nameField = new EditBox(font, leftPos + field.x() + 3, topPos + field.y() + 4, 103, 12,
                Component.translatable("container.repair"));
        nameField.setBordered(false);
        nameField.setTextColor(TEXT_COLOR);
        nameField.setTextColorUneditable(TEXT_COLOR);
        nameField.setMaxLength(MAX_NAME_LENGTH);
        addRenderableWidget(nameField);
        currentName = null;
        syncName();
        if (typed != null) {
            setFocused(nameField);
            nameField.setValue(typed);
        } else if (selectName) {
            setFocused(nameField);
            nameField.moveCursorToEnd(false);
            nameField.setHighlightPos(0);
        }
        selectName = false;
        // In a narrow window the panel takes the window's place, as the recipe book does.
        mapButton.visible = bookButton.visible = nameField.visible = !panelCoversWindow();
    }

    /** Vanilla would move the focus to the first button after arrow keys were used on the map. */
    @Override
    protected void setInitialFocus() {
        if (getFocused() == null) super.setInitialFocus();
    }

    private void openMap() {
        openMapAt(null);
    }

    /** Opens the map looking at a list entry, or at the whole village for null. */
    private void openMapAt(TownMapPanel.Entry entry) {
        MapScreen.playOpeningSound();
        minecraft.setScreenAndShow(new MapScreen(entry));
    }

    private void togglePanel() {
        ModSettings.get().toggle("panelOpen");
        rebuildWidgets();
    }

    private boolean panelCoversWindow() {
        return panel != null && !TownMapPane.sideBySide(width);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        BensVillagersMod.tickPendingRenames();
        syncName();
        if (panel != null && --refreshCooldown <= 0) {
            refreshCooldown = TICKS_BETWEEN_LIST_REFRESHES;
            panel.refresh();
        }
    }

    /** Shows the latest name, without overwriting what the player is typing. */
    private void syncName() {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        currentName = renaming == null ? null : VillageQueries.entryName(data, renaming);
        if (renaming != null && currentName == null) {
            // The area was deleted: what was typed for it must not go to the village.
            renaming = null;
            if (nameField.isFocused()) setFocused(null);
        }
        if (renaming == null) {
            ClientMapData.Village village = VillageQueries.currentVillage(data);
            currentName = village == null ? null : data.villageName(village);
        }
        nameField.setEditable(currentName != null);
        if (!nameField.isFocused()) {
            String shown = currentName == null ? "" : currentName;
            if (!nameField.getValue().equals(shown)) nameField.setValue(shown);
            nameField.moveCursorToStart(false); // long names show their beginning, not their end
        }
        boolean saveFailed = BensVillagersMod.ackMsg != null
                && BensVillagersMod.ackMsg.contains("FAILED")
                && System.currentTimeMillis() < BensVillagersMod.ackUntil;
        nameField.setTextColor(saveFailed ? ERROR_COLOR : TEXT_COLOR);
    }

    private void commitName() {
        String name = nameField.getValue().trim();
        setFocused(null);
        if (currentName != null && !name.isEmpty() && !name.equals(currentName)) saveName(name);
        syncName();
        if (panel != null) panel.refresh();
    }

    private void saveName(String name) {
        ClientMapData data = BensVillagersMod.CLIENT_DATA;
        if (renaming == null) {
            ClientMapData.Village village = VillageQueries.currentVillage(data);
            if (village == null) return;
            data.setVillageName(village.id(), name);
            BensVillagersMod.sendPendingRename(1, village.id(), null, "", name);
        } else if (renaming.kind() == TownMapPanel.Kind.VILLAGER) {
            data.setVillagerName(renaming.id(), name);
            BensVillagersMod.sendPendingRename(2, 0, renaming.id(), "", name);
        } else {
            RegionRecord region = data.regionRecords.get(renaming.id());
            if (region == null) return;
            data.setRegionName(region.id(), name);
            BensVillagersMod.sendPendingRegionEdit(new RegionEditPayload(
                    region.id(), RegionEditPayload.RENAME, name, region.centerX(), region.centerZ(), region.radius()));
        }
    }

    // ---- Drawing ----

    @Override
    public void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
        super.extractBackground(ctx, mouseX, mouseY, partialTick);
        if (panel != null) panel.extractBackground(ctx);
        if (panelCoversWindow()) return;
        // The loom's own art, so resource packs apply. Its slots and pattern list are
        // replaced by stretching one of the texture's plain rows.
        blitLoom(ctx, 0, 8, 0, 8);
        blitLoom(ctx, 8, 70, 4, 1);
        blitLoom(ctx, 78, 88, 78, 88);
        MapLayout.Rect field = TownMapPane.NAME_FIELD;
        ctx.blitSprite(RenderPipelines.GUI_TEXTURED, currentName == null ? FIELD_DISABLED : FIELD,
                leftPos + field.x(), topPos + field.y(), field.w(), field.h());
    }

    private void blitLoom(GuiGraphicsExtractor ctx, int y, int height, int textureY, int textureHeight) {
        ctx.blit(RenderPipelines.GUI_TEXTURED, LOOM, leftPos, topPos + y, 0f, textureY,
                imageWidth, height, imageWidth, textureHeight, 256, 256);
    }

    @Override
    protected void extractLabels(GuiGraphicsExtractor ctx, int mouseX, int mouseY) {
        if (panelCoversWindow()) return;
        String name = currentName == null ? "Loading…" : currentName;
        if (font.width(name) > TownMapPane.TITLE_MAX_W) {
            name = font.plainSubstrByWidth(name, TownMapPane.TITLE_MAX_W - font.width("…")) + "…";
        }
        ctx.text(font, name, TownMapPane.TITLE_X, TownMapPane.TITLE_Y, LABEL_COLOR, false);
        ctx.text(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, LABEL_COLOR, false);
    }

    @Override
    protected void extractSlots(GuiGraphicsExtractor ctx, int mouseX, int mouseY) {
        if (panelCoversWindow()) return;
        for (Slot slot : menu.slots) {
            if (TownMapPane.showsSlotAt(slot.y) && slot.isActive()) extractSlot(ctx, slot, mouseX, mouseY);
        }
    }

    /** Vanilla finds the slot under the mouse through this, so hidden slots can't be clicked either. */
    @Override
    protected boolean isHovering(int x, int y, int width, int height, double mouseX, double mouseY) {
        return !panelCoversWindow() && TownMapPane.showsSlotAt(y)
                && super.isHovering(x, y, width, height, mouseX, mouseY);
    }

    /** Clicking the panel with an item in hand must not throw the item on the ground. */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top) {
        if (panel != null && panel.contains(mouseX, mouseY)) return false;
        return super.hasClickedOutside(mouseX, mouseY, left, top);
    }

    // ---- Input ----

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (getFocused() instanceof EditBox box && !box.isMouseOver(event.x(), event.y())) setFocused(null);
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (nameField.isFocused() && !event.isEscape()) {
            if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
                commitName();
            } else {
                nameField.keyPressed(event);
            }
            return true; // typing must never close the window or move items
        }
        if (panel != null && panel.search().isFocused() && !event.isEscape()) {
            panel.search().keyPressed(event);
            return true;
        }
        if (event.isEscape() && panelCoversWindow()) {
            togglePanel(); // back to the window first, as with the recipe book
            return true;
        }
        return super.keyPressed(event);
    }
}

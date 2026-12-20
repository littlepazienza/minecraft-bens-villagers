package bensvillagers;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeBookTabButton;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeBookCategory;

/**
 * The recipe-book-style panel beside the Town Map window: an areas tab and a villagers tab,
 * a search box, and a page of entries. Vanilla art and positions; each entry is a vanilla
 * square with its name beside it.
 */
final class TownMapPanel {
    /** One thing the list can show. */
    record Entry(UUID id, Kind kind, String name, boolean homeless) {
        Entry(UUID id, Kind kind, String name) {
            this(id, kind, name, false);
        }
    }

    enum Kind { AREA, VILLAGER, NEW_AREA }

    /** First in the areas tab; picking it opens the map to place an area. */
    static final Entry NEW_AREA = new Entry(new UUID(0, 0), Kind.NEW_AREA, "New area");

    private static final Identifier BOOK = Identifier.withDefaultNamespace("textures/gui/recipe_book.png");
    private static final Identifier SQUARE = Identifier.withDefaultNamespace("recipe_book/slot_craftable");
    /** The red square of a recipe you lack the items for: a villager without a bed. */
    private static final Identifier RED_SQUARE = Identifier.withDefaultNamespace("recipe_book/slot_uncraftable");
    private static final WidgetSprites FORWARD = new WidgetSprites(
            Identifier.withDefaultNamespace("recipe_book/page_forward"),
            Identifier.withDefaultNamespace("recipe_book/page_forward_highlighted"));
    private static final WidgetSprites BACKWARD = new WidgetSprites(
            Identifier.withDefaultNamespace("recipe_book/page_backward"),
            Identifier.withDefaultNamespace("recipe_book/page_backward_highlighted"));
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int HOVER_COLOR = 0xFFFFFFA0;

    /** Kept while the game runs, so the panel reopens on the tab last used. */
    private static boolean villagersTab = false;

    private final Font font;
    private final int x;
    private final int y;
    private final EditBox search;
    private final RecipeBookTabButton areasTab;
    private final RecipeBookTabButton villagersTabButton;
    private final ImageButton back;
    private final ImageButton forward;
    private final List<Row> rows = new ArrayList<>();
    private List<Entry> entries = List.of();
    private int page = 0;

    TownMapPanel(Font font, int x, int y, Consumer<Entry> onPick) {
        this.font = font;
        this.x = x;
        this.y = y;
        areasTab = tab(0, new ItemStack(ModBlocks.TOWN_MAP), false);
        villagersTabButton = tab(1, new ItemStack(Items.VILLAGER_SPAWN_EGG), true);
        MapLayout.Rect s = TownMapPane.SEARCH;
        search = new EditBox(font, x + s.x(), y + s.y(), s.w(), s.h(), Component.translatable("itemGroup.search"));
        search.setMaxLength(50);
        search.setTextColor(TEXT_COLOR);
        search.setHint(Component.translatable("gui.recipebook.search_hint")
                .withStyle(EditBox.SEARCH_HINT_STYLE));
        search.setResponder(text -> {
            page = 0;
            refresh();
        });
        for (int i = 0; i < TownMapPane.ROWS; i++) {
            MapLayout.Rect r = TownMapPane.row(i);
            rows.add(new Row(x + r.x(), y + r.y(), r.w(), r.h(), onPick));
        }
        back = arrow(TownMapPane.PAGE_BACK, BACKWARD, -1);
        forward = arrow(TownMapPane.PAGE_FORWARD, FORWARD, 1);
        selectTab(villagersTab);
    }

    private RecipeBookTabButton tab(int index, ItemStack icon, boolean villagers) {
        MapLayout.Rect r = TownMapPane.tab(index);
        return new RecipeBookTabButton(x + r.x(), y + r.y(),
                new RecipeBookComponent.TabInfo(icon, Optional.empty(), new RecipeBookCategory()),
                button -> selectTab(villagers));
    }

    private ImageButton arrow(MapLayout.Rect r, WidgetSprites sprites, int step) {
        return new ImageButton(x + r.x(), y + r.y(), r.w(), r.h(), sprites, button -> {
            page += step;
            showPage();
        }, CommonComponents.EMPTY);
    }

    List<AbstractWidget> widgets() {
        List<AbstractWidget> all = new ArrayList<>(List.of(search, areasTab, villagersTabButton, back, forward));
        all.addAll(rows);
        return all;
    }

    EditBox search() {
        return search;
    }

    boolean contains(double mouseX, double mouseY) {
        return (mouseX >= x && mouseX < x + TownMapPane.PANEL_WIDTH
                && mouseY >= y && mouseY < y + TownMapPane.HEIGHT)
                || areasTab.isMouseOver(mouseX, mouseY) || villagersTabButton.isMouseOver(mouseX, mouseY);
    }

    private void selectTab(boolean villagers) {
        villagersTab = villagers;
        if (villagers) {
            areasTab.unselect();
            villagersTabButton.select();
        } else {
            villagersTabButton.unselect();
            areasTab.select();
        }
        page = 0;
        refresh();
    }

    /** Re-reads the current village's entries; cheap enough to call a few times a second. */
    void refresh() {
        entries = VillageQueries.listEntries(BensVillagersMod.CLIENT_DATA, villagersTab, search.getValue().trim());
        showPage();
    }

    private void showPage() {
        int pages = TownMapPane.pageCount(entries.size());
        page = Math.max(0, Math.min(page, pages - 1));
        for (int i = 0; i < rows.size(); i++) {
            int index = page * TownMapPane.ROWS + i;
            rows.get(i).show(index < entries.size() ? entries.get(index) : null);
        }
        back.visible = page > 0;
        forward.visible = page < pages - 1;
    }

    /** The panel and page number; the widgets draw themselves on top. */
    void extractBackground(GuiGraphicsExtractor ctx) {
        ctx.blit(RenderPipelines.GUI_TEXTURED, BOOK, x, y, 1f, 1f,
                TownMapPane.PANEL_WIDTH, TownMapPane.HEIGHT, 256, 256);
        int pages = TownMapPane.pageCount(entries.size());
        if (pages > 1) {
            Component label = Component.translatable("gui.recipebook.page", page + 1, pages);
            ctx.text(font, label, x + TownMapPane.PAGE_TEXT_X - font.width(label) / 2,
                    y + TownMapPane.PAGE_TEXT_Y, TEXT_COLOR);
        }
    }

    /** A vanilla entry square with the entry's name beside it. */
    private final class Row extends AbstractWidget {
        private final Consumer<Entry> onPick;
        private Entry entry;
        private ItemStack icon = ItemStack.EMPTY;
        private List<FormattedCharSequence> lines = List.of();

        Row(int x, int y, int width, int height, Consumer<Entry> onPick) {
            super(x, y, width, height, CommonComponents.EMPTY);
            this.onPick = onPick;
        }

        void show(Entry next) {
            visible = next != null;
            if (next == null || next.equals(entry)) return;
            entry = next;
            icon = switch (next.kind()) {
                case VILLAGER -> new ItemStack(Items.VILLAGER_SPAWN_EGG);
                case AREA -> new ItemStack(ModBlocks.TOWN_MAP);
                case NEW_AREA -> ItemStack.EMPTY;
            };
            setMessage(Component.literal(next.name()));
            List<FormattedCharSequence> wrapped = font.split(getMessage(), width - TownMapPane.ROW_TEXT_X);
            lines = wrapped.subList(0, Math.min(2, wrapped.size()));
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            onPick.accept(entry);
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float partialTick) {
            ctx.blitSprite(RenderPipelines.GUI_TEXTURED, entry.homeless() ? RED_SQUARE : SQUARE, getX(), getY(), height, height);
            if (entry.kind() == Kind.NEW_AREA) {
                // A plus sign with the shadow that item counts have.
                plus(ctx, getX() + 13, getY() + 13, 0xFF3F3F3F);
                plus(ctx, getX() + 12, getY() + 12, TEXT_COLOR);
            } else {
                ctx.fakeItem(icon, getX() + 4, getY() + 4);
            }
            int textY = getY() + (height - lines.size() * 10) / 2 + 1;
            for (FormattedCharSequence line : lines) {
                ctx.text(font, line, getX() + TownMapPane.ROW_TEXT_X, textY,
                        isHoveredOrFocused() ? HOVER_COLOR : TEXT_COLOR);
                textY += 10;
            }
        }

        private static void plus(GuiGraphicsExtractor ctx, int x, int y, int color) {
            ctx.fill(x - 4, y - 1, x + 5, y + 2, color);
            ctx.fill(x - 1, y - 4, x + 2, y + 5, color);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}

package bensvillagers;

import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ItemTabButton;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** The panel's two tabs: the recipe book's own tabs. */
final class PanelTabs {
    private static final WidgetSprites SPRITES = new WidgetSprites(
            Identifier.withDefaultNamespace("recipe_book/tab"), Identifier.withDefaultNamespace("recipe_book/tab_selected"));

    /** The tabs only switch what the panel lists; they hold no widgets of their own. */
    private record Empty() implements Tab {
        public void visitChildren(Consumer<AbstractWidget> visitor) {}
        public void doLayout(ScreenRectangle area) {}
        public Layout getLayout() { return null; }
    }

    private final Tab areasTab = new Empty(), villagersTab = new Empty();
    private final TabManager manager;
    private final ItemTabButton areas, villagers;
    private boolean ready;

    /** @param onPick told true when the villagers tab is picked, false for areas */
    PanelTabs(int areasX, int areasY, ItemStack areasIcon, int villagersX, int villagersY, ItemStack villagersIcon,
            Consumer<Boolean> onPick) {
        manager = new TabManager(w -> {}, w -> {}, tab -> { if (ready) onPick.accept(tab == villagersTab); }, tab -> {});
        Function<Tab, ItemTabButton.Builder> builder = tab -> ItemTabButton.builder(manager, tab, SPRITES)
                .size(35, 27).message(CommonComponents.EMPTY).xOffsetWhenSelected(-2);
        areas = builder.apply(areasTab).icon(areasIcon).build();
        villagers = builder.apply(villagersTab).icon(villagersIcon).build();
        areas.setPosition(areasX, areasY);
        villagers.setPosition(villagersX, villagersY);
        ready = true;
    }

    AbstractWidget areas() {
        return areas;
    }

    AbstractWidget villagers() {
        return villagers;
    }

    void select(boolean villagersTab) {
        ready = false;
        manager.setCurrentTab(villagersTab ? this.villagersTab : areasTab, false);
        ready = true;
    }
}

package bensvillagers;

import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import net.minecraft.client.gui.screens.recipebook.RecipeBookTabButton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeBookCategory;

/** The panel's two tabs: the recipe book's own tabs. */
final class PanelTabs {
    private final RecipeBookTabButton areas, villagers;

    /** @param onPick told true when the villagers tab is picked, false for areas */
    PanelTabs(int areasX, int areasY, ItemStack areasIcon, int villagersX, int villagersY, ItemStack villagersIcon,
            Consumer<Boolean> onPick) {
        areas = new RecipeBookTabButton(areasX, areasY,
                new RecipeBookComponent.TabInfo(areasIcon, Optional.empty(), new RecipeBookCategory()), b -> onPick.accept(false));
        villagers = new RecipeBookTabButton(villagersX, villagersY,
                new RecipeBookComponent.TabInfo(villagersIcon, Optional.empty(), new RecipeBookCategory()), b -> onPick.accept(true));
    }

    AbstractWidget areas() {
        return areas;
    }

    AbstractWidget villagers() {
        return villagers;
    }

    void select(boolean villagersTab) {
        (villagersTab ? areas : villagers).unselect();
        (villagersTab ? villagers : areas).select();
    }
}

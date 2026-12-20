package bensvillagers.ui;

import bensvillagers.MapCanvas;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Sidebar list entry: a square item slot (fill + outline, theme colors) with
 * the item icon inside it and the entry name beside it. Entries stack one
 * column down the sidebar; clicking one runs {@link #onAction} (the area or
 * villager selection).
 * <p>
 * Drawn through {@link AbstractWidget#extractRenderState} with the real
 * {@link GuiGraphicsExtractor}; no tooltip, no custom button face — just a
 * vanilla slot tile like the creative inventory.
 * <p>
 * Mutable: {@link #set} reconfigures an existing instance for a new row so
 * the widget pool can re-allocate without per-frame object churn.
 */
public class SlotRowWidget extends AbstractWidget {
    private ItemStack stack;
    private String name;
    private boolean selected;
    private Runnable onAction;

    public SlotRowWidget(int x, int y, int boxSize, ItemStack stack, String name,
                         boolean selected, Runnable onAction) {
        super(x, y, boxSize + UiTheme.PAD_MD + net.minecraft.client.Minecraft.getInstance().font.width(name),
                boxSize, Component.literal(name));
        this.stack = stack;
        this.name = name;
        this.selected = selected;
        this.onAction = onAction;
    }

    /** Reuse this widget for a new row without re-allocating — avoids per-frame GC
     *  that degraded performance after the panel stayed open for long sessions. */
    public void set(int x, int y, int boxSize, ItemStack stack, String name,
                    boolean selected, Runnable onAction) {
        setX(x);
        setY(y);
        setWidth(boxSize + UiTheme.PAD_MD + net.minecraft.client.Minecraft.getInstance().font.width(name));
        setHeight(boxSize);
        this.stack = stack;
        this.name = name;
        this.selected = selected;
        this.onAction = onAction;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        if (onAction != null) onAction.run();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor ctx, int x, int y, float delta) {
        int box = this.height;
        int face = selected ? UiTheme.ROW_FILL_SELECTED
                : (isHovered ? UiTheme.ROW_FILL_HOVER : UiTheme.ROW_FILL);
        // Square slot face.
        ctx.fill(x, y, x + box, y + box, face);
        if (selected) {
            ctx.fill(x, y, x + 3, y + box, UiTheme.ACCENT);
            ctx.outline(x, y, box, box, UiTheme.ACCENT_DARK);
        } else {
            ctx.outline(x, y, box, box, UiTheme.panelBorder());
        }
        // Item icon inside the square slot.
        ctx.item(stack, x + UiTheme.BORDER, y + UiTheme.BORDER);
        // Entry name beside the square.
        Font f = net.minecraft.client.Minecraft.getInstance().font;
        ctx.text(f, name, x + box + UiTheme.PAD_MD, y + (box - 9) / 2 + 1,
                UiTheme.TEXT_ON_PANEL, false);
    }
}

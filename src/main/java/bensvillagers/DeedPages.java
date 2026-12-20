package bensvillagers;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Lays out what a deed book says, for vanilla's book screen. */
final class DeedPages {
    /** Lines on a page of a vanilla book, and letters that are sure to fit on one. */
    static final int LINES = 14;
    private static final int LETTERS = 19;

    private final List<Component> pages = new ArrayList<>();
    private MutableComponent page;
    private int used;

    private DeedPages() {}

    /** Puts a blank line between blocks, and starts a new page rather than split one that fits on a page. */
    static List<Component> of(List<List<Component>> blocks) {
        DeedPages out = new DeedPages();
        for (List<Component> block : blocks) {
            int height = block.stream().mapToInt(DeedPages::height).sum();
            if (out.page == null || out.used + 1 + height > LINES) {
                out.newPage();
            } else {
                out.page.append("\n");
                out.used++;
            }
            for (Component line : block) out.add(line);
        }
        return out.pages;
    }

    private void newPage() {
        page = Component.empty();
        pages.add(page);
        used = 0;
    }

    private void add(Component line) {
        if (used + height(line) > LINES) newPage();
        if (used > 0) page.append("\n");
        page.append(line);
        used += height(line);
    }

    /** Lines a text needs at most, as long ones wrap. */
    static int height(Component line) {
        return Math.max(1, (line.getString().length() + LETTERS - 1) / LETTERS);
    }
}

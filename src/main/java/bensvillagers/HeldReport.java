package bensvillagers;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** The inspector's report in a player's own hands: an open folder, held where the game holds a map. */
public final class HeldReport {
    private static final RenderType FOLDER = RenderTypes.text(
            Identifier.fromNamespaceAndPath(BensVillagersMod.MOD_ID, "textures/map/case_report.png"));
    /** As a map: 128 across, and 7 more around it. */
    private static final float EDGE = 7, SIZE = 128;
    /** Where on the sheet the writing goes. */
    private static final float LEFT = 11, TOP = 13, WIDTH = 106, HEIGHT = 107;
    /** Small enough that a line with coordinates in it fits, and smaller only for a long report. */
    private static final float LARGEST = 0.66f, SMALLEST = 0.5f;

    private HeldReport() {}

    public static boolean isReport(ItemStack stack) {
        return stack.is(ModItems.CASE_REPORT) && stack.has(ModItems.REPORT);
    }

    public static void submit(PoseStack pose, SubmitNodeCollector collector, int light, ItemStack stack) {
        // The same steps as for a map.
        pose.rotateDegrees(Axis.YP, 180);
        pose.rotateDegrees(Axis.ZP, 180);
        pose.scale(0.38f, 0.38f, 0.38f);
        pose.translate(-0.5f, -0.5f, 0);
        pose.scale(1 / SIZE, 1 / SIZE, 1 / SIZE);
        float to = SIZE + EDGE;
        collector.submitCustomGeometry(pose, FOLDER, (at, out) -> {
            out.addVertex(at, -EDGE, to, 0).setColor(-1).setUv(0, 1).setLight(light);
            out.addVertex(at, to, to, 0).setColor(-1).setUv(1, 1).setLight(light);
            out.addVertex(at, to, -EDGE, 0).setColor(-1).setUv(1, 0).setLight(light);
            out.addVertex(at, -EDGE, -EDGE, 0).setColor(-1).setUv(0, 0).setLight(light);
        });
        Component text = stack.get(ModItems.REPORT);
        if (text == null) return;
        Font font = Minecraft.getInstance().font;
        float scale = LARGEST;
        List<FormattedCharSequence> lines = font.split(text, (int) (WIDTH / scale));
        while (lines.size() * font.lineHeight * scale > HEIGHT && scale > SMALLEST) {
            scale -= 0.05f;
            lines = font.split(text, (int) (WIDTH / scale));
        }
        pose.pushPose();
        pose.translate(LEFT, TOP, -0.1f);
        pose.scale(scale, scale, 1);
        for (int i = 0; i < lines.size(); i++) {
            collector.submitText(pose, 0, i * font.lineHeight, lines.get(i), false, Font.DisplayMode.NORMAL, light, 0xFF000000, 0, 0);
        }
        pose.popPose();
    }
}

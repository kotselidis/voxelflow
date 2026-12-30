package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.kotselidis.voxelflow.mod.Figures;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/** Shows in a corner how fast the flow field is solved and how good the forecasts are, and has a key that switches between the GPU and the CPU. */
public final class FiguresDisplay implements ClientModInitializer {
    private static final int X = 6;
    private static final int Y = 6;
    private static final int WIDTH = 164;
    /** Where it ends. */
    static final int RIGHT = X + WIDTH;
    private static final int LINE = 12;
    private static final int BAR = 62;
    private static final int BACKGROUND = 0xB0101418;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GREY = 0xFF9AA4AE;
    private static final int CYAN = 0xFF2BD9FF;
    private static final int GOLD = 0xFFFFB840;

    // Only touched by the render thread.
    private Figures figures;

    @Override
    public void onInitializeClient() {
        KeyMapping key = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.voxelflow.solver", InputConstants.KEY_J, KeyMapping.Category.MISC));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (key.consumeClick()) {
                if (mc.player != null) {
                    // The server decides who may.
                    mc.player.connection.sendCommand("voxelflow solver switch");
                }
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(Figures.TYPE, (next, context) -> figures = next.width() == 0 ? null : next);
        ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> mc.execute(() -> figures = null));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("voxelflow", "figures"), this::draw);
    }

    private void draw(GuiGraphicsExtractor out) {
        Figures f = figures;
        if (f == null) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        boolean forecasts = f.simpleMiss() > 0;
        out.fill(X, Y, X + WIDTH, Y + (forecasts ? 7 : 4) * LINE + 6, BACKGROUND);
        out.text(font, "Flow field " + f.width() + " x " + f.depth(), X + 5, Y + 5, WHITE);
        double most = Math.max(f.gpu(), f.cpu());
        bar(out, font, "GPU", f.gpu(), most, " ms", f.onGpu(), CYAN, Y + 5 + LINE);
        bar(out, font, "CPU", f.cpu(), most, " ms", !f.onGpu(), GOLD, Y + 5 + 2 * LINE);
        out.text(font, f.walking() + " walking, solved " + f.perSecond() + "/s", X + 5, Y + 5 + 3 * LINE, GREY);
        if (forecasts) {
            boolean better = f.learnedMiss() < f.simpleMiss();
            double worst = Math.max(f.learnedMiss(), f.simpleMiss());
            out.text(font, "Forecast, blocks off", X + 5, Y + 5 + 4 * LINE, WHITE);
            bar(out, font, "Net", f.learnedMiss(), worst, "", better, CYAN, Y + 5 + 5 * LINE);
            bar(out, font, "Rule", f.simpleMiss(), worst, "", !better, GOLD, Y + 5 + 6 * LINE);
        }
    }

    private static void bar(GuiGraphicsExtractor out, Font font, String name, float size, double most, String unit, boolean used, int color, int y) {
        out.text(font, name, X + 5, y, used ? color : GREY);
        int from = X + 30;
        if (size > 0) {
            out.fill(from, y + 1, from + Math.max(1, (int) Math.round(BAR * size / most)), y + 7, used ? color : GREY);
        }
        out.text(font, size > 0 ? String.format(Locale.ROOT, "%.1f%s", size, unit) : "not tried", from + BAR + 6, y, used ? WHITE : GREY);
    }
}

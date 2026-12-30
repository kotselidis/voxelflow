package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.mod.Flying;
import io.github.kotselidis.voxelflow.mod.Shot;
import io.github.kotselidis.voxelflow.mod.Whirlwind;
import io.github.kotselidis.voxelflow.mod.client.CameraWork.View;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/** Films the show with captions, and shows the pilot of a whirlwind how they are doing. All methods run on the render thread. */
public final class ShowDisplay implements ClientModInitializer {
    private static final int WHITE = 0xFFFFFF;
    private static final int CYAN = 0xFF2BD9FF;
    private static final int GREY = 0xFFB8C0C8;
    private static final int BACKGROUND = 0x101418;
    private static final int FADE_TICKS = 8;
    private static final double CLEARANCE = 4;

    /** Null when there is no show. */
    private Shot shot;
    private long age;
    /** By how much the whole take is raised to stay above the land. */
    private double raised;
    /** What the camera looks at while it follows a whirlwind, now and a tick ago. */
    private Vec3 target;
    private Vec3 lastTarget;
    private boolean cinematic;
    private Flying.Score score;
    private boolean leaving;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Shot.TYPE, (next, context) -> take(context.client(), next));
        ClientPlayNetworking.registerGlobalReceiver(Flying.Score.TYPE, (next, context) -> score = next);
        ClientPlayConnectionEvents.DISCONNECT.register((listener, mc) -> mc.execute(() -> {
            end();
            score = null;
        }));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        CameraWork.setShow(this::view);
        // Captions go where the chat is, and there is nothing to aim at.
        for (Identifier id : new Identifier[]{VanillaHudElements.CROSSHAIR, VanillaHudElements.CHAT}) {
            HudElementRegistry.replaceElement(id, element -> out -> {
                if (!CameraWork.isTaken()) {
                    element.extractRenderState(out);
                }
            });
        }
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("voxelflow", "show"), this::draw);
    }

    private void take(Minecraft mc, Shot next) {
        if (next.ticks() == 0 || mc.level == null) {
            end();
            return;
        }
        if (shot == null) {
            cinematic = Looks.isOn();
            Looks.set(true);
        }
        // Two takes of the same whirlwind go on without a cut.
        if (!next.whirlwind()) {
            target = null;
        }
        shot = next;
        age = 0;
        raised = 0;
        for (int i = 0; i <= 8; i++) {
            Vec3 p = next.from().lerp(next.to(), i / 8.0);
            raised = Math.max(raised, mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(p.x), Mth.floor(p.z)) + CLEARANCE - p.y);
        }
    }

    private void end() {
        if (shot != null) {
            Looks.set(cinematic);
        }
        shot = null;
        target = null;
    }

    private void tick(Minecraft mc) {
        if (shot != null && !mc.isPaused()) {
            age++;
            if (shot.whirlwind()) {
                Vec3 foot = WhirlwindRenderer.foot(1);
                Vec3 wanted = foot == null ? shot.at() : foot.add(0, 9, 0);
                lastTarget = target == null ? wanted : target;
                target = lastTarget.lerp(wanted, 0.2);
            }
        }
        // The key may still be down from before.
        boolean wasLeaving = leaving;
        leaving = mc.options.keyShift.isDown();
        if (leaving && !wasLeaving && CameraWork.isTaken() && ClientPlayNetworking.canSend(Flying.Leave.TYPE)) {
            ClientPlayNetworking.send(new Flying.Leave());
        }
    }

    private View view(float partial) {
        if (shot == null) {
            return null;
        }
        double t = Math.clamp((age + partial) / shot.ticks(), 0, 1);
        double eased = t * t * (3 - 2 * t);
        Vec3 from = shot.from().lerp(shot.to(), eased).add(0, raised, 0);
        return View.towards(from, shot.whirlwind() && target != null ? lastTarget.lerp(target, partial) : shot.at().lerp(shot.toAt(), eased));
    }

    private void draw(GuiGraphicsExtractor out) {
        Minecraft mc = Minecraft.getInstance();
        Whirlwind steered = WhirlwindRenderer.steered();
        if (steered == null) {
            score = null;
        } else if (mc.level != null) {
            drawScore(out, mc.font, steered, mc.level.getGameTime());
        }
        if (shot != null) {
            float shown = Math.clamp(Math.min(age, shot.ticks() - age) / (float) FADE_TICKS, 0f, 1f);
            if (shown > 0.05f) {
                drawCaption(out, mc.font, shot.caption(), shown);
            }
        }
    }

    private static void drawCaption(GuiGraphicsExtractor out, Font font, String caption, float shown) {
        String[] lines = caption.split("\n");
        int width = 0;
        for (String line : lines) {
            width = Math.max(width, font.width(line));
        }
        // Bigger letters where there is room for them.
        float scale = Math.clamp((out.guiWidth() - 40f) / width, 0.5f, 1.5f);
        int height = lines.length * 12;
        out.pose().pushMatrix();
        out.pose().translate(out.guiWidth() / 2f, out.guiHeight() - 24 - height * scale);
        out.pose().scale(scale, scale);
        out.fill(-width / 2 - 8, -6, width / 2 + 8, height + 3, (int) (0xA0 * shown) << 24 | BACKGROUND);
        for (int i = 0; i < lines.length; i++) {
            out.centeredText(font, lines[i], 0, i * 12, (int) (255 * shown) << 24 | WHITE);
        }
        out.pose().popMatrix();
    }

    private void drawScore(GuiGraphicsExtractor out, Font font, Whirlwind whirlwind, long now) {
        int seconds = (int) Math.max(0, (whirlwind.from() + whirlwind.ticks() - now) / 20);
        String caught = score == null ? "Catch the villagers!" : "Caught " + score.caught();
        String guess = score == null || score.miss() == 0 ? "They are still watching you"
                : String.format(Locale.ROOT, "Their guess is %.1f blocks off", score.miss());
        String keys = "Walk and look to steer, sneak to stop";
        String head = String.format(Locale.ROOT, "%s  %d:%02d", caught, seconds / 60, seconds % 60);
        int half = Math.max(Math.max(font.width(keys), font.width(guess)), (int) (1.5f * font.width(head))) / 2 + 8;
        // Beside the figures, if they are there.
        int x = Math.max(out.guiWidth() / 2, FiguresDisplay.RIGHT + 6 + half);
        out.fill(x - half, 4, x + half, 58, 0xA0000000 | BACKGROUND);
        out.pose().pushMatrix();
        out.pose().translate(x, 9);
        out.pose().scale(1.5f, 1.5f);
        out.centeredText(font, head, 0, 0, 0xFF000000 | WHITE);
        out.pose().popMatrix();
        out.centeredText(font, guess, x, 28, CYAN);
        out.centeredText(font, keys, x, 43, GREY);
    }
}

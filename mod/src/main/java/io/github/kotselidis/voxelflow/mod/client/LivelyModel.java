package io.github.kotselidis.voxelflow.mod.client;

import io.github.kotselidis.voxelflow.mod.Mood;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.model.npc.VillagerModel;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;

import java.util.EnumSet;
import java.util.Set;

/**
 * A villager with elbows, knees and a face. The body uses the game's own textures, so all clothes fit; face and hands
 * are a second model with a texture of their own, which moves in the same way.
 */
final class LivelyModel extends VillagerModel {
    private static final float ELBOW = 4;
    private static final float KNEE = 6;
    private static final float HIP = 12;
    private static final float SHOULDER = 3;
    private static final float EYE = 2.1f;
    /** As high as glasses and eye patches are. */
    private static final float EYE_HEIGHT = -3.65f;

    private static final Set<Direction> FRONT = EnumSet.of(Direction.NORTH);
    /** For parts that stick out. */
    private static final Set<Direction> SEEN = EnumSet.of(Direction.NORTH, Direction.UP, Direction.DOWN);

    /** One arm, in radians. */
    private record Arm(float swing, float turn, float spread, float bend, float inwards) {
        Arm towards(Arm other, float share) {
            return new Arm(Mth.lerp(share, swing, other.swing), Mth.lerp(share, turn, other.turn), Mth.lerp(share, spread, other.spread),
                    Mth.lerp(share, bend, other.bend), Mth.lerp(share, inwards, other.inwards));
        }
    }

    private final ModelPart root;
    private final ModelPart head;
    private final ModelPart body;
    private final ModelPart skirt;
    private final ModelPart[] arms;
    private final ModelPart[] legs;
    /** Null for the body. */
    private final Face face;

    LivelyModel(ModelPart root) {
        super(root);
        this.root = root;
        head = root.getChild("head");
        body = root.getChild("body");
        skirt = root.getChild("skirt");
        arms = new ModelPart[]{root.getChild("right_arm"), root.getChild("left_arm")};
        legs = new ModelPart[]{root.getChild("right_leg"), root.getChild("left_leg")};
        face = head.hasChild("mouth") ? new Face(head) : null;
    }

    static ModelPart body(boolean withHead) {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition head = root.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 0).addBox(-4, -10, -4, 8, 10, 8), PartPose.ZERO);
        PartDefinition hat = head.addOrReplaceChild("hat", CubeListBuilder.create().texOffs(32, 0)
                .addBox(-4, -10, -4, 8, 10, 8, new CubeDeformation(0.51f)), PartPose.ZERO);
        hat.addOrReplaceChild("hat_rim", CubeListBuilder.create().texOffs(30, 47).addBox(-8, -8, -6, 16, 16, 1), PartPose.rotation(-Mth.HALF_PI, 0, 0));
        // Shorter than usual, or there would be no room for a mouth.
        head.addOrReplaceChild("nose", CubeListBuilder.create().texOffs(24, 0).addBox(-1, -2.6f, -6, 2, 3, 2), PartPose.offset(0, -2, 0));
        root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(16, 20).addBox(-4, 0, -3, 8, 12, 6)
                .texOffs(0, 38).addBox(-4, 0, -3, 8, 12, 6, new CubeDeformation(0.5f)), PartPose.ZERO);
        // The lower part of the robe, which swings.
        root.addOrReplaceChild("skirt", CubeListBuilder.create().texOffs(0, 50)
                .addBox(-4, 0, -3, 8, 8, 6, new CubeDeformation(0.56f)), PartPose.offset(0, HIP, 0));
        root.addOrReplaceChild("arms", CubeListBuilder.create(), PartPose.offsetAndRotation(0, 3, -1, -0.75f, 0, 0));
        for (int i = 0; i < 2; i++) {
            boolean left = i == 1;
            float side = left ? 1 : -1;
            String name = left ? "left_" : "right_";
            CubeDeformation inner = new CubeDeformation(-0.03f);
            root.addOrReplaceChild(name + "arm", CubeListBuilder.create().texOffs(44, 22).mirror(left).addBox(-2, -2, -2, 4, 6, 4), PartPose.offset(6 * side, SHOULDER, 0))
                    .addOrReplaceChild("fore", CubeListBuilder.create().texOffs(44, 25).mirror(left).addBox(-2, -1, -2, 4, 5, 4, inner), PartPose.offset(0, ELBOW, 0));
            root.addOrReplaceChild(name + "leg", CubeListBuilder.create().texOffs(0, 22).mirror(left).addBox(-2, 0, -2, 4, 6, 4), PartPose.offset(2 * side, HIP, 0))
                    .addOrReplaceChild("shin", CubeListBuilder.create().texOffs(0, 27).mirror(left).addBox(-2, -1, -2, 4, 7, 4, inner), PartPose.offset(0, KNEE, 0));
        }
        if (!withHead) {
            root.clearChild("head").clearRecursively();
        }
        return LayerDefinition.create(mesh, 64, 64).bakeRoot();
    }

    /** Its texture has a patch of 16 by 8 for each colour, see {@link LivelyTextures}. */
    static ModelPart face() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition head = root.addOrReplaceChild("head", CubeListBuilder.create(), PartPose.ZERO);
        for (String part : new String[]{"body", "skirt", "arms"}) {
            root.addOrReplaceChild(part, CubeListBuilder.create(), PartPose.ZERO);
        }
        for (int i = 0; i < 2; i++) {
            float side = i == 1 ? 1 : -1;
            String name = i == 1 ? "left_" : "right_";
            PartDefinition eye = head.addOrReplaceChild(name + "eye", colour(2, 0).addBox(-1, -0.75f, -0.06f, 2, 1.5f, 0.1f, FRONT), PartPose.offset(EYE * side, EYE_HEIGHT, -4));
            eye.addOrReplaceChild("iris", colour(3, 0).addBox(-0.55f, -0.6f, -0.1f, 1.1f, 1.2f, 0.06f, FRONT), PartPose.ZERO)
                    .addOrReplaceChild("pupil", colour(0, 1).addBox(-0.3f, -0.35f, -0.13f, 0.6f, 0.7f, 0.06f, FRONT)
                            .texOffs(32, 0).addBox(0.05f, -0.45f, -0.16f, 0.3f, 0.3f, 0.05f, FRONT), PartPose.ZERO);
            head.addOrReplaceChild(name + "lid", colour(0, 0).addBox(-1.1f, 0, -0.2f, 2.2f, 1.6f, 0.2f, SEEN), PartPose.offset(EYE * side, EYE_HEIGHT - 0.8f, -4));
            head.addOrReplaceChild(name + "lash", colour(1, 0).addBox(-1.1f, -0.1f, -0.24f, 2.2f, 0.2f, 0.2f, FRONT), PartPose.offset(EYE * side, EYE_HEIGHT - 0.8f, -4));
            head.addOrReplaceChild(name + "bag", colour(0, 0).addBox(-1.1f, -1.6f, -0.19f, 2.2f, 1.6f, 0.2f, SEEN), PartPose.offset(EYE * side, EYE_HEIGHT + 0.8f, -4));
            head.addOrReplaceChild(name + "brow", colour(1, 0).addBox(-1.25f, -0.3f, -0.2f, 2.5f, 0.6f, 0.25f, SEEN), PartPose.offset(EYE * side, EYE_HEIGHT - 1.55f, -4.05f));
            head.addOrReplaceChild(name + "corner", colour(1, 1).addBox(-0.4f, -0.12f, -0.07f, 0.8f, 0.24f, 0.1f, FRONT), PartPose.offset(1.4f * side, -1, -4));
            root.addOrReplaceChild(name + "arm", CubeListBuilder.create(), PartPose.offset(6 * side, SHOULDER, 0))
                    .addOrReplaceChild("fore", CubeListBuilder.create().texOffs(0, 16).addBox(-1.6f, 3.9f, -1.6f, 3.2f, 2.2f, 3.2f)
                            .addBox(-1.6f * side - 0.5f, 3.6f, -2.3f, 1, 1.6f, 1), PartPose.offset(0, ELBOW, 0));
            root.addOrReplaceChild(name + "leg", CubeListBuilder.create(), PartPose.offset(2 * side, HIP, 0))
                    .addOrReplaceChild("shin", CubeListBuilder.create(), PartPose.offset(0, KNEE, 0));
        }
        head.addOrReplaceChild("mouth", colour(1, 1).addBox(-1.4f, 0, -0.05f, 2.8f, 1, 0.08f, FRONT), PartPose.offset(0, -1, -4));
        head.addOrReplaceChild("teeth", colour(2, 1).addBox(-1.1f, 0, -0.08f, 2.2f, 0.28f, 0.05f, FRONT), PartPose.offset(0, -1, -4));
        head.addOrReplaceChild("lip", colour(3, 1).addBox(-1.2f, 0, -0.18f, 2.4f, 0.28f, 0.2f, SEEN), PartPose.offset(0, -1, -4));
        return LayerDefinition.create(mesh, 64, 64).bakeRoot();
    }

    private static CubeListBuilder colour(int column, int row) {
        return CubeListBuilder.create().texOffs(16 * column, 8 * row);
    }

    @Override
    public void setupAnim(VillagerRenderState state) {
        super.setupAnim(state);
        if (!(state instanceof LivelyState s) || !s.lively) {
            return;
        }
        float time = s.ageInTicks + s.phase * 500;
        float stride = s.walkAnimationPos * 0.6662f;
        float speed = Math.min(1, s.walkAnimationSpeed);
        float still = 1 - Math.min(1, speed * 4);
        float fear = s.mood(Mood.AFRAID);
        float doubt = s.mood(Mood.DOUBTFUL);
        float sad = s.mood(Mood.SAD);
        float breath = Mth.sin(time * 0.09f) * (0.5f + 0.5f * fear);
        float sway = Mth.sin(time * 0.031f) * still;

        // Everything above the hip leans forward from there.
        float lean = 0.06f * speed + 0.26f * s.running + 0.07f * sad - 0.05f * doubt * still;
        float shiftX = sway * 0.35f;
        float neckY = HIP - HIP * Mth.cos(lean) - 0.12f * breath;
        float neckZ = -HIP * Mth.sin(lean);
        root.y -= Math.abs(Mth.sin(stride)) * (0.3f * speed + 1.1f * s.running);
        body.xRot = lean;
        body.zRot = -shiftX / HIP;
        body.yRot = Mth.cos(stride) * 0.12f * speed;
        body.setPos(shiftX, neckY, neckZ);
        head.setPos(shiftX, neckY, neckZ);
        head.yRot += s.glance;
        head.xRot += 0.18f * sad + s.speaking * (0.05f * Mth.sin(time * 0.33f) + 0.06f * s.mouthOpen);
        head.zRot += 0.13f * doubt + 0.03f * sway + 0.05f * s.speaking * Mth.sin(time * 0.17f);

        for (int i = 0; i < 2; i++) {
            float side = i == 0 ? -1 : 1;
            float step = stride + (i == 0 ? 0 : Mth.PI);
            legs[i].xRot = Mth.cos(step) * speed * (0.6f + 0.45f * s.running) - 0.15f * s.running;
            legs[i].getChild("shin").xRot = Math.max(0, Mth.sin(step)) * speed * (0.5f + 1.1f * s.running) + 0.15f * s.running;
            pose(i, side, s, time, step, still, fear);
            arms[i].setPos(6 * side + shiftX, neckY + SHOULDER * Mth.cos(lean) - 0.15f * breath, neckZ + SHOULDER * Mth.sin(lean) + side * body.yRot * -4);
        }

        // The robe gives way to the legs and gets left behind a little.
        skirt.xRot = 0.10f * speed + 0.28f * s.running + 0.05f * Mth.sin(stride * 2) * s.running;
        skirt.zScale = 1 + 0.22f * speed + 0.25f * s.running;
        skirt.yScale = 1 - 0.22f * s.running;
        if (face != null) {
            head.visible = s.faceSeen;
            if (s.faceSeen) {
                face.pose(s);
            }
        }
    }

    private void pose(int i, float side, LivelyState s, float time, float step, float still, float fear) {
        float speed = Math.min(1, s.walkAnimationSpeed);
        // Arms go against the legs.
        float swing = Mth.cos(step + Mth.PI);
        Arm arm = new Arm(swing * 0.75f * speed, 0, -0.05f * side, -0.2f - 0.15f * speed, 0);
        // On top of each other, in front of the chest.
        Arm folded = new Arm(-0.78f + 0.02f * side, 0, 0, -0.1f, 1.42f * side);
        arm = arm.towards(folded, s.holds ? 1 : still * (1 - s.speaking));
        Arm running = new Arm(swing * 1.05f, 0, -0.12f * side, -1.5f, 0.25f * side);
        arm = arm.towards(running, s.running);
        // Some throw their arms up, others just run.
        if (s.phase < 0.55f) {
            float wave = Mth.sin(time * 0.75f + i * 2.1f);
            Arm panic = new Arm(-2.75f + 0.3f * wave, 0, -0.25f * side + 0.15f * wave, -0.35f - 0.25f * wave, 0);
            arm = arm.towards(panic, fear * s.running);
        }
        // Frightened, but going nowhere: hands to the face.
        Arm cower = new Arm(-1.15f, -0.25f * side, 0, -1.55f, 0.35f * side);
        arm = arm.towards(cower, fear * still * (1 - s.speaking));
        if (!s.holds) {
            // One hand at a time does most of the talking.
            float lead = 0.5f + 0.5f * side * Mth.sin(time * 0.06f);
            float beat = Mth.sin(time * 0.24f + i * 1.7f);
            Arm talking = new Arm(-0.25f - 0.65f * lead - 0.12f * beat, -0.3f * side * lead, 0, -0.9f - 0.55f * lead + 0.3f * beat * lead, 0.35f * side * (1 - lead));
            arm = arm.towards(talking, s.speaking * (1 - s.running));
        }
        arms[i].setRotation(arm.swing, arm.turn, arm.spread);
        arms[i].getChild("fore").setRotation(arm.bend, 0, arm.inwards);
    }

    /** The parts that make an expression. Right comes first, as seen by the villager. */
    private static final class Face {
        private final ModelPart mouth;
        private final ModelPart teeth;
        private final ModelPart lip;
        private final ModelPart[] eyes = new ModelPart[2];
        private final ModelPart[] lids = new ModelPart[2];
        private final ModelPart[] lashes = new ModelPart[2];
        private final ModelPart[] bags = new ModelPart[2];
        private final ModelPart[] brows = new ModelPart[2];
        private final ModelPart[] corners = new ModelPart[2];

        Face(ModelPart head) {
            mouth = head.getChild("mouth");
            teeth = head.getChild("teeth");
            lip = head.getChild("lip");
            for (int i = 0; i < 2; i++) {
                String name = i == 0 ? "right_" : "left_";
                eyes[i] = head.getChild(name + "eye");
                lids[i] = head.getChild(name + "lid");
                lashes[i] = head.getChild(name + "lash");
                bags[i] = head.getChild(name + "bag");
                brows[i] = head.getChild(name + "brow");
                corners[i] = head.getChild(name + "corner");
            }
        }

        void pose(LivelyState s) {
            float happy = s.mood(Mood.HAPPY);
            float relieved = s.mood(Mood.RELIEVED);
            float sad = s.mood(Mood.SAD);
            float doubt = s.mood(Mood.DOUBTFUL);
            float surprised = s.mood(Mood.SURPRISED);
            float fear = s.mood(Mood.AFRAID);
            float wideEyed = Math.min(1, fear + surprised);
            for (int i = 0; i < 2; i++) {
                float side = i == 0 ? -1 : 1;
                boolean there = i == 0 || !s.patch;
                eyes[i].visible = lids[i].visible = lashes[i].visible = bags[i].visible = there;
                float tall = 1 + 0.28f * wideEyed;
                eyes[i].yScale = tall;
                ModelPart iris = eyes[i].getChild("iris");
                iris.setPos(0.45f * s.gazeLeft, -0.22f * s.gazeUp, 0);
                // Frightened eyes show a lot of white.
                iris.xScale = 1 - 0.25f * fear;
                iris.yScale = iris.xScale / tall;

                float top = EYE_HEIGHT - 0.75f * tall - 0.05f;
                float height = 1.5f * tall + 0.1f;
                float shut = 0.16f + 0.22f * relieved + 0.24f * sad + (i == 0 ? 0.38f : 0.08f) * doubt - 0.16f * wideEyed;
                shut = Mth.lerp(s.shut, Math.max(0, shut), 1);
                lids[i].y = lashes[i].y = top;
                lids[i].yScale = Math.max(0.01f, shut * height / 1.6f);
                lashes[i].y += shut * height;
                // A real smile reaches the eyes.
                float raised = (0.26f * happy + 0.14f * relieved) * (1 - s.shut);
                bags[i].y = EYE_HEIGHT + 0.75f * tall + 0.05f;
                bags[i].visible &= raised > 0.01f;
                bags[i].yScale = raised * height / 1.6f;

                brows[i].y -= 0.15f * happy + 0.55f * fear + 0.75f * surprised + 0.1f * s.speaking * s.mouthOpen
                        + (i == 1 ? 0.8f : -0.25f) * doubt;
                // The inner ends go up in fear and grief.
                brows[i].zRot = side * (0.32f * fear + 0.36f * sad + 0.1f * relieved - (i == 0 ? 0.22f : 0.12f) * doubt);

                float smile = 0.42f * happy + 0.3f * relieved - 0.4f * sad - 0.22f * fear + (i == 0 ? -0.25f : 0.12f) * doubt;
                float half = 1.4f * width(s, happy, surprised, fear);
                corners[i].x = side * (half + 0.12f);
                corners[i].y = -1 - 0.55f * smile;
                corners[i].zRot = -side * smile * 1.5f;
            }
            float open = Math.min(1, 0.95f * s.mouthOpen + 0.5f * fear + 0.95f * surprised + 0.12f * happy);
            float deep = 0.1f + 0.75f * open;
            float share = width(s, happy, surprised, fear);
            mouth.y = -1.05f - 0.15f * open;
            mouth.xScale = share;
            mouth.yScale = deep;
            teeth.y = mouth.y;
            teeth.xScale = share;
            teeth.visible = open > 0.3f;
            lip.y = mouth.y + deep;
            lip.xScale = share;
        }

        private static float width(LivelyState s, float happy, float surprised, float fear) {
            return Math.max(0.45f, 0.95f + 0.2f * happy - 0.45f * surprised - 0.1f * fear + s.speaking * (0.25f * s.mouthWide - 0.22f * s.mouthOpen));
        }
    }
}

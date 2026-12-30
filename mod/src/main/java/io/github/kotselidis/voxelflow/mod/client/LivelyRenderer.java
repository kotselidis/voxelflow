package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.kotselidis.voxelflow.mod.Settings;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.npc.BabyVillagerModel;
import net.minecraft.client.model.npc.VillagerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.VillagerRenderer;
import net.minecraft.client.renderer.entity.layers.CrossedArmsItemLayer;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.layers.VillagerProfessionLayer;
import net.minecraft.client.renderer.entity.state.HoldingEntityRenderState;
import net.minecraft.client.renderer.entity.state.VillagerRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.npc.villager.Villager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.WeakHashMap;

/** Draws villagers with faces and arms that move. Those far away, and children, look as they do in the game. */
public final class LivelyRenderer extends MobRenderer<Villager, VillagerRenderState, VillagerModel> {
    private static final Logger LOGGER = LoggerFactory.getLogger("voxelflow");
    private static final Identifier BABY = Identifier.withDefaultNamespace("textures/entity/villager/villager_baby.png");
    /** In blocks. */
    private static final double NEAR = 40;
    /** Farther away, a face is only a few pixels, and the painted one does. */
    private static final double FACE_TO_FACE = 24;
    public static final EntityRendererProvider<Villager> PROVIDER = LivelyRenderer::new;

    private final VillagerModel plain;
    private final VillagerModel baby;
    private final LivelyModel lively = new LivelyModel(LivelyModel.body(true));
    private final Map<Villager, Soul> souls = new WeakHashMap<>();
    private final boolean works;

    private LivelyRenderer(EntityRendererProvider.Context context) {
        super(context, new VillagerModel(context.bakeLayer(ModelLayers.VILLAGER)), 0.5f);
        plain = model;
        baby = new BabyVillagerModel(context.bakeLayer(ModelLayers.VILLAGER_BABY));
        boolean made = false;
        try {
            made = LivelyTextures.make(context.getResourceManager());
        } catch (Exception e) {
            LOGGER.error("Villagers cannot have faces", e);
        }
        works = made;
        addLayer(new CustomHeadLayer<>(this, context.getModelSet(), context.getPlayerSkinRenderCache(), VillagerRenderer.CUSTOM_HEAD_TRANSFORMS));
        VillagerModel babyBody = new BabyVillagerModel(context.bakeLayer(ModelLayers.VILLAGER_BABY_NO_HAT));
        addLayer(new Clothes(this, context.getResourceManager(), new VillagerModel(context.bakeLayer(ModelLayers.VILLAGER_NO_HAT)), babyBody, false));
        addLayer(new Clothes(this, context.getResourceManager(), new LivelyModel(LivelyModel.body(false)), babyBody, true));
        addLayer(new Expression(this));
        addLayer(new CrossedArmsItemLayer<>(this));
    }

    /** Whether the player wants more than the game's own villagers. */
    public static boolean isWanted() {
        return !"plain".equalsIgnoreCase(Settings.get("villagers"));
    }

    /** The clothes only fit the body they are made for. */
    private static final class Clothes extends VillagerProfessionLayer<VillagerRenderState, VillagerModel> {
        private final boolean lively;

        Clothes(RenderLayerParent<VillagerRenderState, VillagerModel> parent, ResourceManager resources, VillagerModel noHat, VillagerModel noHatBaby, boolean lively) {
            super(parent, resources, "villager", noHat, noHatBaby);
            this.lively = lively;
        }

        @Override
        public void submit(PoseStack stack, SubmitNodeCollector out, int light, VillagerRenderState state, float yRot, float xRot) {
            if (isLively(state) == lively) {
                super.submit(stack, out, light, state, yRot, xRot);
            }
        }
    }

    private static final class Expression extends RenderLayer<VillagerRenderState, VillagerModel> {
        private final LivelyModel face = new LivelyModel(LivelyModel.face());

        Expression(RenderLayerParent<VillagerRenderState, VillagerModel> parent) {
            super(parent);
        }

        @Override
        public void submit(PoseStack stack, SubmitNodeCollector out, int light, VillagerRenderState state, float yRot, float xRot) {
            if (((LivelyState) state).expressive && !state.isInvisible) {
                renderColoredCutoutModel(face, LivelyTextures.FACE, stack, out, light, state, -1, 1);
            }
        }
    }

    private static boolean isLively(VillagerRenderState state) {
        return ((LivelyState) state).lively;
    }

    @Override
    public VillagerRenderState createRenderState() {
        return new LivelyState();
    }

    @Override
    public void extractRenderState(Villager villager, VillagerRenderState state, float partial) {
        super.extractRenderState(villager, state, partial);
        HoldingEntityRenderState.extractHoldingEntityRenderState(villager, state, itemModelResolver);
        state.isUnhappy = villager.getUnhappyCounter() > 0;
        state.villagerData = villager.getVillagerData();
        LivelyState s = (LivelyState) state;
        s.lively = works && !state.isBaby && state.distanceToCameraSq < NEAR * NEAR;
        s.expressive = s.lively && state.distanceToCameraSq < FACE_TO_FACE * FACE_TO_FACE;
        if (s.lively) {
            souls.computeIfAbsent(villager, Soul::new).update(villager, s, partial);
        }
    }

    @Override
    public void submit(VillagerRenderState state, PoseStack stack, SubmitNodeCollector out, CameraRenderState camera) {
        model = state.isBaby ? baby : isLively(state) ? lively : plain;
        super.submit(state, stack, out, camera);
    }

    @Override
    public Identifier getTextureLocation(VillagerRenderState state) {
        return state.isBaby ? BABY : ((LivelyState) state).expressive ? LivelyTextures.BLANK : LivelyTextures.ORIGINAL;
    }

    @Override
    protected float getShadowRadius(VillagerRenderState state) {
        float radius = super.getShadowRadius(state);
        return state.isBaby ? radius * 0.5f : radius;
    }
}

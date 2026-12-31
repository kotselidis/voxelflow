package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import java.util.function.Consumer;

/** How the mod's own shapes are drawn. Works with and without improved transparency. */
final class Shapes {
    /** Light on the ground, which only ever makes it brighter. */
    static final RenderType FLOW = RenderType.create("voxelflow_flow", RenderSetup.builder(Shapes::flow).createRenderSetup());
    /** A column of dust, worked out for each pixel by a shader. */
    static final RenderType WHIRLWIND = RenderType.create("voxelflow_whirlwind", RenderSetup.builder(Shapes::whirlwind).createRenderSetup());
    /** The cloud above it, drawn the same way. */
    static final RenderType STORM = RenderType.create("voxelflow_storm", RenderSetup.builder(Shapes::storm).createRenderSetup());
    /** Ash from a volcano, drawn the same way. */
    static final RenderType PLUME = RenderType.create("voxelflow_plume", RenderSetup.builder(Shapes::plume).createRenderSetup());
    /** Lines around what hands are shaping, and the hands. Its shader draws them in front of everything. */
    static final RenderType OUTLINE = RenderType.create("voxelflow_outline", RenderSetup.builder(Shapes::outline).createRenderSetup());
    /** A picture that hides what is behind it, drawn by the game's own shader for text in the world. */
    static final RenderType PICTURE = RenderType.create("voxelflow_picture", RenderSetup.builder(Shapes::picture)
            .withTexture("Sampler0", WhirlwindPicture.TEXTURE).useLightmap().createRenderSetup());
    /** Small solid pieces in the light of the sky. */
    static final RenderType DEBRIS = RenderType.create("voxelflow_debris", RenderSetup.nonOitBuilder(
            RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("voxelflow", "pipeline/debris"))
                    .withVertexShader("core/rendertype_leash")
                    .withFragmentShader("core/rendertype_leash")
                    .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
                    .withCull(false)
                    .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR_LIGHTMAP)
                    .withPrimitiveTopology(PrimitiveTopology.QUADS)
                    .withColorTargetState(ColorTargetState.DEFAULT)
                    .withDepthStencilState(DepthStencilState.DEFAULT)
                    .build()).useLightmap().createRenderSetup());

    private Shapes() {
    }

    private record Key(OitStage stage) {
    }

    private static RenderPipeline flow(OitStage stage) {
        return shaded("flow", stage, BlendFunction.LIGHTNING, ordered -> ordered.withShaderDefine("OIT_ADDITIVE"));
    }

    private static RenderPipeline whirlwind(OitStage stage) {
        return shaded("whirlwind", stage, BlendFunction.TRANSLUCENT, ordered -> { });
    }

    private static RenderPipeline storm(OitStage stage) {
        return shaded("storm", stage, BlendFunction.TRANSLUCENT, ordered -> { });
    }

    private static RenderPipeline plume(OitStage stage) {
        return shaded("plume", stage, BlendFunction.TRANSLUCENT, ordered -> { });
    }

    private static RenderPipeline outline(OitStage stage) {
        return shaded("outline", stage, BlendFunction.TRANSLUCENT, ordered -> { });
    }

    /** Drawn by the mod's shader of that name. */
    private static RenderPipeline shaded(String name, OitStage stage, BlendFunction blend, Consumer<RenderPipeline.Builder> ordered) {
        return RenderPipelines.dynamicPipeline(new Key(stage), "voxelflow_" + name, key -> {
            Identifier shader = Identifier.fromNamespaceAndPath("voxelflow", "core/" + name);
            RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
                    .withVertexShader(shader)
                    .withFragmentShader(shader)
                    .withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP);
            return finish(builder, "voxelflow_" + name, key, blend, ordered);
        });
    }

    private static RenderPipeline picture(OitStage stage) {
        return RenderPipelines.dynamicPipeline(new Key(stage), "voxelflow_picture", key -> {
            RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
                    .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                    .withBindGroupLayout(BindGroupLayouts.SAMPLER2)
                    .withVertexShader("core/text")
                    .withFragmentShader("core/text")
                    .withShaderDefine("AFFECTED_BY_FOG_AND_LIGHT")
                    .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR);
            return finish(builder, "voxelflow_picture", key, BlendFunction.TRANSLUCENT, ordered -> { });
        });
    }

    private static RenderPipeline finish(RenderPipeline.Builder builder, String name, Key key, BlendFunction blend,
                                         Consumer<RenderPipeline.Builder> ordered) {
        builder.withPrimitiveTopology(PrimitiveTopology.QUADS)
                .withCull(false)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false));
        return RenderPipelines.finishDynamicPipeline(builder, name, true, key.stage(),
                plain -> plain.withColorTargetState(new ColorTargetState(blend)), ordered, null, null);
    }
}

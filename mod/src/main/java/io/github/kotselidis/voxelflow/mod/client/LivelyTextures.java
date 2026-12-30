package io.github.kotselidis.voxelflow.mod.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;

/** Makes what a moving face needs from the villager texture that the player has. */
final class LivelyTextures {
    static final Identifier ORIGINAL = Identifier.withDefaultNamespace("textures/entity/villager/villager.png");
    /** Without the painted eyes and mouth. */
    static final Identifier BLANK = Identifier.fromNamespaceAndPath("voxelflow", "villager_blank");
    static final Identifier FACE = Identifier.fromNamespaceAndPath("voxelflow", "villager_face");
    private static final int SIZE = 64;
    private static final int USAGE = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;

    private LivelyTextures() {
    }

    /** Returns false when the texture is not laid out like the game's. */
    static boolean make(ResourceManager resources) throws IOException {
        try (InputStream in = resources.open(ORIGINAL); NativeImage skin = NativeImage.read(in)) {
            if (skin.getWidth() != skin.getHeight() || skin.getWidth() % SIZE != 0) {
                return false;
            }
            int scale = skin.getWidth() / SIZE;
            int eyeColour = skin.getPixel(10 * scale + scale / 2, 14 * scale + scale / 2);
            int browColour = skin.getPixel(11 * scale + scale / 2, 13 * scale + scale / 2);
            int skinColour = skin.getPixel(11 * scale + scale / 2, 11 * scale + scale / 2);
            // The forehead, upside down.
            for (int y = 13 * scale; y < 17 * scale; y++) {
                for (int x = 9 * scale; x < 15 * scale; x++) {
                    skin.setPixel(x, y, skin.getPixel(x, 26 * scale - 1 - y));
                }
            }
            upload(BLANK, skin);
            try (NativeImage face = new NativeImage(SIZE, SIZE, true)) {
                int[][] colours = {{skinColour, browColour, 0xFFF4F1EC, eyeColour}, {0xFF14110F, 0xFF4A1A1C, 0xFFEDE6D8, shade(skinColour, 0.8f)}};
                for (int row = 0; row < colours.length; row++) {
                    for (int column = 0; column < colours[row].length; column++) {
                        face.fillRect(16 * column, 8 * row, 16, 8, colours[row][column]);
                    }
                }
                // Hands have the pattern of the arms.
                for (int y = 0; y < 8; y++) {
                    for (int x = 0; x < 16; x++) {
                        face.setPixel(x, 16 + y, skin.getPixel((44 + x) * scale, (26 + y) * scale));
                    }
                }
                upload(FACE, face);
            }
            return true;
        }
    }

    private static int shade(int colour, float share) {
        int r = (int) ((colour >> 16 & 255) * share);
        int g = (int) ((colour >> 8 & 255) * share);
        int b = (int) ((colour & 255) * share);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static void upload(Identifier id, NativeImage image) {
        GpuDevice device = RenderSystem.getDevice();
        GpuTexture made = device.createTexture(id::toString, USAGE, GpuFormat.RGBA8_UNORM, image.getWidth(), image.getHeight(), 1, 1);
        image.writeToGpuTexture(device.createCommandEncoder(), made);
        TextureResources texture = new TextureResources(made, device.createTextureView(made),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
    }
}

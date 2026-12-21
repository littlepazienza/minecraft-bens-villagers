package bensvillagers;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** A texture drawn into on the CPU and sent to the GPU when it changes. */
final class TerrainTexture implements AutoCloseable {
    private final Identifier id;
    private final DynamicTexture texture;

    TerrainTexture(Identifier id, int size) {
        this.id = id;
        texture = new DynamicTexture(() -> "Town Map terrain", new NativeImage(size, size, true));
        Minecraft.getInstance().getTextureManager().register(id, texture);
    }

    NativeImage pixels() {
        return texture.getPixels();
    }

    void upload() {
        texture.upload();
    }

    @Override
    public void close() {
        Minecraft.getInstance().getTextureManager().release(id); // also frees the texture
    }
}

package bensvillagers;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/** A texture drawn into on the CPU and sent to the GPU when it changes, made as the game makes its maps. */
final class TerrainTexture implements AutoCloseable {
    private final Identifier id;
    private final NativeImage pixels;
    private final TextureResources resources;

    TerrainTexture(Identifier id, int size) {
        this.id = id;
        pixels = new NativeImage(size, size, true);
        var device = RenderSystem.getDevice();
        GpuTexture texture = device.createTexture(() -> "Town Map terrain",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA8_UNORM, size, size, 1, 1);
        resources = new TextureResources(texture, device.createTextureView(texture),
                RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(resources));
    }

    NativeImage pixels() {
        return pixels;
    }

    void upload() {
        pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), resources.texture());
    }

    @Override
    public void close() {
        Minecraft.getInstance().getTextureManager().release(id);
        resources.close();
        pixels.close();
    }
}

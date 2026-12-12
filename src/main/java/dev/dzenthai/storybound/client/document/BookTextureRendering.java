package dev.dzenthai.storybound.client.document;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.dzenthai.storybound.Storybound;
import java.io.IOException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.client.event.RegisterShadersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Gives printed reading surfaces a solid pixel contour without translucent cutout fringe. The shader is registered on
 * the mod bus: Forge posts {@code RegisterShadersEvent} there, and a subscriber on the game bus never hears it.
 */
@Mod.EventBusSubscriber(modid = Storybound.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class BookTextureRendering {
    private static @Nullable ShaderInstance cutout;

    private BookTextureRendering() {}

    @SubscribeEvent
    public static void registerShaders(RegisterShadersEvent event) throws IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(), Storybound.id("book_cutout"),
                DefaultVertexFormat.POSITION_TEX), shader -> cutout = shader);
    }

    static void draw(GuiGraphics graphics, DocumentStyle style) {
        if (cutout == null) {
            graphics.blit(style.texture(), 0, 0, style.width(), style.height(), 0, 0,
                    style.textureWidthOrSize(), style.textureHeightOrSize(), style.textureWidthOrSize(), style.textureHeightOrSize());
            return;
        }
        graphics.flush();
        ShaderInstance previous = RenderSystem.getShader();
        RenderSystem.setShaderTexture(0, style.texture());
        RenderSystem.setShader(() -> cutout);
        var matrix = graphics.pose().last().pose();
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buffer.vertex(matrix, 0, 0, 0).uv(0, 0).endVertex();
        buffer.vertex(matrix, 0, style.height(), 0).uv(0, 1).endVertex();
        buffer.vertex(matrix, style.width(), style.height(), 0).uv(1, 1).endVertex();
        buffer.vertex(matrix, style.width(), 0, 0).uv(1, 0).endVertex();
        BufferUploader.drawWithShader(buffer.end());
        if (previous != null) RenderSystem.setShader(() -> previous);
    }
}

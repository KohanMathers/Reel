package me.kmathers.reel.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;

public class VideoScreen extends Screen {

    private static final int BUTTON_WIDTH = 100;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BOTTOM_MARGIN = 28;
    private static final float DEFAULT_ASPECT_RATIO = 16f / 9f;

    public VideoScreen() {
        super(Component.literal("Reel"));
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(Component.literal("Close"), button -> onClose())
                .bounds((width - BUTTON_WIDTH) / 2, height - BOTTOM_MARGIN, BUTTON_WIDTH, BUTTON_HEIGHT)
                .build());
    }

    static int[] computeVideoSize(int screenWidth, int screenHeight) {
        int maxWidth = (int) (screenWidth * 0.8);
        int maxHeight = (int) ((screenHeight - BOTTOM_MARGIN - 16) * 0.9);
        int videoWidth = maxWidth;
        int videoHeight = Math.round(videoWidth / DEFAULT_ASPECT_RATIO);
        if (videoHeight > maxHeight) {
            videoHeight = maxHeight;
            videoWidth = Math.round(videoHeight * DEFAULT_ASPECT_RATIO);
        }
        return new int[] { videoWidth, videoHeight };
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, int mouseX, int mouseY, float partialTick) {
        int[] size = computeVideoSize(width, height);
        int videoWidth = size[0];
        int videoHeight = size[1];
        int x = (width - videoWidth) / 2;
        int y = (height - BOTTOM_MARGIN - videoHeight) / 2;

        if (ReelClient.hasFrame()) {
            guiGraphics.blit(RenderPipelines.GUI_TEXTURED, ReelClient.VIDEO_TEXTURE_ID, x, y, 0.0F, 0.0F,
                    videoWidth, videoHeight, ReelClient.videoWidth(), ReelClient.videoHeight(),
                    ReelClient.videoWidth(), ReelClient.videoHeight());
        } else {
            guiGraphics.fill(x, y, x + videoWidth, y + videoHeight, 0xFF101010);
            guiGraphics.centeredText(font, "Waiting for stream…", width / 2, y + videoHeight / 2, 0xFFFFFF);
        }

        super.extractRenderState(guiGraphics, mouseX, mouseY, partialTick);
    }
}

package me.kmathers.reel.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

final class ReelWorldScreenRenderer {
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final float[] QUAD_U = { 0f, 1f, 1f, 0f };
    private static final float[] QUAD_V = { 1f, 1f, 0f, 0f };

    private ReelWorldScreenRenderer() {
    }

    static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(ReelWorldScreenRenderer::render);
    }

    private static void render(LevelRenderContext context) {
        ReelClient.WorldScreenSession session = ReelClient.activeWorldScreen();
        if (session == null) {
            return;
        }

        Vec3 cameraPos = context.levelState().cameraRenderState.pos;
        RenderType renderType = RenderTypes.entityTranslucent(ReelClient.VIDEO_TEXTURE_ID, false);

        PoseStack poseStack = context.poseStack();
        poseStack.pushPose();
        poseStack.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);

        double[][] frontCorners = faceCorners(session, 0);
        double[][] backCorners = faceCorners(session, 1);

        context.submitNodeCollector().submitCustomGeometry(poseStack, renderType, (pose, vertexConsumer) -> {
            drawQuad(pose, vertexConsumer, frontCorners);
            drawQuad(pose, vertexConsumer, backCorners);
        });

        poseStack.popPose();
    }

    private static void drawQuad(PoseStack.Pose pose, VertexConsumer vertexConsumer, double[][] corners) {
        for (int i = 0; i < 4; i++) {
            double[] c = corners[i];
            vertexConsumer.addVertex(pose, (float) c[0], (float) c[1], (float) c[2])
                    .setColor(255, 255, 255, 255)
                    .setUv(QUAD_U[i], QUAD_V[i])
                    .setLight(FULL_BRIGHT);
        }
    }

    private static double[][] faceCorners(ReelClient.WorldScreenSession session, double offset) {
        BlockPos min = session.min();
        BlockPos max = session.max();
        return switch (session.thinAxis()) {
            case X -> {
                double x = min.getX() + offset;
                yield new double[][] {
                        { x, min.getY(), max.getZ() + 1 },
                        { x, min.getY(), min.getZ() },
                        { x, max.getY() + 1, min.getZ() },
                        { x, max.getY() + 1, max.getZ() + 1 }
                };
            }
            case Y -> {
                double y = min.getY() + offset;
                yield new double[][] {
                        { min.getX(), y, min.getZ() },
                        { max.getX() + 1, y, min.getZ() },
                        { max.getX() + 1, y, max.getZ() + 1 },
                        { min.getX(), y, max.getZ() + 1 }
                };
            }
            case Z -> {
                double z = min.getZ() + offset;
                yield new double[][] {
                        { min.getX(), min.getY(), z },
                        { max.getX() + 1, min.getY(), z },
                        { max.getX() + 1, max.getY() + 1, z },
                        { min.getX(), max.getY() + 1, z }
                };
            }
        };
    }
}

package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * One immutable anonymous cube rotation. Keep the original hierarchy for all other consumers.
 * Only the world snapshot folds consecutive rigid leaves into a shared parent draw command.
 */
public final class StaticGunCube implements BedrockCube {
    private final BedrockCube source;
    private final PoseStack.Pose local;
    private final float x, y, z, pitch, yaw, roll;

    private StaticGunCube(BedrockPart part, BedrockCube source) {
        this.source = source;
        x = part.x;
        y = part.y;
        z = part.z;
        pitch = part.xRot;
        yaw = part.yRot;
        roll = part.zRot;
        var stack = new PoseStack();
        part.translateAndRotateAndScale(stack);
        local = stack.last();
    }

    public static StaticGunCube fold(BedrockPart part) {
        if (part.name != null || part.getClass() != BedrockPart.class || !part.visible || part.illuminated
                || !part.children.isEmpty() || part.cubes.size() != 1
                || part.xScale != 1 || part.yScale != 1 || part.zScale != 1
                || part.offsetX != 0 || part.offsetY != 0 || part.offsetZ != 0
                || part.xRot != part.getInitRotX() || part.yRot != part.getInitRotY() || part.zRot != part.getInitRotZ()) {
            return null;
        }
        var q = part.additionalQuaternion;
        if (q.x != 0 || q.y != 0 || q.z != 0 || q.w != 1) return null;
        var cube = part.cubes.get(0);
        if (cube.getClass() != BedrockCubeBox.class && cube.getClass() != BedrockCubePerFace.class) return null;
        var cached = part.worldCube;
        if (cached == null) return part.worldCube = new StaticGunCube(part, cube);
        if (cached.source != cube || cached.x != part.x || cached.y != part.y || cached.z != part.z
                || cached.pitch != part.xRot || cached.yaw != part.yRot || cached.roll != part.zRot) return null;
        return cached;
    }

    public int vertexCount() {
        int count = 0;
        for (var face : source.getPolygons()) if (face.isPresent()) count += 4;
        return count;
    }

    /** Materialize rotated vertices only for the initial upload, without retaining a second mesh. */
    @Override
    public BedrockPolygon[] getPolygons() {
        var result = source.getPolygons().clone();
        for (int i = 0; i < result.length; i++) {
            if (result[i].isPresent()) result[i] = new BedrockPolygon(result[i], local);
        }
        return result;
    }

    @Override
    public void compile(PoseStack.Pose pose, VertexConsumer out, int light, int overlay,
                        float red, float green, float blue, float alpha) {
        var combined = pose.copy();
        combined.pose().mul(local.pose());
        combined.normal().mul(local.normal());
        source.compile(combined, out, light, overlay, red, green, blue, alpha);
    }
}

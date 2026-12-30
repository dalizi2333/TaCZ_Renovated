package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StaticGunCubeTest {
    private static BedrockPart rigid(String name) {
        var part = new BedrockPart(name);
        part.cubes.add(new BedrockCubeBox(0, 0, 1, 2, 3, 4, 5, 6, 0, false, 64, 64));
        part.setPos(-2, 3, 5);
        part.xRot = .2f;
        part.yRot = -.4f;
        part.zRot = .5f;
        part.setInitRotationAngle(part.xRot, part.yRot, part.zRot);
        return part;
    }

    @Test
    void uploadKeepsUvsAndOrderWithoutModifyingOriginalCorners() {
        var part = rigid(null);
        var staticCube = StaticGunCube.fold(part);
        assertNotNull(staticCube);
        assertSame(staticCube, StaticGunCube.fold(part));
        assertEquals(24, staticCube.vertexCount());
        var source = part.cubes.get(0).getPolygons();
        var frozen = new Vector3f(source[0].vertices[0].pos);
        var pose = new PoseStack();
        part.translateAndRotateAndScale(pose);
        var baked = staticCube.getPolygons();
        for (int i = 0; i < source.length; i++) {
            var expected = new Vector3f(source[i].normal).mul(pose.last().normal());
            assertEquals(0f, expected.distance(baked[i].normal), 1e-6f);
            for (int j = 0; j < 4; j++) {
                var vertex = source[i].vertices[j];
                var result = baked[i].vertices[j];
                expected.set(vertex.pos).div(16).mulPosition(pose.last().pose()).mul(16);
                assertEquals(0f, expected.distance(result.pos), 1e-5f);
                assertEquals(vertex.u, result.u);
                assertEquals(vertex.v, result.v);
            }
        }
        assertEquals(frozen, source[0].vertices[0].pos);
    }

    @Test
    void dynamicAndFunctionalNodesRetainTheirOwnMatrices() {
        assertNull(StaticGunCube.fold(rigid("magazine")));
        var part = rigid(null);
        var frozen = StaticGunCube.fold(part);
        assertNotNull(frozen);
        part.xRot += .5f;
        assertNull(StaticGunCube.fold(part));
        part.xRot = part.getInitRotX();
        part.offsetY = .1f;
        assertNull(StaticGunCube.fold(part));
        part.offsetY = 0;
        part.zScale = 2f;
        assertNull(StaticGunCube.fold(part));
        part.zScale = 1;
        part.additionalQuaternion.rotateZ(.25f);
        assertNull(StaticGunCube.fold(part));
        part.additionalQuaternion.identity();
        part.illuminated = true;
        assertNull(StaticGunCube.fold(part));
        part.illuminated = false;
        part.visible = false;
        assertNull(StaticGunCube.fold(part));
        part.visible = true;
        assertSame(frozen, StaticGunCube.fold(part));
        part.x++;
        assertNull(StaticGunCube.fold(part));
        part.x--;
        part.addChild(rigid(null));
        assertNull(StaticGunCube.fold(part));
    }
}

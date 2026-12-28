package com.tacz.guns.compat.meshloader.core;

import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Exercises the public desktop API with a synthetic triangle. No GL or game runtime required. */
public final class PartModelCheck {
    private static final String INPUT = """
        {"minecraft:geometry":[{
          "description":{"texture_width":16,"texture_height":32},
          "bones":[
            {"name":"locator"},
            {"name":"gear","pivot":[16,32,48],"poly_mesh":{
              "positions":[[16,32,48],[32,32,48],[16,48,48]],
              "uvs":[[0,0],[16,0],[0,32]],
              "polys":[[[0,0,0],[1,0,1],[2,0,2]]]
            }}
          ]
        }]}
        """;

    public static void main(String[] args) {
        var model = PartModel.read(new StringReader(INPUT));
        if (model.width() != 16 || model.height() != 32 || model.parts().size() != 1)
            throw new AssertionError("Unexpected texture size or part count");
        var part = model.parts().getFirst();
        if (!part.name().equals("gear") || part.x() != 1 || part.y() != -2 || part.z() != 3)
            throw new AssertionError("Wrong pivot");
        if (part.mesh().getVertexCount() != 4) throw new AssertionError("Expected a padded quad");

        var buffer = ByteBuffer.allocate(6 * 36).order(ByteOrder.nativeOrder());
        part.mesh().writeTriangles(buffer, 513);
        if (buffer.hasRemaining()) throw new AssertionError("Wrong triangle size");
        buffer.flip();
        // Reversed winding for the mirrored Y axis, including the degenerate half of the quad.
        for (int index : new int[] {2, 2, 1, 1, 0, 2}) {
            float x = index == 1 ? 1 : 0;
            float y = index == 2 ? -1 : 0;
            if (buffer.getFloat() != x || buffer.getFloat() != y || buffer.getFloat() != 0 ||
                buffer.getFloat() != x || buffer.getFloat() != 1 + y ||
                buffer.getFloat() != 0 || buffer.getFloat() != 0 || buffer.getFloat() != 1 ||
                buffer.getInt() != 513) throw new AssertionError("Wrong packed triangle vertex");
        }
        System.out.println("TACZ_MODEL_PASS");
    }
}

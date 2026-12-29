package com.tacz.guns.client.resource.pojo.model;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import com.google.gson.annotations.SerializedName;
import net.minecraft.core.Direction;

public class FaceUVsItem {
    @SerializedName("down")
    private FaceItem down;
    @SerializedName("east")
    private FaceItem east;
    @SerializedName("north")
    private FaceItem north;
    @SerializedName("south")
    private FaceItem south;
    @SerializedName("up")
    private FaceItem up;
    @SerializedName("west")
    private FaceItem west;

    public static FaceUVsItem singleSouthFace() {
        FaceUVsItem faces = new FaceUVsItem();
        faces.north = FaceItem.EMPTY;
        faces.east = FaceItem.EMPTY;
        faces.west = FaceItem.EMPTY;
        faces.south = FaceItem.single16X();
        faces.up = FaceItem.EMPTY;
        faces.down = FaceItem.EMPTY;
        return faces;
    }

    public FaceItem getFace(Direction direction) {
        switch (direction) {
            case EAST:
                return west == null ? FaceItem.EMPTY : west;
            case WEST:
                return east == null ? FaceItem.EMPTY : east;
            case NORTH:
                return north == null ? FaceItem.EMPTY : north;
            case SOUTH:
                return south == null ? FaceItem.EMPTY : south;
            case UP:
                return down == null ? FaceItem.EMPTY : down;
            case DOWN:
            default:
                return up == null ? FaceItem.EMPTY : up;
        }
    }

    void writeProduct(DataOutputStream out) throws IOException {
        ModelBinary.optional(out, down, FaceItem::writeProduct);
        ModelBinary.optional(out, east, FaceItem::writeProduct);
        ModelBinary.optional(out, north, FaceItem::writeProduct);
        ModelBinary.optional(out, south, FaceItem::writeProduct);
        ModelBinary.optional(out, up, FaceItem::writeProduct);
        ModelBinary.optional(out, west, FaceItem::writeProduct);
    }

    static FaceUVsItem readProduct(DataInputStream in) throws IOException {
        var result = new FaceUVsItem();
        result.down = ModelBinary.optional(in, FaceItem::readProduct);
        result.east = ModelBinary.optional(in, FaceItem::readProduct);
        result.north = ModelBinary.optional(in, FaceItem::readProduct);
        result.south = ModelBinary.optional(in, FaceItem::readProduct);
        result.up = ModelBinary.optional(in, FaceItem::readProduct);
        result.west = ModelBinary.optional(in, FaceItem::readProduct);
        return result;
    }
}

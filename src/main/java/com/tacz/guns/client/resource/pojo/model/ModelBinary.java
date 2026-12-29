package com.tacz.guns.client.resource.pojo.model;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Local, typed Bedrock fields. No Java object serialization or class resolution from a pack. */
public final class ModelBinary {
    private ModelBinary() {}

    public static byte[] encode(BedrockModelPOJO model) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            model.writeProduct(out);
        }
        return bytes.toByteArray();
    }

    public static BedrockModelPOJO decode(byte[] bytes) throws IOException {
        var in = new DataInputStream(new ByteArrayInputStream(bytes));
        var model = BedrockModelPOJO.readProduct(in);
        if (in.available() != 0) throw new IOException("Unexpected trailing Bedrock data");
        return model;
    }

    @FunctionalInterface
    interface Writer<T> {
        void write(T value, DataOutputStream out) throws IOException;
    }

    @FunctionalInterface
    interface Reader<T> {
        T read(DataInputStream in) throws IOException;
    }

    static <T> void optional(DataOutputStream out, T value, Writer<T> write) throws IOException {
        out.writeBoolean(value != null);
        if (value != null) write.write(value, out);
    }

    static <T> T optional(DataInputStream in, Reader<T> read) throws IOException {
        return in.readBoolean() ? read.read(in) : null;
    }

    static <T> void list(DataOutputStream out, List<T> list, Writer<T> write) throws IOException {
        out.writeInt(list == null ? -1 : list.size());
        if (list != null) for (T entry : list) optional(out, entry, write);
    }

    static <T> List<T> list(DataInputStream in, Reader<T> read) throws IOException {
        int n = in.readInt();
        if (n == -1) return null;
        if (n < 0 || n > 262144 || n > in.available()) throw new IOException("Invalid Bedrock list size");
        var values = new ArrayList<T>(n);
        for (int i = 0; i < n; ++i) values.add(optional(in, read));
        return values;
    }

    static void string(DataOutputStream out, String value) throws IOException {
        optional(out, value, (text, stream) -> stream.writeUTF(text));
    }

    static String string(DataInputStream in) throws IOException {
        return optional(in, stream -> stream.readUTF());
    }

    static void vector(DataOutputStream out, List<Float> vector) throws IOException {
        list(out, vector, (element, stream) -> stream.writeFloat(element));
    }

    static List<Float> vector(DataInputStream in) throws IOException {
        return list(in, DataInputStream::readFloat);
    }

    static void array(DataOutputStream out, float[] vector) throws IOException {
        out.writeInt(vector == null ? -1 : vector.length);
        if (vector != null) for (var v : vector) out.writeFloat(v);
    }

    static float[] array(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n == -1) return null;
        if (n < 0 || n > 1024 || n > in.available() / 4) throw new IOException("Invalid Bedrock vector size");
        var values = new float[n];
        for (int i = 0; i < n; i++) values[i] = in.readFloat();
        return values;
    }
}

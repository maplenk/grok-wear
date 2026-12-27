package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compact indexed binary representation of bot-avatar.json (magic GWAV, version 1).
 * Loading the header reads only palette, dark theme colors, clip keyframes, and shape/expression byte offsets
 * (~4 KB) instead of parsing 435 KB of JSON into a persistent DOM tree. Individual polylines are decoded on demand
 * from quantized uint16 fixed-point coordinates (0.01 viewBox units, exact for the shipped artwork).
 */
final class AvatarBinary {
    static final int MAGIC = 0x47574156; // "GWAV"
    static final int VERSION = 1;
    static final String ASSET = "bot-avatar.bin";
    /** Safety margin (viewBox units) kept inside body edge when skipping clipPath. */
    private static final float CLIP_MARGIN = 0.5f;

    interface PathSink {
        void moveTo(float x, float y);
        void lineTo(float x, float y);
        void close();
    }

    static final class ShapeIndex {
        final int fill;
        final int bodyOffset;
        final Map<String, Integer> eyeOffsets;
        final Map<String, Float> safeShifts;
        ShapeIndex(int fill, int bodyOffset, Map<String, Integer> eyeOffsets, Map<String, Float> safeShifts) {
            this.fill = fill;this.bodyOffset = bodyOffset;this.eyeOffsets = eyeOffsets;this.safeShifts = safeShifts;
        }
    }

    final Map<String, Integer> colors = new HashMap<>();
    final Map<String, Integer> themeDark = new HashMap<>();
    final Map<String, AvatarMotion> motion = new HashMap<>();
    final Map<String, ShapeIndex> shapes = new HashMap<>();
    final byte[] raw;
    final int payloadBase;

    AvatarBinary(byte[] bytes) throws IOException {
        this.raw = bytes;
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
        int magic = in.readInt();
        int version = in.readUnsignedShort();
        if (magic != MAGIC || version != VERSION) throw new IOException("Unsupported avatar binary");
        int headerLen = in.readInt();
        this.payloadBase = 10 + headerLen;

        int paletteCount = in.readUnsignedShort();
        for (int i = 0; i < paletteCount; i++) colors.put(in.readUTF(), in.readInt());
        int themeCount = in.readUnsignedShort();
        for (int i = 0; i < themeCount; i++) themeDark.put(in.readUTF(), in.readInt());

        int clipCount = in.readUnsignedShort();
        for (int i = 0; i < clipCount; i++) {
            String name = in.readUTF();
            double duration = in.readDouble();
            AvatarMotion.Track pos = readTrack(in), rot = readTrack(in), sq = readTrack(in), sc = readTrack(in), lids = readTrack(in);
            int blinkCount = in.readUnsignedShort();
            double[] blinks = new double[blinkCount];
            for (int b = 0; b < blinkCount; b++) blinks[b] = in.readDouble();
            int moodCount = in.readUnsignedShort();
            double[] moodTimes = new double[moodCount];
            String[] moods = new String[moodCount];
            for (int m = 0; m < moodCount; m++) { moodTimes[m] = in.readDouble(); moods[m] = in.readUTF(); }
            motion.put(name, new AvatarMotion(duration, pos, rot, sq, sc, lids, blinks, moodTimes, moods));
        }

        int shapeCount = in.readUnsignedShort();
        for (int i = 0; i < shapeCount; i++) {
            String name = in.readUTF();
            int fill = in.readInt();
            int bodyOffset = in.readInt();
            int exprCount = in.readUnsignedShort();
            Map<String, Integer> eyeOffsets = new HashMap<>(exprCount * 2);
            Map<String, Float> safeShifts = new HashMap<>(exprCount * 2);
            for (int e = 0; e < exprCount; e++) {
                String expr = in.readUTF();
                int offset = in.readInt();
                float safe = in.readUnsignedShort() * 0.01f;
                eyeOffsets.put(expr, offset);
                safeShifts.put(expr, safe);
            }
            shapes.put(name, new ShapeIndex(fill, bodyOffset, eyeOffsets, safeShifts));
        }
    }

    private static AvatarMotion.Track readTrack(DataInputStream in) throws IOException {
        int count = in.readUnsignedShort();
        double[] times = new double[count];
        double[][] values = new double[count][], ease = new double[count][];
        for (int i = 0; i < count; i++) {
            times[i] = in.readDouble();
            int vc = in.readUnsignedByte();
            values[i] = new double[vc];
            for (int j = 0; j < vc; j++) values[i][j] = in.readDouble();
            ease[i] = new double[4];
            for (int j = 0; j < 4; j++) ease[i][j] = in.readDouble();
        }
        return new AvatarMotion.Track(times, values, ease);
    }

    /** Decodes one encoded path chunk from bb into sink. */
    static void readPath(ByteBuffer bb, PathSink sink) {
        int subpaths = bb.getShort() & 0xffff;
        for (int s = 0; s < subpaths; s++) {
            int vertices = bb.getShort() & 0xffff;
            for (int v = 0; v < vertices; v++) {
                float x = bb.getShort() * 0.01f;
                float y = bb.getShort() * 0.01f;
                if (v == 0) sink.moveTo(x, y); else sink.lineTo(x, y);
            }
            if (vertices > 0) sink.close();
        }
    }

    ByteBuffer bodySlice(String shape) {
        ShapeIndex idx = shapes.get(shape);
        if (idx == null) throw new IllegalArgumentException("Unknown shape: " + shape);
        int off = payloadBase + idx.bodyOffset;
        return ByteBuffer.wrap(raw, off, raw.length - off);
    }

    ByteBuffer eyesSlice(String shape, String expression) {
        ShapeIndex idx = shapes.get(shape);
        if (idx == null) throw new IllegalArgumentException("Unknown shape: " + shape);
        Integer eyeOff = idx.eyeOffsets.get(expression);
        if (eyeOff == null) throw new IllegalArgumentException("Unknown expression: " + shape + ":" + expression);
        int off = payloadBase + eyeOff;
        return ByteBuffer.wrap(raw, off, raw.length - off);
    }

    float safeShift(String shape, String expression) {
        ShapeIndex idx = shapes.get(shape);
        if (idx == null) return 0f;
        Float v = idx.safeShifts.get(expression);
        return v == null ? 0f : v;
    }

    /** Compiles bot-avatar.json into the GWAV v1 binary format (pure Java, used by tests and tools). */
    static byte[] encode(JSONObject source) throws Exception {
        ByteArrayOutputStream hdr = new ByteArrayOutputStream();
        DataOutputStream hd = new DataOutputStream(hdr);
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        DataOutputStream pd = new DataOutputStream(payload);

        JSONArray palette = source.getJSONArray("palette");
        hd.writeShort(palette.length());
        for (int i = 0; i < palette.length(); i++) {
            JSONObject color = palette.getJSONObject(i);
            hd.writeUTF(color.getString("id"));
            hd.writeInt(parseHexColor(AvatarPolicy.colorHex(color.getString("value"))));
        }

        JSONObject themes = source.getJSONObject("themeColors");
        List<String> themeKeys = sortedKeys(themes);
        hd.writeShort(themeKeys.size());
        for (String key : themeKeys) {
            hd.writeUTF(key);
            hd.writeInt(parseHexColor(AvatarPolicy.colorHex(themes.getJSONObject(key).getString("dark"))));
        }

        JSONArray clips = source.getJSONObject("timings").getJSONArray("clips");
        hd.writeShort(clips.length());
        for (int i = 0; i < clips.length(); i++) {
            JSONObject clip = clips.getJSONObject(i);
            AvatarMotion m = new AvatarMotion(clip);
            hd.writeUTF(clip.getString("name"));
            hd.writeDouble(m.duration);
            writeTrack(hd, m.position);
            writeTrack(hd, m.rotation);
            writeTrack(hd, m.squash);
            writeTrack(hd, m.scale);
            writeTrack(hd, m.lids);
            hd.writeShort(m.blinks.length);
            for (double b : m.blinks) hd.writeDouble(b);
            hd.writeShort(m.moodTimes.length);
            for (int j = 0; j < m.moodTimes.length; j++) {
                hd.writeDouble(m.moodTimes[j]);
                hd.writeUTF(m.moods[j]);
            }
        }

        JSONObject shapesObj = source.getJSONObject("shapes");
        List<String> shapeKeys = sortedKeys(shapesObj);
        hd.writeShort(shapeKeys.size());
        for (String shapeName : shapeKeys) {
            JSONObject shape = shapesObj.getJSONObject(shapeName);
            int fill = shape.has("fill") ? parseHexColor(AvatarPolicy.colorHex(shape.getString("fill"))) : 0;
            int bodyOffset = payload.size();
            String bodySvg = shape.getString("body");
            List<float[]> bodySubpaths = parsePolyline(bodySvg);
            writeSubpaths(pd, bodySubpaths);

            JSONArray painted = shape.optJSONArray("painted");
            int paintedCount = painted == null ? 0 : painted.length();
            pd.writeShort(paintedCount);
            for (int i = 0; i < paintedCount; i++) {
                JSONObject part = painted.getJSONObject(i);
                pd.writeInt(parseHexColor(AvatarPolicy.colorHex(part.getString("fill"))));
                writeSubpaths(pd, parsePolyline(part.getString("d")));
            }

            hd.writeUTF(shapeName);
            hd.writeInt(fill);
            hd.writeInt(bodyOffset);

            JSONObject eyesObj = shape.getJSONObject("eyes");
            List<String> exprKeys = sortedKeys(eyesObj);
            hd.writeShort(exprKeys.size());
            for (String expr : exprKeys) {
                int eyeOffset = payload.size();
                JSONArray eyePaths = eyesObj.getJSONArray(expr);
                pd.writeShort(eyePaths.length());
                List<float[]> allEyeSubpaths = new ArrayList<>();
                for (int i = 0; i < eyePaths.length(); i++) {
                    List<float[]> sp = parsePolyline(eyePaths.getString(i));
                    allEyeSubpaths.addAll(sp);
                    writeSubpaths(pd, sp);
                }
                float safe = computeSafeShift(bodySubpaths, allEyeSubpaths);
                hd.writeUTF(expr);
                hd.writeInt(eyeOffset);
                hd.writeShort(Math.min(65535, Math.max(0, (int) Math.floor(safe * 100f))));
            }
        }

        byte[] hbytes = hdr.toByteArray();
        byte[] pbytes = payload.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream(10 + hbytes.length + pbytes.length);
        DataOutputStream od = new DataOutputStream(out);
        od.writeInt(MAGIC);
        od.writeShort(VERSION);
        od.writeInt(hbytes.length);
        od.write(hbytes);
        od.write(pbytes);
        return out.toByteArray();
    }

    private static List<String> sortedKeys(JSONObject obj) {
        List<String> keys = new ArrayList<>();
        obj.keys().forEachRemaining(keys::add);
        Collections.sort(keys);
        return keys;
    }

    private static int parseHexColor(String hex) {
        if (hex == null || hex.length() != 7 || hex.charAt(0) != '#') throw new IllegalArgumentException("Bad hex color: " + hex);
        return 0xff000000 | Integer.parseInt(hex.substring(1), 16);
    }

    private static void writeTrack(DataOutputStream out, AvatarMotion.Track t) throws IOException {
        out.writeShort(t.times.length);
        for (int i = 0; i < t.times.length; i++) {
            out.writeDouble(t.times[i]);
            out.writeByte(t.values[i].length);
            for (double v : t.values[i]) out.writeDouble(v);
            for (double e : t.ease[i]) out.writeDouble(e);
        }
    }

    static List<float[]> parsePolyline(String svg) {
        List<float[]> subpaths = new ArrayList<>();
        float[] cur = new float[512];
        int ci = 0, i = 0, n = svg.length();
        while (i < n) {
            char c = svg.charAt(i);
            if (c == 'M' || c == 'L') {
                if (c == 'M' && ci > 0) { subpaths.add(Arrays.copyOf(cur, ci)); ci = 0; }
                i++;
                int[] nx = readFloat(svg, i); float x = Float.intBitsToFloat(nx[0]); i = nx[1];
                int[] ny = readFloat(svg, i); float y = Float.intBitsToFloat(ny[0]); i = ny[1];
                if (ci + 2 > cur.length) cur = Arrays.copyOf(cur, cur.length * 2);
                cur[ci++] = x; cur[ci++] = y;
            } else if (c == 'Z' || c == 'z') {
                if (ci > 0) { subpaths.add(Arrays.copyOf(cur, ci)); ci = 0; }
                i++;
            } else {
                i++;
            }
        }
        if (ci > 0) subpaths.add(Arrays.copyOf(cur, ci));
        return subpaths;
    }

    private static int[] readFloat(String s, int i) {
        int n = s.length();
        while (i < n && (s.charAt(i) == ' ' || s.charAt(i) == ',')) i++;
        int start = i;
        if (i < n && s.charAt(i) == '-') i++;
        while (i < n && ((s.charAt(i) >= '0' && s.charAt(i) <= '9') || s.charAt(i) == '.')) i++;
        return new int[]{Float.floatToRawIntBits(Float.parseFloat(s.substring(start, i))), i};
    }

    private static void writeSubpaths(DataOutputStream out, List<float[]> subpaths) throws IOException {
        out.writeShort(subpaths.size());
        for (float[] sp : subpaths) {
            out.writeShort(sp.length / 2);
            for (float v : sp) out.writeShort(Math.round(v * 100f));
        }
    }

    /**
     * Exact maximum Euclidean translation distance (minus CLIP_MARGIN) before any eye vertex can reach the body outline.
     * Returns 0 if any eye vertex is outside the body or if the body has multiple subpaths.
     */
    static float computeSafeShift(List<float[]> bodySubpaths, List<float[]> eyeSubpaths) {
        if (bodySubpaths.size() != 1 || eyeSubpaths.isEmpty()) return 0f;
        float[] body = bodySubpaths.get(0);
        int bn = body.length / 2;
        if (bn < 3) return 0f;
        double minDistSq = Double.MAX_VALUE;
        for (float[] eye : eyeSubpaths) {
            for (int k = 0; k < eye.length; k += 2) {
                float px = eye[k], py = eye[k + 1];
                if (!pointInPolygon(px, py, body, bn)) return 0f;
                for (int i = 0; i < bn; i++) {
                    int j = (i + 1) % bn;
                    double d2 = pointSegmentDistSq(px, py, body[i * 2], body[i * 2 + 1], body[j * 2], body[j * 2 + 1]);
                    if (d2 < minDistSq) minDistSq = d2;
                }
            }
        }
        double dist = Math.sqrt(minDistSq) - CLIP_MARGIN;
        return dist <= 0 ? 0f : (float) dist;
    }

    static boolean pointInPolygon(float px, float py, float[] poly, int n) {
        boolean inside = false;
        int j = n - 1;
        for (int i = 0; i < n; i++) {
            float xi = poly[i * 2], yi = poly[i * 2 + 1];
            float xj = poly[j * 2], yj = poly[j * 2 + 1];
            if ((yi > py) != (yj > py) && px < (xj - xi) * (py - yi) / (yj - yi) + xi) inside = !inside;
            j = i;
        }
        return inside;
    }

    private static double pointSegmentDistSq(double px, double py, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1, dy = y2 - y1, len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - x1) * dx + (py - y1) * dy) / len2));
        double cx = x1 + t * dx - px, cy = y1 + t * dy - py;
        return cx * cx + cy * cy;
    }
}

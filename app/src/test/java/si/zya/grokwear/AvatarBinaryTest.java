package si.zya.grokwear;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import static org.junit.Assert.*;

public class AvatarBinaryTest {
    private static JSONObject loadJson() throws Exception {
        Path file = Paths.get("src/main/assets/bot-avatar.json");
        if (!Files.exists(file)) file = Paths.get("app/src/main/assets/bot-avatar.json");
        return new JSONObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    private static List<float[]> decodeSubpaths(ByteBuffer bb) {
        List<float[]> out = new ArrayList<>();
        final List<Float> cur = new ArrayList<>();
        AvatarBinary.readPath(bb, new AvatarBinary.PathSink() {
            @Override public void moveTo(float x, float y) { cur.clear(); cur.add(x); cur.add(y); }
            @Override public void lineTo(float x, float y) { cur.add(x); cur.add(y); }
            @Override public void close() {
                float[] arr = new float[cur.size()];
                for (int i = 0; i < arr.length; i++) arr[i] = cur.get(i);
                out.add(arr);
                cur.clear();
            }
        });
        return out;
    }

    @Test public void binaryRoundTripMatchesEveryShapeExpressionColorAndClipExactly() throws Exception {
        JSONObject src = loadJson();
        byte[] encoded = AvatarBinary.encode(src);
        assertTrue("Binary should be much smaller than 435 KB JSON", encoded.length < 200_000);
        AvatarBinary bin = new AvatarBinary(encoded);

        // Palette & dark theme colors
        JSONArray palette = src.getJSONArray("palette");
        assertEquals(palette.length(), bin.colors.size());
        for (int i = 0; i < palette.length(); i++) {
            JSONObject c = palette.getJSONObject(i);
            int expected = 0xff000000 | Integer.parseInt(AvatarPolicy.colorHex(c.getString("value")).substring(1), 16);
            assertEquals(Integer.valueOf(expected), bin.colors.get(c.getString("id")));
        }
        JSONObject themes = src.getJSONObject("themeColors");
        assertEquals(themes.length(), bin.themeDark.size());
        Iterator<String> tk = themes.keys();
        while (tk.hasNext()) {
            String k = tk.next();
            int expected = 0xff000000 | Integer.parseInt(themes.getJSONObject(k).getString("dark").substring(1), 16);
            assertEquals(Integer.valueOf(expected), bin.themeDark.get(k));
        }

        // Clips
        JSONArray clips = src.getJSONObject("timings").getJSONArray("clips");
        assertEquals(clips.length(), bin.motion.size());
        for (int i = 0; i < clips.length(); i++) {
            JSONObject clip = clips.getJSONObject(i);
            AvatarMotion expected = new AvatarMotion(clip);
            AvatarMotion actual = bin.motion.get(clip.getString("name"));
            assertNotNull(actual);
            assertEquals(expected.duration, actual.duration, 0);
            for (double t = 0; t <= expected.duration; t += 0.37) {
                assertEquals(expected.position.at(t, 0, 0), actual.position.at(t, 0, 0), 1e-9);
                assertEquals(expected.rotation.at(t, 1, 0), actual.rotation.at(t, 1, 0), 1e-9);
                assertEquals(expected.squash.at(t, 0, 1), actual.squash.at(t, 0, 1), 1e-9);
                assertEquals(expected.scale.at(t, 0, 0.6), actual.scale.at(t, 0, 0.6), 1e-9);
                assertEquals(expected.blink(t), actual.blink(t), 1e-9);
                assertEquals(expected.mood(t, "neutral"), actual.mood(t, "neutral"));
            }
        }

        // Every shape's body, painted parts, 9 expressions, and safeShift invariant
        JSONObject shapes = src.getJSONObject("shapes");
        assertEquals(shapes.length(), bin.shapes.size());
        Iterator<String> sk = shapes.keys();
        int positiveSafeCount = 0;
        while (sk.hasNext()) {
            String shapeName = sk.next();
            JSONObject s = shapes.getJSONObject(shapeName);
            ByteBuffer bodyBb = bin.bodySlice(shapeName);
            List<float[]> expectedBody = AvatarBinary.parsePolyline(s.getString("body"));
            List<float[]> actualBody = decodeSubpaths(bodyBb);
            assertSubpathsMatch(shapeName + ":body", expectedBody, actualBody);

            JSONArray painted = s.optJSONArray("painted");
            int pc = bodyBb.getShort() & 0xffff;
            assertEquals(painted == null ? 0 : painted.length(), pc);
            for (int i = 0; i < pc; i++) {
                JSONObject part = painted.getJSONObject(i);
                int expectedFill = 0xff000000 | Integer.parseInt(AvatarPolicy.colorHex(part.getString("fill")).substring(1), 16);
                assertEquals(expectedFill, bodyBb.getInt());
                assertSubpathsMatch(shapeName + ":painted:" + i, AvatarBinary.parsePolyline(part.getString("d")), decodeSubpaths(bodyBb));
            }

            JSONObject eyes = s.getJSONObject("eyes");
            Iterator<String> ek = eyes.keys();
            while (ek.hasNext()) {
                String expr = ek.next();
                ByteBuffer eyeBb = bin.eyesSlice(shapeName, expr);
                JSONArray ep = eyes.getJSONArray(expr);
                int ec = eyeBb.getShort() & 0xffff;
                assertEquals(ep.length(), ec);
                List<float[]> allEyes = new ArrayList<>();
                for (int i = 0; i < ec; i++) {
                    List<float[]> exp = AvatarBinary.parsePolyline(ep.getString(i));
                    List<float[]> act = decodeSubpaths(eyeBb);
                    assertSubpathsMatch(shapeName + ":" + expr + ":" + i, exp, act);
                    allEyes.addAll(act);
                }
                float safe = bin.safeShift(shapeName, expr);
                if (safe > 0f) {
                    positiveSafeCount++;
                    // Verify every eye vertex shifted by safe in 8 compass directions stays strictly inside body!
                    float[] bodyPoly = actualBody.get(0);
                    int bn = bodyPoly.length / 2;
                    for (float[] eyePoly : allEyes) {
                        for (int k = 0; k < eyePoly.length; k += 2) {
                            for (int dir = 0; dir < 8; dir++) {
                                double ang = dir * Math.PI / 4.0;
                                float sx = eyePoly[k] + (float) (Math.cos(ang) * safe);
                                float sy = eyePoly[k + 1] + (float) (Math.sin(ang) * safe);
                                assertTrue(shapeName + ":" + expr + " safeShift=" + safe + " left body",
                                    AvatarBinary.pointInPolygon(sx, sy, bodyPoly, bn));
                            }
                        }
                    }
                }
            }
        }
        assertTrue("Most shape/expression pairs should have positive safeShift", positiveSafeCount > 200);
    }

    private static void assertSubpathsMatch(String label, List<float[]> expected, List<float[]> actual) {
        assertEquals(label, expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            float[] a = expected.get(i), b = actual.get(i);
            assertEquals(label + "[" + i + "]", a.length, b.length);
            for (int j = 0; j < a.length; j++) assertEquals(label + "[" + i + "][" + j + "]", a[j], b[j], 0.006f);
        }
    }
}

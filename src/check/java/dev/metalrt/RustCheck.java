// AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file
package dev.metalrt;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/** The Java code Rust replaced, kept as the reference: same random input, output must match bit for bit. */
public final class RustCheck {
    public static void main(String[] args) throws Exception {
        Native.load();
        check(Blood.describe().equals("rust"), "rust is the default, not " + Blood.describe());
        Random random = new Random(1);
        for (int run = 0; run < 2000; run++) {
            quads(random, run == 0 ? 0 : random.nextInt(300));
            lamps(random, run == 0 ? 0 : random.nextInt(600));
        }
        System.out.println("Rust output matches Java");
    }

    private static void quads(Random random, int quads) {
        int[] interleaved = random.ints(quads * 14L + random.nextInt(20)).toArray();
        int[] positions = new int[quads * 12], data = new int[quads * 2], start = new int[4];
        for (int q = 0; q < quads; q++) start[kind(interleaved, q) + 1]++;
        int solid = start[1], glass = start[2];
        start[2] += solid;
        for (int q = 0; q < quads; q++) {
            int to = start[kind(interleaved, q)]++;
            System.arraycopy(interleaved, q * 14, positions, to * 12, 12);
            System.arraycopy(interleaved, q * 14 + 12, data, to * 2, 2);
        }
        int[] gotPositions = new int[quads * 12], gotData = new int[quads * 2];
        long counts = Native.splitQuads(interleaved, quads, gotPositions, gotData);
        check(counts == ((long) solid << 32 | glass), "quad counts");
        check(Arrays.equals(positions, gotPositions) && Arrays.equals(data, gotData), "quad arrays");
    }

    private static int kind(int[] interleaved, int q) {
        int flags = interleaved[q * 14 + 13] >>> 24;
        return (flags & 1) != 0 ? 2 : (flags & 32) != 0 ? 1 : 0;
    }

    private static void lamps(Random random, int sources) {
        List<float[]> blocks = new ArrayList<>();
        float[] flat = new float[sources * 5];
        for (int i = 0; i < sources; i++) {
            // whole coordinates on a small grid, so equal keys happen and order among them is checked
            float[] l = { random.nextInt(8), random.nextInt(8), random.nextInt(8), random.nextFloat() * 3, random.nextInt(1 << 24) };
            blocks.add(l);
            System.arraycopy(l, 0, flat, i * 5, 5);
        }
        double eyeX = random.nextInt(8), eyeY = random.nextDouble() * 8, eyeZ = random.nextInt(8);
        int originX = random.nextInt(64) - 32, originY = 0, originZ = 16;
        int count = random.nextInt(3), limit = random.nextInt(Lamps.MAX + 1);
        int room = Math.max(0, limit - count);

        ByteBuffer want = ByteBuffer.allocateDirect((Lamps.MAX + 3) * 32).order(ByteOrder.nativeOrder());
        ByteBuffer got = ByteBuffer.allocateDirect(want.capacity()).order(ByteOrder.nativeOrder());
        want.position(count * 32);
        blocks.sort(Comparator.comparingDouble(l -> Math.sqrt((l[0] - eyeX) * (l[0] - eyeX)
                + (l[1] - eyeY) * (l[1] - eyeY) + (l[2] - eyeZ) * (l[2] - eyeZ)) - l[3] * 16));
        float reach = 1e9f;
        int written = count;
        for (float[] l : blocks) {
            if (written >= limit) {
                reach = (float) Math.sqrt((l[0] - eyeX) * (l[0] - eyeX) + (l[1] - eyeY) * (l[1] - eyeY) + (l[2] - eyeZ) * (l[2] - eyeZ));
                break;
            }
            float s = Math.min(l[3], 2);
            int rgb = (int) l[4];
            want.putFloat(l[0] - originX).putFloat(l[1] - originY).putFloat(l[2] - originZ)
                    .putFloat(16 * Math.min(l[3], 1.25f)).putFloat((rgb >> 16 & 255) / 255f * s)
                    .putFloat((rgb >> 8 & 255) / 255f * s).putFloat((rgb & 255) / 255f * s).putFloat(0);
            written++;
        }
        float gotReach = Native.selectLamps(flat, sources, eyeX, eyeY, eyeZ, originX, originY, originZ, got, count, room);
        check(reach == gotReach, "reach " + reach + " != " + gotReach);
        check(want.clear().equals(got), "lamp bytes");
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}

package com.power.pedestals3d.client;

import com.power.pedestals3d.client.ObjModel.Vertex;

import java.util.*;

/**
 * Prepares a model for the shader-pack path, where every face is sent each frame
 * and Iris/Oculus does extra work (tangents etc.) per four-cornered face.
 */
public final class MeshPrep {

    private MeshPrep() {}

    /**
     * Joins pairs of neighbouring triangles into real quads.
     * Triangles (a,b,c) and (c,d,a) become quad [a,b,c,d]; Minecraft draws a quad as
     * (a,b,c) + (c,d,a), so the result looks exactly the same. Only triangles whose shared
     * corners have identical position, UV and normal are joined, so UV seams stay intact.
     * Unpaired triangles become quads with the last corner repeated.
     *
     * @param tris vertices, three per triangle, all of one material
     * @return vertices, four per quad
     */
    public static List<Vertex> toQuads(List<Vertex> tris) {
        int n = tris.size() / 3;
        // directed edge (from, to) -> triangle index and the corner it starts at
        Map<Long, int[]> edges = new HashMap<>(n * 4);
        Map<Key, Integer> ids = new HashMap<>(n * 2);
        int[] id = new int[n * 3];
        for (int i = 0; i < n * 3; i++) {
            Integer next = ids.size();
            Integer had = ids.putIfAbsent(new Key(tris.get(i)), next);
            id[i] = had != null ? had : next;
        }
        for (int t = 0; t < n; t++)
            for (int k = 0; k < 3; k++)
                edges.putIfAbsent(edge(id[t * 3 + k], id[t * 3 + (k + 1) % 3]), new int[]{t, k});

        boolean[] used = new boolean[n];
        List<Vertex> out = new ArrayList<>(n * 4);
        for (int t = 0; t < n; t++) {
            if (used[t]) continue;
            used[t] = true;
            boolean paired = false;
            for (int k = 0; k < 3 && !paired; k++) {
                // this triangle's edge (p -> q); a neighbour has it as (q -> p)
                int p = id[t * 3 + k], q = id[t * 3 + (k + 1) % 3];
                int[] other = edges.get(edge(q, p));
                if (other == null || used[other[0]]) continue;
                int o = other[0], ok = other[1];
                used[o] = true;
                paired = true;
                // this triangle in order (q, r, p), then the neighbour's free corner
                Vertex vq = tris.get(t * 3 + (k + 1) % 3);
                Vertex vr = tris.get(t * 3 + (k + 2) % 3);
                Vertex vp = tris.get(t * 3 + k);
                Vertex vd = tris.get(o * 3 + (ok + 2) % 3);
                out.add(vq); out.add(vr); out.add(vp); out.add(vd);
            }
            if (!paired) {
                out.add(tris.get(t * 3)); out.add(tris.get(t * 3 + 1));
                out.add(tris.get(t * 3 + 2)); out.add(tris.get(t * 3 + 2));
            }
        }
        return out;
    }

    /**
     * Coarse copy for the shadow pass: vertices are snapped to a grid of about
     * {@code cells} steps across the model and merged; collapsed triangles are dropped.
     * Shadows only need the outline, so this can be 5-20x smaller.
     */
    public static List<Vertex> simplify(List<Vertex> tris, float minX, float minY, float minZ,
                                        float size, int cells) {
        float step = Math.max(size, 1e-6f) / cells;
        Map<Long, float[]> sum = new HashMap<>();
        long[] cell = new long[tris.size()];
        for (int i = 0; i < tris.size(); i++) {
            Vertex v = tris.get(i);
            long c = ((long) Math.floor((v.x - minX) / step) & 0x1FFFFF) << 42
                   | ((long) Math.floor((v.y - minY) / step) & 0x1FFFFF) << 21
                   |  ((long) Math.floor((v.z - minZ) / step) & 0x1FFFFF);
            cell[i] = c;
            float[] s = sum.computeIfAbsent(c, k -> new float[4]);
            s[0] += v.x; s[1] += v.y; s[2] += v.z; s[3]++;
        }
        Set<List<Long>> seen = new HashSet<>();
        List<Vertex> out = new ArrayList<>();
        for (int t = 0; t + 2 < tris.size(); t += 3) {
            long a = cell[t], b = cell[t + 1], c = cell[t + 2];
            if (a == b || b == c || c == a) continue;
            Long[] key = {a, b, c};
            Arrays.sort(key);
            if (!seen.add(Arrays.asList(key))) continue;
            for (int k = 0; k < 3; k++) {
                Vertex v = tris.get(t + k);
                float[] s = sum.get(cell[t + k]);
                out.add(new Vertex(s[0] / s[3], s[1] / s[3], s[2] / s[3],
                        v.u, v.v, v.nx, v.ny, v.nz, v.material));
            }
        }
        return out;
    }

    private static long edge(int from, int to) {
        return ((long) from << 32) | (to & 0xFFFFFFFFL);
    }

    /** Groups vertices that are identical in everything that is drawn. */
    private record Key(float x, float y, float z, float u, float v, float nx, float ny, float nz) {
        Key(Vertex v) { this(v.x, v.y, v.z, v.u, v.v, v.nx, v.ny, v.nz); }
    }
}

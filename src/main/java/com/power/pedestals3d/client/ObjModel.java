package com.power.pedestals3d.client;

import java.io.*;
import java.util.*;

/**
 * Wavefront OBJ parser with MTL support.
 *
 * Texture resolution order:
 *   1. mtllib line inside OBJ -> parse sibling .mtl file -> map_Kd per material
 *   2. Explicit mtlOverrideFile passed in (from model_data.json "mtl" field)
 *   3. fallbackTexture for any material with no resolved texture
 *      (also used if MTL parsing finds materials but none match the usemtl names)
 */
public class ObjModel {

    public static class Vertex {
        public final float x, y, z;
        public final float u, v;
        public final float nx, ny, nz;
        public final String material;

        public Vertex(float x, float y, float z,
                      float u, float v,
                      float nx, float ny, float nz,
                      String material) {
            this.x = x; this.y = y; this.z = z;
            this.u = u; this.v = v;
            this.nx = nx; this.ny = ny; this.nz = nz;
            this.material = material;
        }
    }

    /** material name -> texture filename (from MTL map_Kd) */
    public final Map<String, String> materialTextures = new LinkedHashMap<>();

    /** Flat triangle list (every 3 Vertex = 1 triangle) */
    public final List<Vertex> triangles = new ArrayList<>();

    /** AABB */
    public float minX, maxX, minY, maxY, minZ, maxZ;
    private boolean aabbInit = false;

    // ------------------------------------------------------------------
    // Loading
    // ------------------------------------------------------------------

    /**
     * @param file              the .obj file
     * @param mtlOverrideFile   explicit .mtl file from model_data.json (may be null)
     * @param fallbackTexture   texture filename if MTL lookup fails (may be null)
     */
    public static ObjModel load(File file, File mtlOverrideFile, String fallbackTexture)
            throws IOException {
        ObjModel model = new ObjModel();
        File dir = file.getParentFile();

        List<float[]> positions = new ArrayList<>();
        List<float[]> texcoords = new ArrayList<>();
        List<float[]> normals   = new ArrayList<>();
        String currentMaterial  = null;

        // Load explicit MTL override first (lower priority than inline mtllib)
        if (mtlOverrideFile != null && mtlOverrideFile.exists()) {
            System.out.println("[PedestalMod] Loading MTL override: " + mtlOverrideFile.getName());
            parseMtl(mtlOverrideFile, model.materialTextures);
        }

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;

                int sep = line.indexOf(' ');
                if (sep < 0) continue;
                String directive = line.substring(0, sep).toLowerCase();
                String rest      = line.substring(sep).trim();
                String[] parts   = rest.split("\\s+");

                switch (directive) {
                    case "mtllib" -> {
                        for (String mtlName : parts) {
                            if (mtlName.isBlank()) continue;
                            // Try exact path first, then case-insensitive
                            File mtlFile = new File(dir, mtlName);
                            if (!mtlFile.exists()) mtlFile = findFileCI(dir, mtlName);
                            // Also try just the filename part (strips any embedded path)
                            if (mtlFile == null || !mtlFile.exists()) {
                                String justName = new File(mtlName.replace('\\', '/')).getName();
                                mtlFile = new File(dir, justName);
                                if (!mtlFile.exists()) mtlFile = findFileCI(dir, justName);
                            }
                            if (mtlFile != null && mtlFile.exists()) {
                                System.out.println("[PedestalMod] Parsing MTL: " + mtlFile.getAbsolutePath());
                                parseMtl(mtlFile, model.materialTextures);
                            } else {
                                System.err.println("[PedestalMod] MTL not found: " + mtlName
                                        + " (looked in " + dir.getAbsolutePath() + ")");
                            }
                        }
                    }
                    case "usemtl" -> currentMaterial = rest.isEmpty() ? null : rest;
                    case "v" -> {
                        if (parts.length < 3) continue;
                        float px = Float.parseFloat(parts[0]);
                        float py = Float.parseFloat(parts[1]);
                        float pz = Float.parseFloat(parts[2]);
                        positions.add(new float[]{px, py, pz});
                        model.expandAabb(px, py, pz);
                    }
                    case "vt" -> texcoords.add(new float[]{
                            parts.length > 0 ? Float.parseFloat(parts[0]) : 0f,
                            parts.length > 1 ? Float.parseFloat(parts[1]) : 0f});
                    case "vn" -> {
                        if (parts.length < 3) continue;
                        normals.add(new float[]{
                                Float.parseFloat(parts[0]),
                                Float.parseFloat(parts[1]),
                                Float.parseFloat(parts[2])});
                    }
                    case "f" -> {
                        List<int[]> faceVerts = new ArrayList<>();
                        for (String token : parts) {
                            if (!token.isBlank()) faceVerts.add(parseIndex(token));
                        }
                        for (int i = 1; i + 1 < faceVerts.size(); i++) {
                            model.triangles.add(resolve(faceVerts.get(0),   positions, texcoords, normals, currentMaterial));
                            model.triangles.add(resolve(faceVerts.get(i),   positions, texcoords, normals, currentMaterial));
                            model.triangles.add(resolve(faceVerts.get(i+1), positions, texcoords, normals, currentMaterial));
                        }
                    }
                }
            }
        }

        // Log what materials and textures we found
        System.out.println("[PedestalMod] OBJ loaded: " + file.getName()
                + " | triangles=" + (model.triangles.size() / 3)
                + " | materialTextures=" + model.materialTextures);

        // Collect all material names actually used in the geometry
        Set<String> usedMats = new LinkedHashSet<>();
        for (Vertex vx : model.triangles) {
            if (vx.material != null) usedMats.add(vx.material);
        }
        System.out.println("[PedestalMod] Materials used in geometry: " + usedMats);

        // For any used material that has no texture mapping, assign the fallback
        if (fallbackTexture != null && !fallbackTexture.isBlank()) {
            for (String mat : usedMats) {
                if (!model.materialTextures.containsKey(mat)) {
                    System.out.println("[PedestalMod] No texture for material '" + mat
                            + "' -> using fallback: " + fallbackTexture);
                    model.materialTextures.put(mat, fallbackTexture);
                }
            }
            // Also cover null-material vertices
            if (usedMats.isEmpty() || usedMats.contains(null)) {
                model.materialTextures.put("__none__", fallbackTexture);
            }
        }

        // If still no texture mappings at all, everything goes to fallback
        if (model.materialTextures.isEmpty() && fallbackTexture != null && !fallbackTexture.isBlank()) {
            model.materialTextures.put("__fallback__", fallbackTexture);
            List<Vertex> fixed = new ArrayList<>(model.triangles.size());
            for (Vertex vx : model.triangles) {
                fixed.add(new Vertex(vx.x, vx.y, vx.z, vx.u, vx.v, vx.nx, vx.ny, vx.nz, "__fallback__"));
            }
            model.triangles.clear();
            model.triangles.addAll(fixed);
        }

        return model;
    }

    // ------------------------------------------------------------------
    // MTL parsing
    // ------------------------------------------------------------------

    private static void parseMtl(File mtlFile, Map<String, String> out) throws IOException {
        String currentMat = null;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(mtlFile), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int sep = line.indexOf(' ');
                if (sep < 0) continue;
                String directive = line.substring(0, sep).toLowerCase();
                String rest      = line.substring(sep).trim();

                switch (directive) {
                    case "newmtl" -> {
                        currentMat = rest;
                        System.out.println("[PedestalMod]   MTL material: " + currentMat);
                    }
                    case "map_kd" -> {
                        if (currentMat != null && !rest.isBlank()) {
                            // Strip any directory path — texture must be in the object folder
                            String texName = new File(rest.replace('\\', '/')).getName();
                            out.put(currentMat, texName);
                            System.out.println("[PedestalMod]   map_Kd: " + currentMat + " -> " + texName);
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void expandAabb(float px, float py, float pz) {
        if (!aabbInit) {
            minX = maxX = px; minY = maxY = py; minZ = maxZ = pz;
            aabbInit = true;
        } else {
            if (px < minX) minX = px; if (px > maxX) maxX = px;
            if (py < minY) minY = py; if (py > maxY) maxY = py;
            if (pz < minZ) minZ = pz; if (pz > maxZ) maxZ = pz;
        }
    }

    private static File findFileCI(File dir, String name) {
        if (dir == null || !dir.isDirectory()) return null;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.getName().equalsIgnoreCase(name)) return f;
        }
        return null;
    }

    private static int[] parseIndex(String token) {
        String[] p = token.split("/", -1);
        int vi  = p.length > 0 && !p[0].isEmpty() ? Integer.parseInt(p[0]) : 0;
        int vti = p.length > 1 && !p[1].isEmpty() ? Integer.parseInt(p[1]) : 0;
        int vni = p.length > 2 && !p[2].isEmpty() ? Integer.parseInt(p[2]) : 0;
        return new int[]{vi, vti, vni};
    }

    private static Vertex resolve(int[] idx,
                                   List<float[]> positions,
                                   List<float[]> texcoords,
                                   List<float[]> normals,
                                   String material) {
        int vi = idx[0], vti = idx[1], vni = idx[2];
        float[] p = vi  > 0 && vi  <= positions.size() ? positions.get(vi  - 1) : new float[]{0,0,0};
        float[] t = vti > 0 && vti <= texcoords.size() ? texcoords.get(vti - 1) : new float[]{0,0};
        float[] n = vni > 0 && vni <= normals.size()   ? normals  .get(vni - 1) : new float[]{0,1,0};
        return new Vertex(p[0], p[1], p[2], t[0], t[1], n[0], n[1], n[2], material);
    }

    // ------------------------------------------------------------------
    // Renderer utilities
    // ------------------------------------------------------------------

    public float autoScale(float targetSize) {
        float dx = maxX - minX, dy = maxY - minY, dz = maxZ - minZ;
        float biggest = Math.max(dx, Math.max(dy, dz));
        return biggest > 0 ? targetSize / biggest : 1f;
    }

    public float[] centerOffset() {
        return new float[]{
                -(minX + (maxX - minX) / 2f),
                -minY,
                -(minZ + (maxZ - minZ) / 2f)
        };
    }

    private Map<String, List<Vertex>> byMaterial;   // built once, the model never changes
    private Map<String, List<Vertex>> quadsByMaterial, shadowQuadsByMaterial;

    /** Same faces as groupByMaterial(), joined into quads (4 vertices each) for shader packs. */
    public Map<String, List<Vertex>> quadsByMaterial() {
        if (quadsByMaterial == null) {
            Map<String, List<Vertex>> q = new LinkedHashMap<>();
            groupByMaterial().forEach((m, tris) -> q.put(m, MeshPrep.toQuads(tris)));
            quadsByMaterial = q;
        }
        return quadsByMaterial;
    }

    /** Coarse quads for the shader pack's shadow pass. */
    public Map<String, List<Vertex>> shadowQuadsByMaterial() {
        if (shadowQuadsByMaterial == null) {
            float size = Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ));
            Map<String, List<Vertex>> q = new LinkedHashMap<>();
            groupByMaterial().forEach((m, tris) ->
                    q.put(m, MeshPrep.toQuads(MeshPrep.simplify(tris, minX, minY, minZ, size, 24))));
            shadowQuadsByMaterial = q;
        }
        return shadowQuadsByMaterial;
    }

    public Map<String, List<Vertex>> groupByMaterial() {
        if (byMaterial != null) return byMaterial;
        Map<String, List<Vertex>> groups = new LinkedHashMap<>();
        for (int i = 0; i + 2 < triangles.size(); i += 3) {
            Vertex v0 = triangles.get(i);
            Vertex v1 = triangles.get(i + 1);
            Vertex v2 = triangles.get(i + 2);
            String mat = (v0.material != null && !v0.material.isEmpty())
                    ? v0.material : "__none__";
            List<Vertex> group = groups.computeIfAbsent(mat, k -> new ArrayList<>());
            group.add(v0);
            group.add(v1);
            group.add(v2);
        }
        byMaterial = groups;
        return groups;
    }
}

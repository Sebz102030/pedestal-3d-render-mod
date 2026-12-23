package com.power.pedestals3d.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.power.pedestals3d.block.PedestalBlockEntity;
import com.power.pedestals3d.util.ModelDataJson;
import com.power.pedestals3d.util.ObjectLoader;
import com.power.pedestals3d.util.TextComponentParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;

import java.util.*;

public class PedestalBERenderer implements BlockEntityRenderer<PedestalBlockEntity> {

    private static final float OBJECT_Y  = 3f / 16f;   // top of the pedestal plate
    private static final int   VIEW_DISTANCE = 48;      // blocks
    private static final float RESORT_THRESHOLD_DEG = 5f;

    private static final ResourceLocation WHITE =
            new ResourceLocation("minecraft", "textures/misc/white.png");

    // ── Per-pedestal sort cache ───────────────────────────────────────
    // Key = BlockPos, Value = last sorted triangle index array + last sort angle
    private static final Map<BlockPos, SortCache> SORT_CACHE = new WeakHashMap<>();

    private static class SortCache {
        int[]   order;      // indices into model.triangles / 3
        float   lastYaw;    // camera yaw when last sorted (degrees)
        String  objectName; // invalidate if object changes
    }

    public PedestalBERenderer(BlockEntityRendererProvider.Context ctx) {}

    // ─────────────────────────────────────────────────────────────────
    // render()
    // ─────────────────────────────────────────────────────────────────

    @Override
    public void render(PedestalBlockEntity be, float partialTick,
                       PoseStack ps, MultiBufferSource buf,
                       int combinedLight, int combinedOverlay) {

        String name = be.getSelectedObject();
        if (name == null || name.isBlank()) return;

        ObjModel model = ObjModelCache.getModel(name);
        if (model == null || model.triangles.isEmpty()) return;

        ModelDataJson data = ObjectLoader.loadModelData(name);
        if (data == null) data = new ModelDataJson();

        // ── rotation ─────────────────────────────────────────────────
        RECENTLY_RENDERED.add(be);
        float yRot = modelYaw(be, data, partialTick);

        // ── transform ────────────────────────────────────────────────
        ps.pushPose();
        ps.translate(0.5, OBJECT_Y, 0.5);
        ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(yRot - 90f));
        float sc = model.autoScale(0.5f) * data.scale;
        ps.scale(sc, sc, sc);
        float[] off = model.centerOffset();
        ps.translate(off[0], off[1], off[2]);

        if (ShaderPackCompat.isShaderPackInUse()) {
            // Iris / Oculus: go through Minecraft's normal entity rendering so the pack
            // lights it, gives it shadows and draws it in its shadow pass
            renderForShaderPack(model, name, data.flipV, ps, buf, combinedLight);
            ps.popPose();
            renderLabel(be, model, data, ps, buf, combinedLight);
            return;
        }

        Baked baked = bake(model, name, data.flipV);
        if (baked.translucent) {
            renderObj(model, data, name, be.getBlockPos(), ps, combinedLight, yRot);
        } else {
            renderBaked(baked, ps, combinedLight);
        }

        ps.popPose();
        renderLabel(be, model, data, ps, buf, combinedLight);
    }

    /** Name above the model, placed just over the model's top. */
    private void renderLabel(PedestalBlockEntity be, ObjModel model, ModelDataJson data,
                             PoseStack ps, MultiBufferSource buf, int combinedLight) {
        String labelJson = be.getLabelText();
        if (be.isShowLabel() && labelJson != null && !labelJson.isBlank()) {
            float modelHeight = (model.maxY - model.minY) * model.autoScale(0.5f) * data.scale;
            float labelY = OBJECT_Y + modelHeight + 0.28f;
            drawText(TextComponentParser.parse(labelJson),
                    ps, buf, combinedLight, 0.5f, labelY, 0.5f);
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // Fast path: the mesh is uploaded to the GPU once and reused every
    // frame by every pedestal showing the same object.
    // ─────────────────────────────────────────────────────────────────

    private static final Map<String, Baked> BAKED = new HashMap<>();

    private record Part(ResourceLocation texture, VertexBuffer buffer) {}

    private static class Baked {
        ObjModel model;         // re-bake if the cache loads a new model
        boolean  translucent;   // needs sorting, so use renderObj() instead
        final List<Part> parts = new ArrayList<>();
    }

    private static Baked bake(ObjModel model, String name, boolean flipV) {
        Baked old = BAKED.get(name);
        if (old != null && old.model == model) return old;
        if (old != null) old.parts.forEach(p -> p.buffer().close());

        Baked baked = new Baked();
        baked.model = model;
        BAKED.put(name, baked);

        Map<ResourceLocation, List<ObjModel.Vertex>> byTexture = new LinkedHashMap<>();
        model.groupByMaterial().forEach((material, vertices) -> {
            ResourceLocation tex = ObjModelCache.getTextureForMaterial(name, material);
            if (tex == null) tex = WHITE;
            if (ObjModelCache.isTranslucent(tex)) baked.translucent = true;
            byTexture.computeIfAbsent(tex, k -> new ArrayList<>()).addAll(vertices);
        });
        if (baked.translucent) return baked;

        Matrix4f mat  = new Matrix4f();
        Matrix3f norm = new Matrix3f();
        byTexture.forEach((tex, vertices) -> {
            BufferBuilder bb = new BufferBuilder(
                    vertices.size() * DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL.getVertexSize());
            bb.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
            for (ObjModel.Vertex v : vertices) emitVertex(bb, mat, norm, v, flipV, 255);
            VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
            vb.bind();
            vb.upload(bb.end());
            baked.parts.add(new Part(tex, vb));
        });
        VertexBuffer.unbind();
        return baked;
    }

    /**
     * Shader-pack path: faces are sent every frame as entity quads, so Iris/Oculus can apply
     * the pack's shaders. To keep that cheap, neighbouring triangles are pre-joined into real
     * quads, and the shadow pass gets a much coarser copy of the model.
     */
    private static void renderForShaderPack(ObjModel model, String name, boolean flipV,
                                            PoseStack ps, MultiBufferSource buf, int light) {
        Matrix4f pose = ps.last().pose();
        Matrix3f normal = ps.last().normal();
        var faces = ShaderPackCompat.isRenderingShadowPass()
                ? model.shadowQuadsByMaterial() : model.quadsByMaterial();
        faces.forEach((material, v) -> {
            ResourceLocation tex = ObjModelCache.getTextureForMaterial(name, material);
            if (tex == null) tex = WHITE;
            VertexConsumer vc = buf.getBuffer(ObjModelCache.isTranslucent(tex)
                    ? RenderType.entityTranslucent(tex) : RenderType.entityCutoutNoCull(tex));
            for (int i = 0; i < v.size(); i++) entityVertex(vc, pose, normal, v.get(i), flipV, light);
        });
    }

    private static void entityVertex(VertexConsumer vc, Matrix4f pose, Matrix3f normal,
                                     ObjModel.Vertex v, boolean flipV, int light) {
        vc.vertex(pose, v.x, v.y, v.z)
          .color(255, 255, 255, 255)
          .uv(v.u, flipV ? 1f - v.v : v.v)
          .overlayCoords(OverlayTexture.NO_OVERLAY)
          .uv2(light)
          .normal(normal, v.nx, v.ny, v.nz)
          .endVertex();
    }

    /** Set by ClientSetup once assets/pedestals3d/shaders/core/pedestal_lit loads. */
    public static volatile ShaderInstance litShader;

    private static void renderBaked(Baked baked, PoseStack ps, int combinedLight) {
        ShaderInstance lit = litShader;

        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();

        var lightTexture = Minecraft.getInstance().gameRenderer.lightTexture();
        if (lit != null) {
            // World lighting: lightmap (night, caves, torch colour) + directional shading
            RenderSystem.setShader(() -> lit);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            lightTexture.turnOnLightLayer();                         // lightmap -> Sampler2
            if (lit.getUniform("LightUV") != null)
                lit.getUniform("LightUV").set(combinedLight & 0xFFFF, (combinedLight >> 16) & 0xFFFF);
            if (lit.getUniform("NormalMat") != null)
                lit.getUniform("NormalMat").set(ps.last().normal());
        } else {
            // Fallback if the shader failed to load: old flat brightness
            float bright = brightness(combinedLight);
            RenderSystem.setShader(GameRenderer::getPositionTexColorNormalShader);
            RenderSystem.setShaderColor(bright, bright, bright, 1f);
        }

        Matrix4f view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(ps.last().pose());
        for (Part part : baked.parts) {
            RenderSystem.setShaderTexture(0, part.texture());
            part.buffer().bind();
            part.buffer().drawWithShader(view, RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
        }
        VertexBuffer.unbind();

        if (lit != null) lightTexture.turnOffLightLayer();
        RenderSystem.enableCull();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }


    private static float brightness(int combinedLight) {
        int blockLight = (combinedLight >>  4) & 0xF;
        int skyLight   = (combinedLight >> 20) & 0xF;
        return Math.max(Math.max(blockLight, skyLight) / 15.0f, 0.15f);
    }

    // ─────────────────────────────────────────────────────────────────
    // Slow path for see-through textures: cached depth sort
    // ─────────────────────────────────────────────────────────────────

    private void renderObj(ObjModel model, ModelDataJson data, String objectName,
                            BlockPos pos, PoseStack ps, int combinedLight, float modelYaw) {

        int triCount = model.triangles.size() / 3;
        if (triCount == 0) return;

        // ── Get or build sort cache ───────────────────────────────────
        SortCache cache = SORT_CACHE.computeIfAbsent(pos, k -> new SortCache());

        // Camera yaw from Minecraft (degrees, 0=south, increases clockwise)
        float camYaw = Minecraft.getInstance().player != null
                ? Minecraft.getInstance().player.getYRot() : 0f;
        // The sort needs to change when either camera or model yaw changes
        float effectiveAngle = (camYaw - modelYaw) % 360f;

        boolean needSort = cache.order == null
                || cache.order.length != triCount
                || !objectName.equals(cache.objectName)
                || Math.abs(angleDiff(effectiveAngle, cache.lastYaw)) > RESORT_THRESHOLD_DEG;

        if (needSort) {
            cache.order = buildSortOrder(model, ps.last().pose());
            cache.lastYaw = effectiveAngle;
            cache.objectName = objectName;
        }

        // ── Light ─────────────────────────────────────────────────────
        int lv = (int)(brightness(combinedLight) * 255);

        Matrix4f mat  = ps.last().pose();
        Matrix3f norm = ps.last().normal();

        // ── GL state ─────────────────────────────────────────────────
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        GL11.glDepthMask(true);   // write to depth buffer so walls occlude the model
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexColorNormalShader);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        // ── Draw sorted, batched by material ─────────────────────────
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder bb = tess.getBuilder();

        ResourceLocation currentTex = null;
        boolean batchOpen = false;

        for (int idx : cache.order) {
            int base = idx * 3;
            ObjModel.Vertex v0 = model.triangles.get(base);
            ObjModel.Vertex v1 = model.triangles.get(base + 1);
            ObjModel.Vertex v2 = model.triangles.get(base + 2);

            String matName = (v0.material != null && !v0.material.isEmpty())
                    ? v0.material : "__none__";
            ResourceLocation tex = ObjModelCache.getTextureForMaterial(objectName, matName);
            if (tex == null) tex = WHITE;

            if (!tex.equals(currentTex)) {
                // Flush old batch
                if (batchOpen) { tess.end(); batchOpen = false; }
                currentTex = tex;
                RenderSystem.setShaderTexture(0, currentTex);
                bb.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
                batchOpen = true;
            }

            emitVertex(bb, mat, norm, v0, data.flipV, lv);
            emitVertex(bb, mat, norm, v1, data.flipV, lv);
            emitVertex(bb, mat, norm, v2, data.flipV, lv);
        }

        if (batchOpen) tess.end();

        RenderSystem.enableCull();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }

    // ── Build sorted index array (back-to-front from camera) ─────────
    private static int[] buildSortOrder(ObjModel model, Matrix4f mat) {
        int triCount = model.triangles.size() / 3;

        // Camera in model-local space
        Matrix4f inv = new Matrix4f(mat).invert();
        Vector4f camLocal = new Vector4f(0, 0, 0, 1).mul(inv);
        float cx = camLocal.x, cy = camLocal.y, cz = camLocal.z;

        // Compute per-triangle centroid distance
        float[] distSq = new float[triCount];
        for (int i = 0; i < triCount; i++) {
            ObjModel.Vertex v0 = model.triangles.get(i * 3);
            ObjModel.Vertex v1 = model.triangles.get(i * 3 + 1);
            ObjModel.Vertex v2 = model.triangles.get(i * 3 + 2);
            float dx = (v0.x + v1.x + v2.x) / 3f - cx;
            float dy = (v0.y + v1.y + v2.y) / 3f - cy;
            float dz = (v0.z + v1.z + v2.z) / 3f - cz;
            distSq[i] = dx*dx + dy*dy + dz*dz;
        }

        // Sort indices descending (farthest first)
        Integer[] indices = new Integer[triCount];
        for (int i = 0; i < triCount; i++) indices[i] = i;
        Arrays.sort(indices, (a, b) -> Float.compare(distSq[b], distSq[a]));

        int[] result = new int[triCount];
        for (int i = 0; i < triCount; i++) result[i] = indices[i];
        return result;
    }

    private static float angleDiff(float a, float b) {
        float d = ((a - b) % 360f + 360f) % 360f;
        return d > 180f ? d - 360f : d;
    }

    private static void emitVertex(BufferBuilder bb, Matrix4f mat, Matrix3f norm,
                                    ObjModel.Vertex v, boolean flipV, int lv) {
        float texV = flipV ? (1f - v.v) : v.v;
        bb.vertex(mat, v.x, v.y, v.z)
          .uv(v.u, texV)
          .color(lv, lv, lv, 255)
          .normal(norm, v.nx, v.ny, v.nz)
          .endVertex();
    }

    // ─────────────────────────────────────────────────────────────────
    // Floating name tag — mirrors EntityRenderer.renderNameTag()
    // ─────────────────────────────────────────────────────────────────

    private void drawText(Component text, PoseStack ps, MultiBufferSource buf,
                          int light, float x, float y, float z) {
        var mc  = Minecraft.getInstance();
        var cam = mc.getEntityRenderDispatcher().camera;
        if (cam == null) return;

        ps.pushPose();
        ps.translate(x, y, z);
        ps.mulPose(cam.rotation());         // billboard: always face camera
        ps.scale(-0.025f, -0.025f, 0.025f); // same scale MC uses for name tags

        var mat  = ps.last().pose();
        var font = mc.font;
        float w  = font.width(text);
        float ox = -w / 2f;

        // Drawn the same way as a named mob's name tag:
        // 1) faint see-through copy with the dark background (visible through blocks)
        int background = (int) (mc.options.getBackgroundOpacity(0.25f) * 255f) << 24;
        font.drawInBatch(text, ox, 0f, 0x20FFFFFF, false, mat, buf,
                net.minecraft.client.gui.Font.DisplayMode.SEE_THROUGH, background, light);
        // 2) normal, fully opaque copy on top; shader packs draw this one crisply
        font.drawInBatch(text, ox, 0f, -1, false, mat, buf,
                net.minecraft.client.gui.Font.DisplayMode.NORMAL, 0, light);

        ps.popPose();
    }

    // ─────────────────────────────────────────────────────────────────
    // Visibility: hide only when too far, off screen, or behind blocks
    // ─────────────────────────────────────────────────────────────────

    @Override public int getViewDistance() { return VIEW_DISTANCE; }

    /** Pedestals drawn recently; used to find which model the player clicked. */
    static final Set<PedestalBlockEntity> RECENTLY_RENDERED =
            Collections.newSetFromMap(new WeakHashMap<>());

    static float modelYaw(PedestalBlockEntity be, ModelDataJson data, float partialTick) {
        if (data.rotationEnabled) return (be.getRotationAngle() + partialTick * data.rotationSpeed) % 360f;
        if (data.useFacing)       return be.getPlacementFacingYaw() + 180f;
        return data.fixedYDegrees;
    }

    /**
     * Distance along the ray to where it first hits this pedestal's model triangles,
     * or -1 if it misses. Undoes the same transform render() applies.
     */
    static double rayHitModel(PedestalBlockEntity be, Vec3 from, Vec3 dir, double maxDist, float partialTick) {
        String name = be.getSelectedObject();
        if (name == null || name.isBlank()) return -1;
        ObjModel model = ObjModelCache.getModel(name);
        if (model == null || model.triangles.isEmpty()) return -1;
        ModelDataJson data = ObjectLoader.loadModelData(name);
        if (data == null) data = new ModelDataJson();

        // quick reject with the model's box
        if (renderBounds(be).clip(from, from.add(dir.scale(maxDist))).isEmpty()) return -1;

        BlockPos p = be.getBlockPos();
        float sc = model.autoScale(0.5f) * data.scale;
        float[] off = model.centerOffset();
        double a = Math.toRadians(-(modelYaw(be, data, partialTick) - 90f));
        double cos = Math.cos(a), sin = Math.sin(a);

        // ray origin and direction in the model's own coordinates
        double ox = from.x - (p.getX() + 0.5), oy = from.y - (p.getY() + OBJECT_Y), oz = from.z - (p.getZ() + 0.5);
        double lox = ( ox * cos + oz * sin) / sc - off[0];
        double loy =   oy / sc - off[1];
        double loz = (-ox * sin + oz * cos) / sc - off[2];
        double ldx = ( dir.x * cos + dir.z * sin) / sc;
        double ldy =   dir.y / sc;
        double ldz = (-dir.x * sin + dir.z * cos) / sc;

        double best = Double.MAX_VALUE;
        List<ObjModel.Vertex> t = model.triangles;
        for (int i = 0; i + 2 < t.size(); i += 3) {           // Moller-Trumbore, both sides
            ObjModel.Vertex v0 = t.get(i), v1 = t.get(i + 1), v2 = t.get(i + 2);
            double e1x = v1.x - v0.x, e1y = v1.y - v0.y, e1z = v1.z - v0.z;
            double e2x = v2.x - v0.x, e2y = v2.y - v0.y, e2z = v2.z - v0.z;
            double px = ldy * e2z - ldz * e2y, py = ldz * e2x - ldx * e2z, pz = ldx * e2y - ldy * e2x;
            double det = e1x * px + e1y * py + e1z * pz;
            if (Math.abs(det) < 1e-12) continue;
            double inv = 1.0 / det;
            double sx = lox - v0.x, sy = loy - v0.y, sz = loz - v0.z;
            double u = (sx * px + sy * py + sz * pz) * inv;
            if (u < 0 || u > 1) continue;
            double qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
            double v = (ldx * qx + ldy * qy + ldz * qz) * inv;
            if (v < 0 || u + v > 1) continue;
            double dist = (e2x * qx + e2y * qy + e2z * qz) * inv;   // in units of |dir| (= world blocks)
            if (dist > 0 && dist < best) best = dist;
        }
        return best <= maxDist ? best : -1;
    }

    /** World-space box around everything this pedestal draws, including spin and label. */
    public static AABB renderBounds(PedestalBlockEntity be) {
        BlockPos p = be.getBlockPos();
        AABB block = new AABB(p);
        String name = be.getSelectedObject();
        if (name == null || name.isBlank()) return block;
        ObjModel model = ObjModelCache.getModel(name);
        if (model == null || model.triangles.isEmpty()) return block;
        ModelDataJson data = ObjectLoader.loadModelData(name);
        float scale = model.autoScale(0.5f) * (data != null ? data.scale : 1f);

        double halfX  = (model.maxX - model.minX) / 2.0, halfZ = (model.maxZ - model.minZ) / 2.0;
        double radius = Math.sqrt(halfX * halfX + halfZ * halfZ) * scale;   // any rotation fits
        double top    = OBJECT_Y + (model.maxY - model.minY) * scale;
        if (be.isShowLabel() && be.getLabelText() != null && !be.getLabelText().isBlank()) {
            top += 0.6;
            radius = Math.max(radius, labelHalfWidth(be.getLabelText()) + 0.2);   // long names
        }
        double cx = p.getX() + 0.5, cz = p.getZ() + 0.5;
        return block.minmax(new AABB(cx - radius, p.getY(), cz - radius,
                                     cx + radius, p.getY() + top + 0.1, cz + radius));
    }

    private static final Map<String, Float> LABEL_WIDTH = new HashMap<>();

    /** Half the width of a label in blocks (name tags are drawn at 0.025 blocks per pixel). */
    private static float labelHalfWidth(String labelJson) {
        if (LABEL_WIDTH.size() > 256) LABEL_WIDTH.clear();
        return LABEL_WIDTH.computeIfAbsent(labelJson, j ->
                Minecraft.getInstance().font.width(TextComponentParser.parse(j)) * 0.025f / 2f);
    }

    /**
     * Always draw from the global list. Minecraft asks this on its chunk-building threads,
     * so it must not touch the model cache; distance, screen and "behind blocks" checks
     * still happen in shouldRender() and through getRenderBoundingBox().
     */
    @Override
    public boolean shouldRenderOffScreen(PedestalBlockEntity be) {
        return true;
    }

    @Override
    public boolean shouldRender(PedestalBlockEntity be, Vec3 camera) {
        AABB b = renderBounds(be);
        // distance to the nearest point of the model, so big models don't pop out early
        double dx = Math.max(0, Math.max(b.minX - camera.x, camera.x - b.maxX));
        double dy = Math.max(0, Math.max(b.minY - camera.y, camera.y - b.maxY));
        double dz = Math.max(0, Math.max(b.minZ - camera.z, camera.z - b.maxZ));
        if (dx * dx + dy * dy + dz * dz > VIEW_DISTANCE * VIEW_DISTANCE) return false;
        return !isOccluded(be, b, camera);
    }

    /**
     * Casts up to 27 rays from the camera to points spread through the model's box.
     * The model is hidden only if every ray hits a solid block first. Re-checked
     * every 5 ticks, or sooner once the camera moves more than half a block.
     */
    private static boolean isOccluded(PedestalBlockEntity be, AABB b, Vec3 cam) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.player.isSpectator()) return false;
        if (b.inflate(2).contains(cam)) return false;                // standing next to it

        long now = mc.level.getGameTime();
        if (be.occlusionCheckedAt == Long.MIN_VALUE) be.occlusionCheckedAt = now - 100;   // never checked
        double moved = Math.abs(cam.x - be.occlusionCamX) + Math.abs(cam.y - be.occlusionCamY)
                     + Math.abs(cam.z - be.occlusionCamZ);
        if (now - be.occlusionCheckedAt < 5 && moved < 0.5) return be.occluded;

        boolean hidden = true;
        double[] f = {0.15, 0.5, 0.85};
        outer:
        for (double fy : new double[]{0.5, 0.85, 0.15})
            for (double fx : f)
                for (double fz : f) {
                    Vec3 target = new Vec3(b.minX + (b.maxX - b.minX) * fx,
                                           b.minY + (b.maxY - b.minY) * fy,
                                           b.minZ + (b.maxZ - b.minZ) * fz);
                    BlockHitResult hit = mc.level.clip(new ClipContext(cam, target,
                            ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
                    if (hit.getType() == HitResult.Type.MISS
                            || hit.getBlockPos().equals(be.getBlockPos())) { hidden = false; break outer; }
                }

        be.occluded = hidden;
        be.occlusionCheckedAt = now;
        be.occlusionCamX = cam.x; be.occlusionCamY = cam.y; be.occlusionCamZ = cam.z;
        return hidden;
    }
}

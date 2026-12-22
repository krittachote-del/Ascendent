package com.example.ascendant.client;

import com.example.ascendant.AscendantMod;
import com.example.ascendant.entity.AscendantEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Ascendant drawn by code. Phase 1: a muscular figure with six pairs of wings, a halo behind,
 * glowing white eyes and a magic circle under the feet. Phase 2: a large white figure with a
 * black magic circle behind it. Dying kneels and dissolves.
 */
public class AscendantRenderer extends EntityRenderer<AscendantEntity> {

    private static final ResourceLocation WHITE =
            new ResourceLocation(AscendantMod.MODID, "textures/entity/ascendant_white.png");
    private static final int LAT = 12;
    private static final int LON = 16;

    public AscendantRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(AscendantEntity entity) {
        return WHITE;
    }

    @Override
    public void render(AscendantEntity e, float entityYaw, float partial, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        int phase = e.getEntityData().get(AscendantEntity.PHASE);
        int deathKind = e.getEntityData().get(AscendantEntity.DEATH_KIND);
        int deathT = e.getEntityData().get(AscendantEntity.DEATH_T);
        float t = e.tickCount + partial;

        // kneel and fade while a death sequence plays
        float kneel = 0.0f;
        float fade = 1.0f;
        if (deathT > 0) {
            float p = Mth.clamp((deathT + partial) / 40.0f, 0.0f, 1.0f);
            if (deathKind == 1) {
                kneel = p;
            } else {
                kneel = 1.0f;
                fade = 1.0f - Mth.clamp((deathT + partial) / 100.0f, 0.0f, 1.0f);
            }
        }

        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180.0F - e.getViewYRot(partial)));
        if (phase == 2) {
            pose.scale(1.25f, 1.25f, 1.25f);
        }
        float size = entity.getEntityData().get(AscendantEntity.SIZE) / 100.0f;
        pose.scale(size, size, size);
        pose.translate(0.0, -0.55 * kneel, 0.0);
        pose.mulPose(Axis.XP.rotationDegrees(35.0f * kneel));

        VertexConsumer vc = buffers.getBuffer(RenderType.entityTranslucentEmissive(WHITE));
        Painter p = new Painter(vc, pose.last().pose());
        float flap = (float) Math.sin(t * 0.12);

        if (phase == 1) {
            drawPhaseOne(p, t, flap, fade);
        } else {
            drawPhaseTwo(p, t, fade);
        }

        pose.popPose();
    }

    private static void drawPhaseOne(Painter p, float t, float flap, float fade) {
        // muscular body: broad chest, thick arms, strong legs
        ellipsoid(p, 0.0, 3.0, 0.0, 1.1, 2.0, 0.62, 1.0f, 0.97f, 0.9f, 0.5f * fade);
        ellipsoid(p, -1.05, 4.5, 0.0, 0.45, 0.45, 0.45, 1.0f, 0.97f, 0.9f, 0.5f * fade);
        ellipsoid(p, 1.05, 4.5, 0.0, 0.45, 0.45, 0.45, 1.0f, 0.97f, 0.9f, 0.5f * fade);
        ellipsoid(p, -1.5, 3.3, 0.0, 0.36, 1.2, 0.36, 1.0f, 0.97f, 0.9f, 0.45f * fade);
        ellipsoid(p, 1.5, 3.3, 0.0, 0.36, 1.2, 0.36, 1.0f, 0.97f, 0.9f, 0.45f * fade);
        ellipsoid(p, -0.55, 1.0, 0.0, 0.42, 1.0, 0.42, 1.0f, 0.97f, 0.9f, 0.45f * fade);
        ellipsoid(p, 0.55, 1.0, 0.0, 0.42, 1.0, 0.42, 1.0f, 0.97f, 0.9f, 0.45f * fade);
        ellipsoid(p, 0.0, 5.35, 0.0, 0.55, 0.6, 0.55, 1.0f, 1.0f, 0.95f, 0.6f * fade);

        // white eyes, with a soft glow
        for (int side = -1; side <= 1; side += 2) {
            ellipsoid(p, 0.22 * side, 5.42, -0.5, 0.13, 0.1, 0.05, 1.0f, 1.0f, 1.0f, fade);
            ellipsoid(p, 0.22 * side, 5.42, -0.5, 0.28, 0.2, 0.08, 1.0f, 1.0f, 1.0f, 0.25f * fade);
        }

        // six pairs of wings, each one a little higher and further back
        for (int k = 0; k < 6; k++) {
            double yOff = k * 0.35;
            double back = k * 0.12;
            for (int side = -1; side <= 1; side += 2) {
                wing(p, side, flap, yOff, back, 0.92f, 0.96f, 1.0f, 0.36f * fade);
            }
        }

        // halo behind the body, swinging back and forth
        double swing = 0.9 * Math.sin(t * 0.035);
        torus(p, 0.0, 6.6, 1.5, 2.0, 0.09, swing, 1.0f, 1.0f, 0.85f, 0.9f * fade);
        torus(p, 0.0, 6.6, 1.5, 2.8, 0.05, -0.7 * swing + 0.5, 0.9f, 0.95f, 1.0f, 0.6f * fade);

        // magic circle under the feet
        flatRing(p, 0.0, 0.05, 0.0, 2.6, 0.12, 1.0f, 1.0f, 0.9f, 0.7f * fade);
    }

    private static void drawPhaseTwo(Painter p, float t, float fade) {
        // a large white figure
        ellipsoid(p, 0.0, 3.0, 0.0, 1.0, 2.0, 0.6, 1.0f, 1.0f, 1.0f, 0.75f * fade);
        ellipsoid(p, 0.0, 5.35, 0.0, 0.55, 0.6, 0.55, 1.0f, 1.0f, 1.0f, 0.8f * fade);
        ellipsoid(p, -1.5, 3.3, 0.0, 0.36, 1.2, 0.36, 1.0f, 1.0f, 1.0f, 0.7f * fade);
        ellipsoid(p, 1.5, 3.3, 0.0, 0.36, 1.2, 0.36, 1.0f, 1.0f, 1.0f, 0.7f * fade);
        ellipsoid(p, -0.55, 1.0, 0.0, 0.42, 1.0, 0.42, 1.0f, 1.0f, 1.0f, 0.7f * fade);
        ellipsoid(p, 0.55, 1.0, 0.0, 0.42, 1.0, 0.42, 1.0f, 1.0f, 1.0f, 0.7f * fade);

        // glowing magic circles on both arms
        for (int side = -1; side <= 1; side += 2) {
            torus(p, 1.5 * side, 3.3, 0.1, 0.5, 0.04, t * 0.05, 1.0f, 0.9f, 0.3f, 0.9f * fade);
        }

        // large black magic circle behind, turning
        torus(p, 0.0, 4.0, 1.8, 3.6, 0.12, t * 0.02, 0.05f, 0.05f, 0.08f, 0.9f * fade);
    }

    private static void ellipsoid(Painter p, double cx, double cy, double cz, double rx, double ry, double rz,
                                  float r, float g, float b, float a) {
        for (int i = 0; i < LAT; i++) {
            double p0 = Math.PI * i / LAT;
            double p1 = Math.PI * (i + 1) / LAT;
            for (int j = 0; j < LON; j++) {
                double t0 = 2 * Math.PI * j / LON;
                double t1 = 2 * Math.PI * (j + 1) / LON;
                p.quad(ellipPoint(cx, cy, cz, rx, ry, rz, p0, t0), ellipPoint(cx, cy, cz, rx, ry, rz, p0, t1),
                        ellipPoint(cx, cy, cz, rx, ry, rz, p1, t1), ellipPoint(cx, cy, cz, rx, ry, rz, p1, t0),
                        r, g, b, a);
            }
        }
    }

    private static Vec3 ellipPoint(double cx, double cy, double cz, double rx, double ry, double rz,
                                   double phi, double theta) {
        return new Vec3(cx + rx * Math.sin(phi) * Math.cos(theta),
                cy + ry * Math.cos(phi),
                cz + rz * Math.sin(phi) * Math.sin(theta));
    }

    private static void torus(Painter p, double cx, double cy, double cz, double major, double minor,
                              double angle, float r, float g, float b, float a) {
        int seg = 28;
        int tube = 6;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        for (int i = 0; i < seg; i++) {
            double a0 = 2 * Math.PI * i / seg;
            double a1 = 2 * Math.PI * (i + 1) / seg;
            for (int j = 0; j < tube; j++) {
                double b0 = 2 * Math.PI * j / tube;
                double b1 = 2 * Math.PI * (j + 1) / tube;
                p.quad(torusPoint(cx, cy, cz, major, minor, a0, b0, cos, sin),
                        torusPoint(cx, cy, cz, major, minor, a1, b0, cos, sin),
                        torusPoint(cx, cy, cz, major, minor, a1, b1, cos, sin),
                        torusPoint(cx, cy, cz, major, minor, a0, b1, cos, sin), r, g, b, a);
            }
        }
    }

    private static Vec3 torusPoint(double cx, double cy, double cz, double major, double minor,
                                   double a, double b, double cos, double sin) {
        double ringR = major + minor * Math.cos(b);
        double x = ringR * Math.cos(a);
        double y = ringR * Math.sin(a);
        double z = minor * Math.sin(b);
        return new Vec3(cx + x * cos + z * sin, cy + y, cz - x * sin + z * cos);
    }

    /** A flat ring on the ground, for the magic circle. */
    private static void flatRing(Painter p, double cx, double cy, double cz, double radius, double width,
                                 float r, float g, float b, float a) {
        int seg = 40;
        for (int i = 0; i < seg; i++) {
            double a0 = 2 * Math.PI * i / seg;
            double a1 = 2 * Math.PI * (i + 1) / seg;
            Vec3 o0 = new Vec3(cx + Math.cos(a0) * radius, cy, cz + Math.sin(a0) * radius);
            Vec3 o1 = new Vec3(cx + Math.cos(a1) * radius, cy, cz + Math.sin(a1) * radius);
            Vec3 i0 = new Vec3(cx + Math.cos(a0) * (radius - width), cy, cz + Math.sin(a0) * (radius - width));
            Vec3 i1 = new Vec3(cx + Math.cos(a1) * (radius - width), cy, cz + Math.sin(a1) * (radius - width));
            p.quad(o0, o1, i1, i0, r, g, b, a);
        }
    }

    private static void wing(Painter p, int side, float flap, double yOff, double back,
                             float r, float g, float b, float a) {
        int span = 10;
        int width = 2;
        for (int i = 0; i < span; i++) {
            for (int j = 0; j < width; j++) {
                p.quad(wingPoint(side, flap, yOff, back, i / (double) span, j / (double) width),
                        wingPoint(side, flap, yOff, back, (i + 1) / (double) span, j / (double) width),
                        wingPoint(side, flap, yOff, back, (i + 1) / (double) span, (j + 1) / (double) width),
                        wingPoint(side, flap, yOff, back, i / (double) span, (j + 1) / (double) width),
                        r, g, b, a);
            }
        }
    }

    private static Vec3 wingPoint(int side, float flap, double yOff, double back, double u, double v) {
        double x = side * (0.9 + 3.6 * u);
        double y = 4.8 + yOff + 2.2 * Math.sin(Math.PI * 0.5 * u) + flap * 1.2 * u - 0.8 * v * u;
        double z = 0.6 + back + 1.6 * u * u + 0.25 * v;
        return new Vec3(x, y, z);
    }

    /** Writes quads into the buffer, each one both ways round so it shows from either side. */
    private static final class Painter {
        private final VertexConsumer vc;
        private final Matrix4f m;

        Painter(VertexConsumer vc, Matrix4f m) {
            this.vc = vc;
            this.m = m;
        }

        void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, float r, float g, float bl, float al) {
            float f = al * 0.6f;
            vert(a, r, g, bl, f);
            vert(b, r, g, bl, f);
            vert(c, r, g, bl, f);
            vert(d, r, g, bl, f);
            vert(a, r, g, bl, f);
            vert(d, r, g, bl, f);
            vert(c, r, g, bl, f);
            vert(b, r, g, bl, f);
        }

        private void vert(Vec3 p, float r, float g, float b, float a) {
            Vector4f v = m.transform(new Vector4f((float) p.x, (float) p.y, (float) p.z, 1.0f));
            vc.vertex(v.x(), v.y(), v.z())
                    .color(r, g, b, a)
                    .uv(0.5f, 0.5f)
                    .overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(LightTexture.FULL_BRIGHT)
                    .normal(0.0f, 1.0f, 0.0f)
                    .endVertex();
        }
    }
}

package com.ragdollphysics;

import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBiped;
import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import java.nio.FloatBuffer;
import java.util.Random;

/**
 * Ragdoll Verlet sederhana: 11 titik + constraint jarak.
 * Dirender memakai bagian-bagian ModelBiped (pemain, zombie, skeleton, dll).
 * Hanya memakai pemanggilan GL fixed-function bawaan vanilla (aman untuk wrapper renderer).
 */
public class Ragdoll {
    static final int N = 0, H = 1, P = 2, SR = 3, SL = 4, HR = 5, HL = 6, PR = 7, PL = 8, FR = 9, FL = 10;
    static final int COUNT = 11;
    static final double GRAVITY = -0.08, DRAG = 0.985, FRICTION = 0.88, MAX_SPEED = 0.9;
    static final int ITER = 6, SLEEP_AFTER = 30;

    // pasangan titik yang dijaga jaraknya (terakhir = tulang belakang, lemah/lentur)
    static final int[][] LINKS = {
            {N, H}, {N, P}, {N, SR}, {N, SL}, {SR, SL}, {SR, P}, {SL, P},
            {P, PR}, {P, PL}, {PR, PL}, {N, PR}, {N, PL},
            {SR, PR}, {SL, PL}, {SR, PL}, {SL, PR},
            {SR, HR}, {SL, HL}, {PR, FR}, {PL, FL}, {H, P}
    };

    static final FloatBuffer BUF = GLAllocation.createDirectFloatBuffer(16);
    static final Random RNG = new Random();

    final World world;
    final ModelBiped model;
    final ResourceLocation texture;

    final double[] x = new double[COUNT], y = new double[COUNT], z = new double[COUNT];
    final double[] px = new double[COUNT], py = new double[COUNT], pz = new double[COUNT];
    final double[] ox = new double[COUNT], oy = new double[COUNT], oz = new double[COUNT];
    final double[] ax = new double[COUNT], ay = new double[COUNT], az = new double[COUNT];
    final double[] radius = {0.14, 0.22, 0.14, 0.10, 0.10, 0.10, 0.10, 0.12, 0.12, 0.12, 0.12};
    final double[] rest = new double[LINKS.length];
    final float[] saved = new float[9];

    int age, sleepTicks;
    boolean asleep;

    static ModelBox box(ModelRenderer r) {
        return (r == null || r.cubeList.isEmpty()) ? null : r.cubeList.get(0);
    }

    static Ragdoll create(EntityLivingBase e, ModelBiped m, ResourceLocation tex) {
        ModelBox body = box(m.bipedBody), head = box(m.bipedHead);
        ModelBox ra = box(m.bipedRightArm), la = box(m.bipedLeftArm);
        ModelBox rl = box(m.bipedRightLeg), ll = box(m.bipedLeftLeg);
        if (body == null || head == null || ra == null || la == null || rl == null || ll == null) return null;
        return new Ragdoll(e, m, tex, body, head, ra, la, rl, ll);
    }

    private static float h(ModelBox b) {
        return (b.posY2 - b.posY1) / 16f;
    }

    private static double off(ModelRenderer part, ModelBox b) {
        return Math.abs(part.rotationPointX + (b.posX1 + b.posX2) / 2f) / 16.0;
    }

    private void set(int i, double X, double Y, double Z) {
        x[i] = X;
        y[i] = Y;
        z[i] = Z;
    }

    private Ragdoll(EntityLivingBase e, ModelBiped m, ResourceLocation tex,
                    ModelBox body, ModelBox head, ModelBox ra, ModelBox la, ModelBox rl, ModelBox ll) {
        this.world = e.world;
        this.model = m;
        this.texture = tex;

        double legR = h(rl), legL = h(ll), armR = h(ra), armL = h(la);
        double hip = Math.max(legR, legL);
        double bodyLen = h(body), headLen = h(head);
        double armOffR = off(m.bipedRightArm, ra), armOffL = off(m.bipedLeftArm, la);
        double legOffR = off(m.bipedRightLeg, rl), legOffL = off(m.bipedLeftLeg, ll);

        double yaw = Math.toRadians(e.renderYawOffset);
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double rx = -fz, rz = fx; // vektor "kanan" entity

        double bx = e.posX, by = e.posY, bz = e.posZ;
        set(P, bx, by + hip, bz);
        set(N, bx, by + hip + bodyLen, bz);
        set(H, x[N], y[N] + headLen, z[N]);
        set(SR, x[N] + rx * armOffR, y[N], z[N] + rz * armOffR);
        set(SL, x[N] - rx * armOffL, y[N], z[N] - rz * armOffL);
        set(HR, x[SR], y[SR] - armR, z[SR]);
        set(HL, x[SL], y[SL] - armL, z[SL]);
        set(PR, x[P] + rx * legOffR, y[P], z[P] + rz * legOffR);
        set(PL, x[P] - rx * legOffL, y[P], z[P] - rz * legOffL);
        set(FR, x[PR], y[PR] - legR, z[PR]);
        set(FL, x[PL], y[PL] - legL, z[PL]);

        for (int k = 0; k < LINKS.length; k++) {
            int a = LINKS[k][0], b = LINKS[k][1];
            double dx = x[b] - x[a], dy = y[b] - y[a], dz = z[b] - z[a];
            rest[k] = Math.sqrt(dx * dx + dy * dy + dz * dz);
        }

        // kecepatan awal = gerak entity + dorongan acak supaya roboh
        double ang = RNG.nextDouble() * Math.PI * 2.0;
        double ix = Math.cos(ang), iz = Math.sin(ang);
        for (int i = 0; i < COUNT; i++) {
            double vx = e.motionX + (RNG.nextDouble() - 0.5) * 0.02;
            double vy = e.motionY + (RNG.nextDouble() - 0.5) * 0.02;
            double vz = e.motionZ + (RNG.nextDouble() - 0.5) * 0.02;
            if (i <= H || i == SR || i == SL || i == HR || i == HL) {
                vx += ix * 0.04;
                vz += iz * 0.04;
            }
            px[i] = x[i] - vx;
            py[i] = y[i] - vy;
            pz[i] = z[i] - vz;
            ox[i] = x[i];
            oy[i] = y[i];
            oz[i] = z[i];
        }
    }

    private static double clamp(double v) {
        return v > MAX_SPEED ? MAX_SPEED : (v < -MAX_SPEED ? -MAX_SPEED : v);
    }

    void tick() {
        age++;
        for (int i = 0; i < COUNT; i++) {
            ox[i] = x[i];
            oy[i] = y[i];
            oz[i] = z[i];
        }
        if (asleep) return;

        for (int i = 0; i < COUNT; i++) {
            boolean wet = world.getBlockState(new BlockPos(x[i], y[i], z[i])).getMaterial().isLiquid();
            double d = wet ? 0.90 : DRAG;
            double vx = clamp((x[i] - px[i]) * d);
            double vy = clamp((y[i] - py[i]) * d);
            double vz = clamp((z[i] - pz[i]) * d);
            px[i] = x[i];
            py[i] = y[i];
            pz[i] = z[i];
            x[i] += vx;
            y[i] += vy + (wet ? GRAVITY * 0.15 : GRAVITY);
            z[i] += vz;
        }

        for (int it = 0; it < ITER; it++) {
            for (int k = 0; k < LINKS.length; k++) {
                int a = LINKS[k][0], b = LINKS[k][1];
                double dx = x[b] - x[a], dy = y[b] - y[a], dz = z[b] - z[a];
                double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < 1.0E-9) continue;
                double stiff = (k == LINKS.length - 1) ? 0.08 : 1.0;
                double f = (d - rest[k]) / d * 0.5 * stiff;
                x[a] += dx * f;
                y[a] += dy * f;
                z[a] += dz * f;
                x[b] -= dx * f;
                y[b] -= dy * f;
                z[b] -= dz * f;
            }
            for (int i = 0; i < COUNT; i++) collide(i);
        }

        double moved = 0;
        for (int i = 0; i < COUNT; i++) {
            moved += Math.abs(x[i] - px[i]) + Math.abs(y[i] - py[i]) + Math.abs(z[i] - pz[i]);
        }
        if (moved < 0.02) {
            if (++sleepTicks >= SLEEP_AFTER) asleep = true;
        } else {
            sleepTicks = 0;
        }
    }

    private void collide(int i) {
        double r = radius[i];
        int x0 = MathHelper.floor(x[i] - r), x1 = MathHelper.floor(x[i] + r);
        int y0 = MathHelper.floor(y[i] - r), y1 = MathHelper.floor(y[i] + r);
        int z0 = MathHelper.floor(z[i] - r), z1 = MathHelper.floor(z[i] + r);
        for (int bx = x0; bx <= x1; bx++) {
            for (int by = y0; by <= y1; by++) {
                for (int bz = z0; bz <= z1; bz++) {
                    BlockPos bp = new BlockPos(bx, by, bz);
                    if (!world.isBlockLoaded(bp)) continue;
                    IBlockState s = world.getBlockState(bp);
                    AxisAlignedBB bb = s.getCollisionBoundingBox(world, bp);
                    if (bb == null) continue;
                    bb = bb.offset(bp).grow(r);
                    if (x[i] <= bb.minX || x[i] >= bb.maxX || y[i] <= bb.minY || y[i] >= bb.maxY
                            || z[i] <= bb.minZ || z[i] >= bb.maxZ) continue;

                    double dx1 = x[i] - bb.minX, dx2 = bb.maxX - x[i];
                    double dy1 = y[i] - bb.minY, dy2 = bb.maxY - y[i];
                    double dz1 = z[i] - bb.minZ, dz2 = bb.maxZ - z[i];
                    double m = Math.min(Math.min(Math.min(dx1, dx2), Math.min(dy1, dy2)), Math.min(dz1, dz2));

                    if (m == dy2) {
                        y[i] = bb.maxY;
                        py[i] = y[i];
                        px[i] = x[i] - (x[i] - px[i]) * FRICTION;
                        pz[i] = z[i] - (z[i] - pz[i]) * FRICTION;
                    } else if (m == dy1) {
                        y[i] = bb.minY;
                        py[i] = y[i];
                    } else if (m == dx1) {
                        x[i] = bb.minX;
                        px[i] = x[i];
                    } else if (m == dx2) {
                        x[i] = bb.maxX;
                        px[i] = x[i];
                    } else if (m == dz1) {
                        z[i] = bb.minZ;
                        pz[i] = z[i];
                    } else {
                        z[i] = bb.maxZ;
                        pz[i] = z[i];
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- render

    void render(Minecraft mc, float pt, double camX, double camY, double camZ) {
        for (int i = 0; i < COUNT; i++) {
            ax[i] = ox[i] + (x[i] - ox[i]) * pt;
            ay[i] = oy[i] + (y[i] - oy[i]) * pt;
            az[i] = oz[i] + (z[i] - oz[i]) * pt;
        }
        int l = mc.world.getCombinedLight(new BlockPos(ax[P], ay[P] + 0.3, az[P]), 0);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, (float) (l & 65535), (float) (l >> 16));
        GlStateManager.color(1f, 1f, 1f, 1f);
        mc.getTextureManager().bindTexture(texture);

        double tx = ax[SL] - ax[SR], ty = ay[SL] - ay[SR], tz = az[SL] - az[SR];

        ModelRenderer bodyW = null, raW = null, laW = null, rlW = null, llW = null;
        if (model instanceof ModelPlayer) {
            ModelPlayer p = (ModelPlayer) model;
            bodyW = p.bipedBodyWear;
            raW = p.bipedRightArmwear;
            laW = p.bipedLeftArmwear;
            rlW = p.bipedRightLegwear;
            llW = p.bipedLeftLegwear;
        }

        draw(camX, camY, camZ, N, ax[P] - ax[N], ay[P] - ay[N], az[P] - az[N], tx, ty, tz, false, model.bipedBody, bodyW);
        draw(camX, camY, camZ, N, ax[N] - ax[H], ay[N] - ay[H], az[N] - az[H], tx, ty, tz, true, model.bipedHead, model.bipedHeadwear);
        draw(camX, camY, camZ, SR, ax[HR] - ax[SR], ay[HR] - ay[SR], az[HR] - az[SR], tx, ty, tz, false, model.bipedRightArm, raW);
        draw(camX, camY, camZ, SL, ax[HL] - ax[SL], ay[HL] - ay[SL], az[HL] - az[SL], tx, ty, tz, false, model.bipedLeftArm, laW);
        draw(camX, camY, camZ, PR, ax[FR] - ax[PR], ay[FR] - ay[PR], az[FR] - az[PR], tx, ty, tz, false, model.bipedRightLeg, rlW);
        draw(camX, camY, camZ, PL, ax[FL] - ax[PL], ay[FL] - ay[PL], az[FL] - az[PL], tx, ty, tz, false, model.bipedLeftLeg, llW);
    }

    private void draw(double camX, double camY, double camZ, int origin,
                      double yx, double yy, double yz, double tx, double ty, double tz,
                      boolean head, ModelRenderer main, ModelRenderer extra) {
        double len = Math.sqrt(yx * yx + yy * yy + yz * yz);
        if (len < 1.0E-6 || main == null || main.cubeList.isEmpty()) return;
        yx /= len;
        yy /= len;
        yz /= len;

        double dot = tx * yx + ty * yy + tz * yz;
        double xx = tx - yx * dot, xy = ty - yy * dot, xz = tz - yz * dot;
        double xl = Math.sqrt(xx * xx + xy * xy + xz * xz);
        if (xl < 1.0E-4) {
            double rx = 0, ry = 0, rz = 0;
            if (Math.abs(yy) < 0.9) ry = 1; else rx = 1;
            dot = rx * yx + ry * yy + rz * yz;
            xx = rx - yx * dot;
            xy = ry - yy * dot;
            xz = rz - yz * dot;
            xl = Math.sqrt(xx * xx + xy * xy + xz * xz);
        }
        xx /= xl;
        xy /= xl;
        xz /= xl;
        double zx = xy * yz - xz * yy, zy = xz * yx - xx * yz, zz = xx * yy - xy * yx;

        BUF.clear();
        BUF.put((float) xx).put((float) xy).put((float) xz).put(0f);
        BUF.put((float) yx).put((float) yy).put((float) yz).put(0f);
        BUF.put((float) zx).put((float) zy).put((float) zz).put(0f);
        BUF.put((float) (ax[origin] - camX)).put((float) (ay[origin] - camY)).put((float) (az[origin] - camZ)).put(1f);
        BUF.flip();

        ModelBox b = main.cubeList.get(0);
        float shiftX = -((b.posX1 + b.posX2) / 2f) / 16f;
        float shiftY = head ? 0f : -b.posY1 / 16f;

        GlStateManager.pushMatrix();
        GlStateManager.multMatrix(BUF);
        GlStateManager.translate(shiftX, shiftY, 0f);
        renderZeroed(main);
        if (extra != null) renderZeroed(extra);
        GlStateManager.popMatrix();
    }

    private void renderZeroed(ModelRenderer r) {
        saved[0] = r.rotationPointX; saved[1] = r.rotationPointY; saved[2] = r.rotationPointZ;
        saved[3] = r.rotateAngleX;   saved[4] = r.rotateAngleY;   saved[5] = r.rotateAngleZ;
        saved[6] = r.offsetX;        saved[7] = r.offsetY;        saved[8] = r.offsetZ;
        r.rotationPointX = r.rotationPointY = r.rotationPointZ = 0f;
        r.rotateAngleX = r.rotateAngleY = r.rotateAngleZ = 0f;
        r.offsetX = r.offsetY = r.offsetZ = 0f;
        r.render(0.0625f);
        r.rotationPointX = saved[0]; r.rotationPointY = saved[1]; r.rotationPointZ = saved[2];
        r.rotateAngleX = saved[3];   r.rotateAngleY = saved[4];   r.rotateAngleZ = saved[5];
        r.offsetX = saved[6];        r.offsetY = saved[7];        r.offsetZ = saved[8];
    }
}

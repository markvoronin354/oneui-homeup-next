package dev.stormovar.homeupnext.gravitation;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Small 2D physics world: round bodies that fall with a gravity vector, bounce off the
 * walls of a box and off each other, and spin from friction at contacts. Stands in for
 * UIDynamicAnimator + UIGravityBehavior + UICollisionBehavior + UIFieldBehavior that the
 * iOS tweak used. Pure Java so the settings preview and the launcher hook share it.
 * Units are pixels and seconds; callers scale constants by display density.
 */
public final class Physics {

    public static final class Body {
        /** Rest position (centre) in world coordinates. */
        public final float homeX, homeY;
        public float x, y, vx, vy;
        /** Rotation in radians and angular velocity in rad/s. */
        public float angle, w;
        public final float r, invMass, invInertia;
        public final Object tag;

        Body(Object tag, float cx, float cy, float r) {
            this.tag = tag;
            homeX = x = cx;
            homeY = y = cy;
            this.r = r;
            float m = r * r;
            invMass = 1f / m;
            invInertia = 1f / (0.5f * m * r * r);
        }

        public float dx() { return x - homeX; }
        public float dy() { return y - homeY; }
        public float degrees() { return (float) Math.toDegrees(angle); }
    }

    public final List<Body> bodies = new ArrayList<>();
    public float width, height;

    /** Gravity acceleration in px/s^2, screen axes (y down). */
    public float gx, gy;
    public float restitution = 0.35f;
    public float friction = 0.4f;
    public float rotation = 1f;           // 0 = no spin, 1 = full

    public boolean fingerDown;
    public float fingerX, fingerY;
    public float fingerAccel = 6000f;    // px/s^2 at and beyond fingerRadius
    public float fingerRadius = 200f;

    /** Bounces slower than this (px/s) don't rebound, which stops resting icons jittering. */
    public float restSpeed = 40f;

    private static final float STEP = 1f / 240f;
    private static final int ITERATIONS = 4;
    private float carry;

    public Physics(float width, float height) {
        this.width = width;
        this.height = height;
    }

    public Body add(Object tag, float cx, float cy, float r) {
        Body b = new Body(tag, cx, cy, r);
        bodies.add(b);
        return b;
    }

    /** Gives every body a small random shove, like the jolt of the shake that freed them. */
    public void kick(float speed, long seed) {
        Random rnd = new Random(seed);
        for (Body b : bodies) {
            b.vx += (rnd.nextFloat() * 2 - 1) * speed;
            b.vy += (rnd.nextFloat() * 2 - 1) * speed - speed * 0.3f;
            b.w += (rnd.nextFloat() * 2 - 1) * 4f * rotation;
        }
    }

    /** Advances the world by dt seconds (clamped, so a stalled frame doesn't explode it). */
    public void advance(float dt) {
        if (dt > 1f / 20f) dt = 1f / 20f;
        carry += dt;
        int n = 0;
        while (carry >= STEP && n < 24) {
            step(STEP);
            carry -= STEP;
            n++;
        }
        if (n == 24) carry = 0;
    }

    private void step(float dt) {
        float linDamp = 1f - 0.15f * dt;
        float angDamp = 1f - 1.2f * dt;
        for (Body b : bodies) {
            float ax = gx, ay = gy;
            if (fingerDown) {
                float ddx = fingerX - b.x, ddy = fingerY - b.y;
                float d = (float) Math.sqrt(ddx * ddx + ddy * ddy);
                if (d > 1f) {
                    float s = fingerAccel * Math.min(1f, d / fingerRadius) / d;
                    ax += ddx * s;
                    ay += ddy * s;
                }
                // a bit of drag near the finger so icons gather instead of orbiting forever
                float drag = 1f - 2.5f * dt;
                b.vx *= drag;
                b.vy *= drag;
            }
            b.vx = (b.vx + ax * dt) * linDamp;
            b.vy = (b.vy + ay * dt) * linDamp;
            b.w *= angDamp;
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            b.angle += b.w * dt * rotation;
        }
        for (int it = 0; it < ITERATIONS; it++) {
            int size = bodies.size();
            for (int i = 0; i < size; i++) {
                Body a = bodies.get(i);
                for (int j = i + 1; j < size; j++) collide(a, bodies.get(j));
                walls(a);
            }
        }
    }

    private void collide(Body a, Body b) {
        float nx = b.x - a.x, ny = b.y - a.y;
        float rr = a.r + b.r;
        float d2 = nx * nx + ny * ny;
        if (d2 >= rr * rr) return;
        float d = (float) Math.sqrt(d2);
        if (d < 1e-3f) { nx = 1; ny = 0; d = 1e-3f; } else { nx /= d; ny /= d; }
        float pen = rr - d;
        float im = a.invMass + b.invMass;
        float corr = pen * 0.8f / im;
        a.x -= nx * corr * a.invMass;
        a.y -= ny * corr * a.invMass;
        b.x += nx * corr * b.invMass;
        b.y += ny * corr * b.invMass;

        // contact offsets from each centre
        float rax = nx * a.r, ray = ny * a.r;
        float rbx = -nx * b.r, rby = -ny * b.r;
        // velocity at contact: v + w x r = (vx - w*ry, vy + w*rx)
        float rvx = (b.vx - b.w * rby) - (a.vx - a.w * ray);
        float rvy = (b.vy + b.w * rbx) - (a.vy + a.w * rax);
        float vn = rvx * nx + rvy * ny;
        if (vn >= 0) return;
        float e = -vn < restSpeed ? 0f : restitution;
        float jn = -(1 + e) * vn / im;
        a.vx -= jn * nx * a.invMass; a.vy -= jn * ny * a.invMass;
        b.vx += jn * nx * b.invMass; b.vy += jn * ny * b.invMass;

        float tx = rvx - vn * nx, ty = rvy - vn * ny;
        float tl = (float) Math.sqrt(tx * tx + ty * ty);
        if (tl < 1e-4f || friction <= 0) return;
        tx /= tl; ty /= tl;
        float raT = rax * ty - ray * tx, rbT = rbx * ty - rby * tx;
        float k = im + raT * raT * a.invInertia + rbT * rbT * b.invInertia;
        float jt = -tl / k;
        float max = friction * jn;
        if (jt < -max) jt = -max;
        float px = jt * tx, py = jt * ty;
        a.vx -= px * a.invMass; a.vy -= py * a.invMass;
        a.w -= (rax * py - ray * px) * a.invInertia;
        b.vx += px * b.invMass; b.vy += py * b.invMass;
        b.w += (rbx * py - rby * px) * b.invInertia;
    }

    private void walls(Body b) {
        if (b.x - b.r < 0) wall(b, 1, 0, b.r - b.x);
        if (b.x + b.r > width) wall(b, -1, 0, b.x + b.r - width);
        if (b.y - b.r < 0) wall(b, 0, 1, b.r - b.y);
        if (b.y + b.r > height) wall(b, 0, -1, b.y + b.r - height);
    }

    /** Wall with inward normal (nx, ny); the body overlaps it by pen. */
    private void wall(Body b, float nx, float ny, float pen) {
        b.x += nx * pen;
        b.y += ny * pen;
        float rx = -nx * b.r, ry = -ny * b.r;
        float cvx = b.vx - b.w * ry, cvy = b.vy + b.w * rx;
        float vn = cvx * nx + cvy * ny;
        if (vn >= 0) return;
        float e = -vn < restSpeed ? 0f : restitution;
        float jn = -(1 + e) * vn / b.invMass;
        b.vx += jn * nx * b.invMass;
        b.vy += jn * ny * b.invMass;

        float tx = cvx - vn * nx, ty = cvy - vn * ny;
        float tl = (float) Math.sqrt(tx * tx + ty * ty);
        if (tl < 1e-4f || friction <= 0) return;
        tx /= tl; ty /= tl;
        float rT = rx * ty - ry * tx;
        float k = b.invMass + rT * rT * b.invInertia;
        float jt = -tl / k;
        float max = friction * jn;
        if (jt < -max) jt = -max;
        float px = jt * tx, py = jt * ty;
        b.vx += px * b.invMass; b.vy += py * b.invMass;
        b.w += (rx * py - ry * px) * b.invInertia;
    }

    /** Converts a gravity sensor reading (device axes, m/s^2) to screen-axis gravity for the display rotation. */
    public static float[] screenGravity(float sx, float sy, int rotation) {
        // Sensor reads the reaction to gravity: upright phone gives y = +9.81, and things fall down the screen.
        float x = -sx, y = sy;
        switch (rotation) {
            case 1: return new float[]{-y, x};   // ROTATION_90
            case 2: return new float[]{-x, -y};  // ROTATION_180
            case 3: return new float[]{y, -x};   // ROTATION_270
            default: return new float[]{x, y};
        }
    }
}

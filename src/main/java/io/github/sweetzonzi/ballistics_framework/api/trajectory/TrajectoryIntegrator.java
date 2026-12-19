package io.github.sweetzonzi.ballistics_framework.api.trajectory;

import net.minecraft.world.phys.Vec3;

/** 单次模拟的起点、时间尺度与力学模型由调用方绑定。反解只消费到穿过目标的那一步。 */
@FunctionalInterface
interface TrajectoryIntegrator {
    void run(double vx, double vy, double vz, Step consumer);

    @FunctionalInterface
    interface Step {
        /** 返回 true 即结束。位置为世界坐标，速度与时间沿用各模型自己的单位。 */
        boolean accept(int index, double x, double y, double z, double vx, double vy, double vz);
    }

    static void minecraft(Vec3 start, double vx, double vy, double vz, float dragH, float dragV,
                          float gravity, int maxTicks, Step out) {
        double x = start.x, y = start.y, z = start.z;
        for (int i = 1; i <= maxTicks; i++) {
            vx *= dragH;
            vy = (vy + gravity) * dragV;
            vz *= dragH;
            x += vx;
            y += vy;
            z += vz;
            if (out.accept(i, x, y, z, vx, vy, vz)) return;
            if (gravity == 0 && (dragH != 1 || dragV != 1)
                    && vx * vx + vy * vy + vz * vz < 1e-16) return;
        }
    }

    static void realistic(Vec3 start, double vx, double vy, double vz, BallisticConfig cfg,
                          DensityFunction density, ThrustProfile thrust, Step out) {
        if (thrust.isActive() && vx * vx + vy * vy + vz * vz > 1e-20) {
            powered(start, vx, vy, vz, cfg, density, thrust, out);
            return;
        }
        double x = start.x, y = start.y, z = start.z;
        float dt = cfg.timeStep();
        boolean drag = cfg.dragCoefficient() != 0 && cfg.crossSectionArea() != 0;
        float factor = .5f * cfg.dragCoefficient() * cfg.crossSectionArea() / cfg.mass();
        float gravityStep = cfg.gravity() * dt;
        for (int i = 1; i <= cfg.maxSteps(); i++) {
            if (drag) {
                float speed = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
                if (cfg.gravity() == 0) {
                    if (speed < 1e-10f) {
                        out.accept(i, x, y, z, vx, vy, vz);
                        return;
                    }
                    // 保持无重力分支的浮点乘法顺序。
                    float rho = density.getDensity(x, y, z);
                    float k = .5f * rho * cfg.dragCoefficient() * cfg.crossSectionArea() * speed / cfg.mass();
                    vx -= vx * k * dt;
                    vy -= vy * k * dt;
                    vz -= vz * k * dt;
                } else if (speed > 1e-10f) {
                    float k = factor * density.getDensity(x, y, z) * speed * dt;
                    vx -= vx * k;
                    vy -= vy * k;
                    vz -= vz * k;
                }
            }
            vy -= gravityStep;
            x += vx * dt;
            y += vy * dt;
            z += vz * dt;
            if (out.accept(i, x, y, z, vx, vy, vz)) return;
        }
    }

    /** 无重力时沿初速度的一维推进。有重力时在初始世界速度的竖直平面内推进。 */
    private static void powered(Vec3 start, double vx, double vy, double vz, BallisticConfig cfg,
                                DensityFunction density, ThrustProfile thrust, Step out) {
        float dt = cfg.timeStep();
        if (cfg.gravity() == 0) {
            boolean drag = cfg.dragCoefficient() != 0 && cfg.crossSectionArea() != 0;
            double speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
            double nx = vx / speed, ny = vy / speed, nz = vz / speed;
            double x = start.x, y = start.y, z = start.z;
            for (int i = 1; i <= cfg.maxSteps(); i++) {
                double t = (i - 1) * (double) dt;
                float force = thrust.forceAt(t);
                if (drag) {
                    float mass = thrust.massAt(t, cfg.mass());
                    float k = .5f * cfg.dragCoefficient() * cfg.crossSectionArea() / mass;
                    double a = -k * density.getDensity(x, y, z) * speed * speed;
                    if (force > 0) a += force / mass;
                    speed = Math.max(0, speed + a * dt);
                } else if (force > 0) {
                    speed += force / thrust.massAt(t, cfg.mass()) * dt;
                }
                double distance = speed * dt;
                x += nx * distance;
                y += ny * distance;
                z += nz * distance;
                if (out.accept(i, x, y, z, nx * speed, ny * speed, nz * speed)) return;
            }
            return;
        }
        double u = Math.hypot(vx, vz), w = vy;
        double nx = u > 1e-12 ? vx / u : 1, nz = u > 1e-12 ? vz / u : 0;
        double along = 0, height = start.y;
        for (int i = 1; i <= cfg.maxSteps(); i++) {
            double t = (i - 1) * (double) dt;
            float mass = thrust.massAt(t, cfg.mass());
            float factor = .5f * cfg.dragCoefficient() * cfg.crossSectionArea() / mass;
            double magnitude = Math.sqrt(u * u + w * w);
            if (magnitude > 1e-10 && factor != 0) {
                double k = factor * density.getDensity(
                        start.x + nx * along, height, start.z + nz * along) * magnitude;
                u -= u * k * dt;
                w -= w * k * dt;
            }
            float force = thrust.forceAt(t);
            if (force > 0 && magnitude > 1e-10) {
                double boost = (force / mass * dt) / magnitude;
                u += u * boost;
                w += w * boost;
            }
            w -= cfg.gravity() * dt;
            along += u * dt;
            height += w * dt;
            if (out.accept(i, start.x + nx * along, height, start.z + nz * along,
                    nx * u, w, nz * u)) return;
        }
    }
}

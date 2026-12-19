package io.github.sweetzonzi.ballistics_framework.api.trajectory;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 二次阻力拟真解算器——基于牛顿力学 + 标准空气阻力方程，半隐式欧拉法积分。
 * <p>
 * 物理模型：
 * <pre>{@code
 * 每步 Δt:
 *   v_mag = |v|
 *   a_drag = -0.5 · ρ(pos) · Cd · A · v_mag · v / m
 *   v_new = v + (g + a_drag) · Δt          // 半隐式欧拉
 *   p_new = p + v_new · Δt
 * }</pre>
 * <p>
 * <strong>所有单位均为国际单位制（SI）</strong>：
 * 速度 m/s，位置 m，质量 kg，加速度 m/s²，时间 s。
 * 与 {@link io.github.sweetzonzi.ballistics_framework.api.BFDamageContext#hitVelocity} 单位一致，无需换算。
 * <p>
 * 正解和反解使用相同的逐步推进，匀速直线反解直接计算到达时刻。
 * <p>
 * 可选发动机推力（{@link ThrustProfile}）：一条剖面由若干推力段组成，段内推力沿速度方向、
 * 大小恒定，段间空隙滑行；段质量按“段内匀速烧掉”计入 {@code m(t)}，推力加速度随质量下降上升。
 * 带推力时沿直线或在竖直平面内推进，提前量首轮按各段平均速度增量估算时间。
 * <p>
 * 所有方法均为 {@code static} 且无内部状态，线程安全。
 */
public final class RealisticTrajectory {

    private RealisticTrajectory() {}

    /** 判定是否无阻力（Cd=0 或 A=0） */
    private static boolean isNoDrag(BallisticConfig config) {
        return config.dragCoefficient() == 0f || config.crossSectionArea() == 0f;
    }

    // ======================== 正解（前向模拟）=======================

    /**
     * 半隐式欧拉法弹道前向模拟。
     * <p>
     * 阻力项：F_drag = ½ · ρ(pos) · Cd · A · |v| · v / m。
     * 计算阻力时通过 density.getDensity(x, y, z) 获取当前位置的空气密度。
     * <p>
     * 退化路径自动选择：
     * <ul>
     *   <li>g=0 且无阻力 → 匀速直线运动</li>
     *   <li>g=0 且有阻力 → 直线减速运动</li>
     *   <li>g≠0 且无阻力 → 纯抛物线</li>
     *   <li>否则 → 完整半隐式欧拉积分</li>
     * </ul>
     *
     * @param start    发射位置（世界坐标，m）
     * @param velocity 初速度矢量（m/s）
     * @param config   弹丸参数（Cd, m, A, g, Δt, maxSteps）
     * @param density  空气密度函数（逐位置查询）
     * @return 轨迹采样点列表
     */
    public static TrajectoryResult forwardSolve(
            Vec3 start, Vec3 velocity,
            BallisticConfig config, DensityFunction density
    ) {
        return forwardSolve(start, velocity, config, density, ThrustProfile.NONE);
    }

    /**
     * 带可选发动机推力的前向模拟。
     * <p>
     * 推力沿速度方向：每个推力步取 {@code forceAt(步初时刻)}，除以该步的
     * {@code massAt(步初时刻, config.mass())}，因此段内质量下降时加速度上升、段间空隙滑行。
     * 推力段表非空时按每步开始时的剩余质量推进。
     * <p>
     * 初速为零时推力方向 {@code v̂} 无定义，本模型在静止点的极限 {@code a_T·v̂} 为 0，
     * 因此按无推力处理（走既有退化路径）。
     *
     * @param start    发射位置（世界坐标，m）
     * @param velocity 初速度矢量（m/s）
     * @param config   弹丸参数（Cd, m, A, g, Δt, maxSteps）
     * @param density  空气密度函数（逐位置查询）
     * @param thrust   推力剖面，{@link ThrustProfile#NONE} 表示无推力
     * @return 轨迹采样点列表
     */
    public static TrajectoryResult forwardSolve(
            Vec3 start, Vec3 velocity,
            BallisticConfig config, DensityFunction density, ThrustProfile thrust
    ) {
        return TrajectoryResult.collect(start, velocity, config.timeStep(), config.maxSteps(), 1,
                integrator(start, config, density, thrust));
    }

    private static TrajectoryIntegrator integrator(Vec3 start, BallisticConfig config,
                                                   DensityFunction density, ThrustProfile thrust) {
        return (vx, vy, vz, out) -> TrajectoryIntegrator.realistic(
                start, vx, vy, vz, config, density, thrust, out);
    }

    private static FiringSolver solver(Vec3 start, float speed, Vec3 shooter, BallisticConfig config,
                                       DensityFunction density, ThrustProfile thrust) {
        return new FiringSolver(start, speed, shooter, config.timeStep(), config.maxSteps(), 1,
                config.gravity(), true, thrust.isActive(),
                !thrust.isActive() && isNoDrag(config),
                integrator(start, config, density, thrust));
    }

    /**
     * 固定世界点反解。出膛速率与平台速度均为 m/s，角度容差为正弧度。
     * 只返回模拟时限内可达的解，按平射、高抛排列，无解返回空列表。
     */
    public static List<FiringSolution> solveFiringAngle(
            Vec3 start, Vec3 target, float speed,
            Vec3 shooterVelocity,
            BallisticConfig config, DensityFunction density,
            float angleEpsilon
    ) {
        return solveFiringAngle(start, target, speed, shooterVelocity, config, density, angleEpsilon, ThrustProfile.NONE);
    }

    /** 同固定点反解，推力剖面从本次发射起计时，点火和质量与正解共用同一积分器。 */
    public static List<FiringSolution> solveFiringAngle(
            Vec3 start, Vec3 target, float speed,
            Vec3 shooterVelocity,
            BallisticConfig config, DensityFunction density,
            float angleEpsilon, ThrustProfile thrust
    ) {
        return solver(start, speed, shooterVelocity, config, density, thrust).solve(target, angleEpsilon);
    }

    /**
     * 世界坐标下的动目标反解。速度单位 m/s，加速度 m/s²，收敛阈值为预测点偏差（米）。
     * 返回第一条弧。模拟时限内无解或迭代未收敛时返回 null。
     */
    public static FiringSolution solveWithLead(
            Vec3 start,
            Vec3 targetPosition, Vec3 targetVelocity, Vec3 targetAcceleration,
            float speed, Vec3 shooterVelocity,
            BallisticConfig config, DensityFunction density,
            int maxIterations, float convergeEpsilon
    ) {
        return solveWithLead(start, targetPosition, targetVelocity, targetAcceleration, speed, shooterVelocity,
                config, density, maxIterations, convergeEpsilon, ThrustProfile.NONE);
    }

    /** 带分段推力的动目标反解。未收敛或不可达时返回 null。 */
    public static FiringSolution solveWithLead(
            Vec3 start,
            Vec3 targetPosition, Vec3 targetVelocity, Vec3 targetAcceleration,
            float speed, Vec3 shooterVelocity,
            BallisticConfig config, DensityFunction density,
            int maxIterations, float convergeEpsilon, ThrustProfile thrust
    ) {
        float estimateSpeed = thrust.isActive() ? speed + estimateSpeedBoost(thrust, config.mass()) : speed;
        return solver(start, speed, shooterVelocity, config, density, thrust)
                .lead(targetPosition, targetVelocity, targetAcceleration, estimateSpeed, maxIterations, convergeEpsilon);
    }

    /**
     * 首轮粗估用的速率增量——按段累加，每段贡献“该段速度增量的一半”。
     * <p>
     * 段质量为 0 时段内质量不变，速度增量是 {@code a_T·duration}，一半即
     * {@code (0.5f · forceN / m_i) · durationSeconds}，与单窗口形态逐位一致。
     * 段质量非 0 时速度增量是 {@code ve·ln(m_i/m_f)}，其时间平均为
     * {@code ve·[1 + r·ln r/(1−r)]}（{@code r = m_f/m_i}，{@code r → 1} 时退化为前者的一半）。
     * 逐段判档而不是对整表判一次：一段有质量、一段没有是合法剖面，按整表判会让零质量段
     * 走进质量式，得到 {@code 0/0}。{@code r} 舍入到 0 或 1 的退化配置（段质量小于基础质量的
     * {@code 2⁻²⁴}、基础质量为 0）同样走零质量式：它是同一个极限。
     *
     * @param thrust   推力剖面，段表非空
     * @param baseMass 弹体基础质量（kg）
     * @return 各段速率增量之和（m/s）
     */
    private static float estimateSpeedBoost(ThrustProfile thrust, float baseMass) {
        List<ThrustProfile.Segment> segments = thrust.segments();
        // ignitionMasses[i] = 第 i 段点火时的质量 = 基础质量 + 本段及之后各段尚未烧掉的质量
        float[] ignitionMasses = new float[segments.size()];
        float running = baseMass;
        for (int i = segments.size() - 1; i >= 0; i--) {
            running += segments.get(i).massKg();
            ignitionMasses[i] = running;
        }

        float boost = 0f;
        for (int i = 0; i < segments.size(); i++) {
            ThrustProfile.Segment segment = segments.get(i);
            float ignitionMass = ignitionMasses[i];
            float duration = segment.durationSeconds();
            float massKg = segment.massKg();
            // 段质量为 0 时质量不变；ratio 落到 0 或 1（段质量小到舍入成 1、或基础质量为 0）
            // 时闭式解是 0/0，按零质量式的极限取
            float ratio = massKg > 0f ? (ignitionMass - massKg) / ignitionMass : 1f;
            if (ratio >= 1f || ratio <= 0f) {
                boost += (0.5f * (segment.forceN() / ignitionMass)) * duration;
            } else {
                float ve = segment.forceN() * duration / massKg;
                boost += ve * (1f + ratio * (float) Math.log(ratio) / (1f - ratio));
            }
        }
        return boost;
    }
}

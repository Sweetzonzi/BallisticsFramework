package io.github.sweetzonzi.ballistics_framework.api.trajectory;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * MC 原版物理解算器——使用与原版弹射物（箭、雪球、火球等）相同的每 tick 物理模型。
 * <p>
 * 物理模型（类型 A 计算顺序）：每 tick 执行 加速度 → 阻力 → 位置。
 * <pre>{@code
 * v.y += gravity          // 加速度（m/tick²）
 * v.x *= dragH            // 水平阻力（每 tick 速度乘数）
 * v.y *= dragV            // 垂直阻力
 * v.z *= dragH
 * p += v                  // 欧拉积分
 * }</pre>
 * <p>
 * <strong>入参速度单位为 m/tick</strong>（与 MC 原版 {@code Entity.getDeltaMovement()} 一致），
 * 输出 {@link TrajectoryResult} 和 {@link FiringSolution} 中速度自动换算为 m/s（×20）。
 * <p>
 * 正解和反解共用原版逐 tick 推进。匀速直线反解直接计算到达时刻。
 * <p>
 * 所有方法均为 {@code static} 且无内部状态，线程安全。
 */
public final class MinecraftTrajectory {

    private MinecraftTrajectory() {}

    // ======================== 实体预设参数常量 ========================

    /** 箭 / 三叉戟 */
    public static final class Arrows {
        public static final float GRAVITY = -0.05f;
        public static final float DRAG_H  = 0.99f;
        public static final float DRAG_V  = 0.99f;
    }

    /** 雪球 / 鸡蛋 / 末影珍珠 */
    public static final class Snowballs {
        public static final float GRAVITY = -0.03f;
        public static final float DRAG_H  = 0.99f;
        public static final float DRAG_V  = 0.99f;
    }

    /** 喷溅药水 */
    public static final class Potions {
        public static final float GRAVITY = -0.05f;
        public static final float DRAG_H  = 0.99f;
        public static final float DRAG_V  = 0.99f;
    }

    /** 附魔之瓶 */
    public static final class BottlesOfEnchanting {
        public static final float GRAVITY = -0.07f;
        public static final float DRAG_H  = 0.99f;
        public static final float DRAG_V  = 0.99f;
    }

    /** 火球 / 凋灵之首（注意：正向加速度，向上漂） */
    public static final class Fireballs {
        public static final float GRAVITY = 0.10f;
        public static final float DRAG_H  = 0.95f;
        public static final float DRAG_V  = 0.95f;
    }

    /** 羊驼唾沫 */
    public static final class LlamaSpit {
        public static final float GRAVITY = -0.06f;
        public static final float DRAG_H  = 0.99f;
        public static final float DRAG_V  = 0.99f;
    }

    // ======================== 退化路径判定 ========================

    /** 判定是否无阻力（速度乘数等于 1） */
    private static boolean isNoDrag(float dragH, float dragV) {
        return dragH == 1.0f && dragV == 1.0f;
    }

    // ======================== 正解（前向模拟）- 主方法 ========================

    /**
     * 弹道前向模拟（通用参数）。
     * <p>
     * 每 tick 物理顺序：加速度 → 阻力 → 位置。
     * 入参速度单位为 m/tick（与 MC 原版 {@code Entity.getDeltaMovement()} 一致），
     * 输出 {@link TrajectoryResult} 中速度自动换算为 m/s（×20）。
     * <p>
     * 退化路径自动选择：
     * <ul>
     *   <li>g=0 且无阻力 → 匀速直线运动</li>
     *   <li>g=0 且有阻力 → 逐轴减速，水平和竖直阻力相同时沿直线运动</li>
     *   <li>g≠0 且无阻力 → 纯抛物线（仍走分步积分以确保采样粒度一致）</li>
     *   <li>否则 → 完整数值积分</li>
     * </ul>
     *
     * @param start    发射位置（世界坐标）
     * @param velocity 初速度矢量（m/tick）
     * @param dragH    水平每 tick 速度乘数（0~1），如 0.99 表示每 tick 保留 99% 水平速度
     * @param dragV    垂直每 tick 速度乘数（0~1），如 0.98 表示每 tick 保留 98% 垂直速度
     * @param gravity  重力加速度（m/tick²），向下为负值，火球等正向加速度实体用正值
     * @param maxTicks 最大模拟 tick 数（超过则强制终止）
     * @return 轨迹采样点列表，速度单位为 m/s
     */
    public static TrajectoryResult forwardSolve(
            Vec3 start, Vec3 velocity,
            float dragH, float dragV, float gravity,
            int maxTicks
    ) {
        return TrajectoryResult.collect(start, velocity, .05f, maxTicks, 20,
                integrator(start, dragH, dragV, gravity, maxTicks));
    }

    private static TrajectoryIntegrator integrator(Vec3 start, float dragH, float dragV, float gravity, int ticks) {
        return (vx, vy, vz, out) -> TrajectoryIntegrator.minecraft(start, vx, vy, vz, dragH, dragV, gravity, ticks, out);
    }

    private static FiringSolver solver(Vec3 start, float speed, Vec3 shooter, float dragH, float dragV,
                                       float gravity, int ticks) {
        return new FiringSolver(start, speed, shooter, 1, ticks, 20, -gravity, dragH == dragV, false,
                isNoDrag(dragH, dragV), integrator(start, dragH, dragV, gravity, ticks));
    }

    /** 箭/三叉戟弹道 */
    public static TrajectoryResult arrowTrajectory(Vec3 start, Vec3 velocity, int maxTicks) {
        return forwardSolve(start, velocity, Arrows.DRAG_H, Arrows.DRAG_V, Arrows.GRAVITY, maxTicks);
    }

    /** 雪球/鸡蛋弹道 */
    public static TrajectoryResult snowballTrajectory(Vec3 start, Vec3 velocity, int maxTicks) {
        return forwardSolve(start, velocity, Snowballs.DRAG_H, Snowballs.DRAG_V, Snowballs.GRAVITY, maxTicks);
    }

    /** 火球弹道 */
    public static TrajectoryResult fireballTrajectory(Vec3 start, Vec3 velocity, int maxTicks) {
        return forwardSolve(start, velocity, Fireballs.DRAG_H, Fireballs.DRAG_V, Fireballs.GRAVITY, maxTicks);
    }

    /** 喷溅药水弹道 */
    public static TrajectoryResult potionTrajectory(Vec3 start, Vec3 velocity, int maxTicks) {
        return forwardSolve(start, velocity, Potions.DRAG_H, Potions.DRAG_V, Potions.GRAVITY, maxTicks);
    }

    /** 附魔之瓶弹道 */
    public static TrajectoryResult bottleTrajectory(Vec3 start, Vec3 velocity, int maxTicks) {
        return forwardSolve(start, velocity, BottlesOfEnchanting.DRAG_H, BottlesOfEnchanting.DRAG_V,
                BottlesOfEnchanting.GRAVITY, maxTicks);
    }

    /**
     * 固定世界点反解。输入速度为 m/tick，重力为 m/tick²（向上为正），角度容差为正弧度。
     * 只返回 maxTicks 内可达的解，按平射、高抛排列。输出为秒与 m/s。
     */
    public static List<FiringSolution> solveFiringAngle(
            Vec3 start, Vec3 target, float speed,
            Vec3 shooterVelocity,
            float dragH, float dragV, float gravity,
            int maxTicks, float angleEpsilon
    ) {
        return solver(start, speed, shooterVelocity, dragH, dragV, gravity, maxTicks).solve(target, angleEpsilon);
    }

    // ======================== 反解便捷方法 ========================

    /** 便捷反解：箭/三叉戟参数 */
    public static List<FiringSolution> arrowFiringAngle(
            Vec3 start, Vec3 target, float speed, Vec3 shooterVelocity, int maxTicks
    ) {
        return solveFiringAngle(start, target, speed, shooterVelocity,
                Arrows.DRAG_H, Arrows.DRAG_V, Arrows.GRAVITY, maxTicks, 0.01f);
    }

    /** 便捷反解：雪球/鸡蛋参数 */
    public static List<FiringSolution> snowballFiringAngle(
            Vec3 start, Vec3 target, float speed, Vec3 shooterVelocity, int maxTicks
    ) {
        return solveFiringAngle(start, target, speed, shooterVelocity,
                Snowballs.DRAG_H, Snowballs.DRAG_V, Snowballs.GRAVITY, maxTicks, 0.01f);
    }

    /** 便捷反解：火球参数 */
    public static List<FiringSolution> fireballFiringAngle(
            Vec3 start, Vec3 target, float speed, Vec3 shooterVelocity, int maxTicks
    ) {
        return solveFiringAngle(start, target, speed, shooterVelocity,
                Fireballs.DRAG_H, Fireballs.DRAG_V, Fireballs.GRAVITY, maxTicks, 0.01f);
    }

    // ======================== 动目标提前量反解 ========================

    /**
     * 目标与平台速度为 m/tick，目标加速度为 m/tick²，收敛阈值为预测点偏差（米）。
     * 输出时间为秒，速度为 m/s。未收敛或不可达时返回 null。
     */
    public static FiringSolution solveWithLead(
            Vec3 start,
            Vec3 targetPosition, Vec3 targetVelocity, Vec3 targetAcceleration,
            float speed, Vec3 shooterVelocity,
            float dragH, float dragV, float gravity,
            int maxTicks, int maxIterations, float convergeEpsilon
    ) {
        return solver(start, speed, shooterVelocity, dragH, dragV, gravity, maxTicks)
                .lead(targetPosition, targetVelocity, targetAcceleration, speed, maxIterations, convergeEpsilon);
    }

    /**
     * 动目标提前量反解便捷方法：箭/三叉戟参数。
     *
     * @see #solveWithLead(Vec3, Vec3, Vec3, Vec3, float, Vec3, float, float, float, int, int, float)
     */
    public static FiringSolution arrowWithLead(
            Vec3 start, Vec3 targetPosition, Vec3 targetVelocity, Vec3 targetAcceleration,
            float speed, Vec3 shooterVelocity, int maxTicks
    ) {
        return solveWithLead(start, targetPosition, targetVelocity, targetAcceleration,
                speed, shooterVelocity,
                Arrows.DRAG_H, Arrows.DRAG_V, Arrows.GRAVITY,
                maxTicks, 8, 0.1f);
    }

    /**
     * 动目标提前量反解便捷方法：雪球/鸡蛋参数。
     *
     * @see #solveWithLead(Vec3, Vec3, Vec3, Vec3, float, Vec3, float, float, float, int, int, float)
     */
    public static FiringSolution snowballWithLead(
            Vec3 start, Vec3 targetPosition, Vec3 targetVelocity, Vec3 targetAcceleration,
            float speed, Vec3 shooterVelocity, int maxTicks
    ) {
        return solveWithLead(start, targetPosition, targetVelocity, targetAcceleration,
                speed, shooterVelocity,
                Snowballs.DRAG_H, Snowballs.DRAG_V, Snowballs.GRAVITY,
                maxTicks, 8, 0.1f);
    }

    /**
     * 动目标提前量反解便捷方法：火球参数。
     *
     * @see #solveWithLead(Vec3, Vec3, Vec3, Vec3, float, Vec3, float, float, float, int, int, float)
     */
    public static FiringSolution fireballWithLead(
            Vec3 start, Vec3 targetPosition, Vec3 targetVelocity, Vec3 targetAcceleration,
            float speed, Vec3 shooterVelocity, int maxTicks
    ) {
        return solveWithLead(start, targetPosition, targetVelocity, targetAcceleration,
                speed, shooterVelocity,
                Fireballs.DRAG_H, Fireballs.DRAG_V, Fireballs.GRAVITY,
                maxTicks, 8, 0.1f);
    }
}

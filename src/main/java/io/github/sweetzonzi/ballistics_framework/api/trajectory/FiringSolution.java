package io.github.sweetzonzi.ballistics_framework.api.trajectory;

import net.minecraft.world.phys.Vec3;

/**
 * 游戏外弹道反解。坐标轴与世界一致。回放时以出膛速率乘方向，再叠加一次平台速度。
 *
 * @param direction        未叠加平台速度的单位出射方向
 * @param flightTime       到达预测点的时间（秒，两种模型相同）
 * @param terminalVelocity 到达时刻的世界速度（m/s，按相邻采样点插值）
 * @param isHighArc        同一目标的第二条、飞行时间更长的弧
 * @param iterations       固定目标的试算次数，或动目标的外层迭代次数
 */
public record FiringSolution(
        Vec3 direction,
        float flightTime,
        Vec3 terminalVelocity,
        boolean isHighArc,
        int iterations
) {}

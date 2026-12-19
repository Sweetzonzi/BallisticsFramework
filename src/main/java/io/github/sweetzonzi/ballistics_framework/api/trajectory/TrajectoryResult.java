package io.github.sweetzonzi.ballistics_framework.api.trajectory;

import net.minecraft.world.phys.Vec3;

import java.util.AbstractList;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * 弹道正解计算结果。
 * <p>
 * 包含从发射时刻到模拟终止的全部采样点，按时间升序排列。
 * 不包含"是否命中目标"的判断——正解是纯物理模拟，命中判定由用户自行完成。
 * <p>
 * 模拟步数上限为 maxSteps/maxTicks，直线减速至近零时可提前终止。不做落地判定。
 * MC 世界 Y 坐标范围可达负值（深暗之域等），调用方应根据实际地形自行判断弹丸是否触地。
 *
 * @param samples 轨迹采样点列表（至少包含发射点一项）
 */
public record TrajectoryResult(
        List<TrajectorySample> samples
) {
    /** 外部列表做防御性拷贝。内部采样表独占存储，按需构造记录。 */
    public TrajectoryResult {
        if (!(samples instanceof Samples)) samples = List.copyOf(samples);
    }

    static TrajectoryResult collect(Vec3 start, Vec3 velocity, float dt, int steps,
                                    double velocityScale, TrajectoryIntegrator integrator) {
        return new TrajectoryResult(new Samples(start, velocity, dt, steps, velocityScale, integrator));
    }

    /** 手动按索引读取依旧是 O(1)。时间由等间隔索引恢复，提前停止时只公开有效前缀。 */
    private static final class Samples extends AbstractList<TrajectorySample> implements RandomAccess {
        private static final int STRIDE = 6;
        private final double[] data;
        private final float dt;
        private final int count;

        private Samples(Vec3 start, Vec3 velocity, float dt, int steps,
                        double velocityScale, TrajectoryIntegrator integrator) {
            this.dt = dt;
            data = new double[Math.multiplyExact(STRIDE, Math.addExact(steps, 1))];
            class Writer implements TrajectoryIntegrator.Step {
                int size;

                @Override
                public boolean accept(int i, double x, double y, double z, double vx, double vy, double vz) {
                    int k = i * STRIDE;
                    data[k] = x;
                    data[k + 1] = y;
                    data[k + 2] = z;
                    data[k + 3] = vx * velocityScale;
                    data[k + 4] = vy * velocityScale;
                    data[k + 5] = vz * velocityScale;
                    size = i + 1;
                    return false;
                }
            }
            var writer = new Writer();
            writer.accept(0, start.x, start.y, start.z, velocity.x, velocity.y, velocity.z);
            integrator.run(velocity.x, velocity.y, velocity.z, writer);
            count = writer.size;
        }

        @Override
        public int size() {
            return count;
        }

        @Override
        public TrajectorySample get(int index) {
            int k = Objects.checkIndex(index, count) * STRIDE;
            return new TrajectorySample(index * dt, new Vec3(data[k], data[k + 1], data[k + 2]),
                    new Vec3(data[k + 3], data[k + 4], data[k + 5]));
        }
    }

    /** @return 发射时刻采样点 */
    public TrajectorySample first() {
        return samples.get(0);
    }

    /** @return 模拟终止时刻采样点 */
    public TrajectorySample last() {
        return samples.get(samples.size() - 1);
    }

    /** @return 总飞行时间（s） */
    public float totalTime() {
        return last().time();
    }

    /** @return 终点位置——可用于构造 BFDamageContext.hitPoint */
    public Vec3 terminalPoint() {
        return last().position();
    }

    /** @return 末速度——用于计算残余穿深 */
    public Vec3 terminalVelocity() {
        return last().velocity();
    }

    /** @return 命中面法线近似（末速度反方向归一化） */
    public Vec3 approximateHitNormal() {
        return last().velocity().normalize().scale(-1);
    }
}

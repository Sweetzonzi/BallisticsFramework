package io.github.sweetzonzi.ballistics_framework.api.trajectory;

import com.sun.management.ThreadMXBean;
import net.minecraft.world.phys.Vec3;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntFunction;

/**
 * 离线对照台架，运行 ./gradlew trajectoryBenchmark。预热后取九批的中位数。
 * 用当前线程分配的字节数度量临时对象开销，不能据此推断实际 GC 暂停时长。
 */
public final class TrajectoryBenchmark {
    private static final Vec3 START = new Vec3(0, 62, 0);
    private static final Vec3 SIDE = new Vec3(0, 0, 10);
    private static final DensityFunction AIR = p -> (float) Math.exp(-(p.y - 62) / 8500);
    private static final ThreadMXBean BEAN = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private static volatile Object sink;

    private TrajectoryBenchmark() {}

    private static BallisticConfig config(int hz) {
        float r = 30f / 2000;
        return new BallisticConfig(.0004f, .4f, (float) (Math.PI * r * r), 9.81f, 1f / hz, 5 * hz);
    }

    private static void measure(String name, int batch, IntFunction<?> task) {
        for (int i = 0; i < batch * 4; i++) sink = task.apply(i);
        double[] micros = new double[9], bytes = new double[9];
        for (int j = 0; j < micros.length; j++) {
            long allocated = BEAN.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < batch; i++) sink = task.apply(i);
            micros[j] = (System.nanoTime() - start) / 1e3 / batch;
            bytes[j] = (BEAN.getCurrentThreadAllocatedBytes() - allocated) / (double) batch;
        }
        Arrays.sort(micros);
        Arrays.sort(bytes);
        System.out.printf(Locale.ROOT, "%-18s %10.3f us  %12.1f B/op%n", name, micros[4], bytes[4]);
    }

    private static Object table(BallisticConfig cfg) {
        double[] angles = new double[129];
        for (int i = 1; i <= 128; i++) {
            var target = START.add(i * 4800.0 / 128, 0, 0);
            var solutions = RealisticTrajectory.solveFiringAngle(START, target, 960, Vec3.ZERO, cfg, AIR, 1e-4f);
            angles[i] = solutions.isEmpty() ? Double.NaN : Math.asin(solutions.get(0).direction().y);
        }
        return angles;
    }

    public static void main(String[] args) {
        Vec3[] targets = new Vec3[32];
        for (int i = 0; i < targets.length; i++) targets[i] = START.add(66 + 2 * i, 0, 0);
        Vec3 velocity = new Vec3(960, 0, 0);
        var cfg = config(100);
        for (int i = 0; i < 512; i++) {
            sink = RealisticTrajectory.solveFiringAngle(START, targets[i % 32], 960, Vec3.ZERO, cfg, AIR, 1e-4f);
            sink = RealisticTrajectory.solveWithLead(START, targets[i % 32], SIDE, Vec3.ZERO, 960, SIDE, cfg, AIR, 5, .1f);
        }
        int repeat = args.length == 0 ? 1 : Integer.parseInt(args[0]);
        for (int r = 0; r < repeat; r++) {
            measure("forward 500", 256, i -> RealisticTrajectory.forwardSolve(START, velocity, cfg, AIR));
            measure("fixed 500", 128, i -> RealisticTrajectory.solveFiringAngle(
                    START, targets[i % 32], 960, Vec3.ZERO, cfg, AIR, 1e-4f));
            measure("lead 500", 128, i -> RealisticTrajectory.solveWithLead(
                    START, targets[i % 32], SIDE, Vec3.ZERO, 960, SIDE, cfg, AIR, 5, .1f));
            var tableCfg = config(60);
            measure("table 128 x 300", 2, i -> table(tableCfg));
        }
    }
}

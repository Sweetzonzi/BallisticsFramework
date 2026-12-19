package io.github.sweetzonzi.ballistics_framework.api.trajectory;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** 按返回时刻回放游戏轨迹的相邻两帧，检查三维偏差。 */
class FiringSolutionTest {
    private static final Vec3 START = new Vec3(0, 62, 0);
    private static final Vec3 SIDE = new Vec3(0, 0, 10);
    private static final DensityFunction AIR = p -> (float) Math.exp(-(p.y - 62) / 8500);
    private static final BallisticConfig DRAG =
            new BallisticConfig(.0004f, .4f, .000707f, 9.81f, .01f, 500);
    private static final BallisticConfig LINEAR = new BallisticConfig(0, 1, 0, 0, .05f, 100);

    @Test
    void equalSidewaysMotionNeedsNoRelativeLead() {
        Vec3 target = START.add(120, 0, 0);
        var hit = RealisticTrajectory.solveWithLead(START, target, SIDE, Vec3.ZERO, 960, SIDE,
                LINEAR, AIR, 5, .1f);
        assertNotNull(hit);
        assertEquals(0, hit.direction().z, 1e-6);
        assertEquals(.125, hit.flightTime(), 1e-6);
        assertEquals(10, hit.terminalVelocity().z, 1e-4);
        replay(hit, START, target, SIDE, Vec3.ZERO, 960, SIDE, LINEAR, ThrustProfile.NONE);
    }

    @Test
    void sideMotionOfLauncherAloneIsCompensated() {
        var target = START.add(120, 0, 0);
        for (var cfg : List.of(LINEAR, DRAG, new BallisticConfig(.2f, 1, .001f, 0, .01f, 300),
                new BallisticConfig(0, 1, 0, 9.81f, .05f, 100))) {
            var solution = RealisticTrajectory.solveFiringAngle(START, target, 960, SIDE, cfg, AIR, 1e-5f);
            assertEquals(1, solution.size());
            assertTrue(solution.get(0).direction().z < 0);
            replay(solution.get(0), START, target, Vec3.ZERO, Vec3.ZERO, 960, SIDE, cfg, ThrustProfile.NONE);
        }
    }

    @Test
    void elevatedLauncherAtWorldBorderAndSubStepIntercept() {
        Vec3 origin = new Vec3(29_999_500, 100, -29_999_500);
        Vec3 platform = new Vec3(18, -3, 7);
        for (var delta : List.of(new Vec3(120, -10, 50), new Vec3(1, 0, 0), new Vec3(0, -10, 0),
                new Vec3(0, 40, 0), new Vec3(.04, 24, -.02))) {
            Vec3 target = origin.add(delta);
            var sol = RealisticTrajectory.solveFiringAngle(origin, target, 960, platform, DRAG, AIR, 1e-5f);
            assertFalse(sol.isEmpty(), delta.toString());
            replay(sol.get(0), origin, target, Vec3.ZERO, Vec3.ZERO, 960, platform, DRAG, ThrustProfile.NONE);
        }
    }

    @Test
    void movingInterceptIncludesAccelerationAndInheritance() {
        Vec3 target = START.add(480, 25, -95);
        Vec3 platform = new Vec3(-15, 1, 7);
        Vec3 velocity = new Vec3(7, -1, -12);
        Vec3 acceleration = new Vec3(0, 2, 1);
        for (var thrust : List.of(ThrustProfile.NONE, ThrustProfile.of(30, .15f, .8f))) {
            var hit = RealisticTrajectory.solveWithLead(START, target, velocity, acceleration,
                    220, platform, DRAG, AIR, 10, .001f, thrust);
            replay(hit, START, target, velocity, acceleration, 220, platform, DRAG, thrust);
        }
    }

    @Test
    void cutoffAndUnreachableDoNotReturnClosestSample() {
        for (var cfg : List.of(DRAG, LINEAR)) {
            assertTrue(RealisticTrajectory.solveFiringAngle(START, START.add(5000, 0, 0),
                    960, Vec3.ZERO, cfg, AIR, 1e-4f).isEmpty());
            assertTrue(RealisticTrajectory.solveFiringAngle(START, START.add(3, 0, 0),
                    5, SIDE, cfg, AIR, 1e-4f).isEmpty());
            assertTrue(RealisticTrajectory.solveFiringAngle(START, START, 10, SIDE, cfg, AIR, 1e-4f).isEmpty());
            assertNull(RealisticTrajectory.solveWithLead(START, START.add(30, 0, 0), new Vec3(100, 0, 0),
                    Vec3.ZERO, 40, Vec3.ZERO, cfg, AIR, 7, .01f));
        }
        assertEquals(1, RealisticTrajectory.solveFiringAngle(START, START.add(500, 0, 0),
                100, Vec3.ZERO, LINEAR, AIR, 1e-4f).size());
    }

    @Test
    void missesInsideTheSpeedTimesDurationBoundReturnEmpty() {
        var cfg = new BallisticConfig(.3f, 1, .003f, 9.81f, .01f, 500);
        assertTrue(RealisticTrajectory.solveFiringAngle(START, START.add(115, 0, 0),
                30, Vec3.ZERO, cfg, DensityFunction.MC_OVERWORLD, 1e-4f).isEmpty());
        assertTrue(RealisticTrajectory.solveFiringAngle(START, START.add(540, 0, 0),
                120, Vec3.ZERO, cfg, DensityFunction.MC_OVERWORLD, 1e-4f).isEmpty());
        var boosted = ThrustProfile.of(90, 0, 1);
        var target = START.add(115, 0, 0);
        var hits = RealisticTrajectory.solveFiringAngle(START, target, 30, Vec3.ZERO, cfg, AIR, 1e-4f, boosted);
        assertFalse(hits.isEmpty());
        replay(hits.get(0), START, target, Vec3.ZERO, Vec3.ZERO, 30, Vec3.ZERO, cfg, boosted);
    }

    @Test
    void bothArcsMustActuallyReachTheTarget() {
        var target = START.add(28, -4, 10);
        for (float drag : new float[]{0, .3f}) {
            var cfg = new BallisticConfig(drag, 1, .01f, 9.81f, .02f, 500);
            var arcs = RealisticTrajectory.solveFiringAngle(START, target, 24, SIDE, cfg, AIR, 1e-5f);
            assertEquals(2, arcs.size());
            assertFalse(arcs.get(0).isHighArc());
            assertTrue(arcs.get(1).isHighArc());
            assertTrue(arcs.get(0).flightTime() < arcs.get(1).flightTime());
            for (var sol : arcs) replay(sol, START, target, Vec3.ZERO, Vec3.ZERO, 24, SIDE, cfg, ThrustProfile.NONE);
        }
    }

    @Test
    void vanillaModelUsesTicksForMotionAndSecondsForResults() {
        Vec3 v = new Vec3(.15, 0, -.17), platform = new Vec3(.05, .01, .1);
        Vec3 target = START.add(30, -3, 0);
        for (float drag : new float[]{1, .99f}) {
            for (float gravity : new float[]{0, -.05f, .02f}) {
                var hit = MinecraftTrajectory.solveWithLead(START, target, v, Vec3.ZERO,
                        3, platform, drag, drag, gravity, 100, 10, .001f);
                assertNotNull(hit);
                assertTrue(hit.flightTime() < 1);
                var worldVel = hit.direction().scale(3).add(platform);
                var path = MinecraftTrajectory.forwardSolve(START, worldVel, drag, drag, gravity, 100);
                double ticks = hit.flightTime() * 20;
                assertClose(path, ticks, target.add(v.scale(ticks)));
            }
        }
    }

    @Test
    void knownReachablePositionsIncludeTheLastSimulationStep() {
        // 确定性生成不同方向和平台速度。正解的末点必须仍在时限内，也可能存在更早的另一条弧。
        Random random = new Random(818);
        var cfg = new BallisticConfig(.35f, 1, .003f, 9.81f, .02f, 500);
        for (int i = 0; i < 64; i++) {
            double pitch = random.nextDouble(-1.56, 1.56), yaw = random.nextDouble(-Math.PI, Math.PI);
            var dir = new Vec3(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
            var start = new Vec3(i % 2 == 0 ? 0 : 29_500_000, 62, 34);
            float speed = random.nextFloat(10, 400);
            Vec3 platform = new Vec3(.1, .2, -.3).scale(speed);
            var path = RealisticTrajectory.forwardSolve(start, dir.scale(speed).add(platform), cfg, AIR);
            Vec3 target = path.last().position();
            var hits = RealisticTrajectory.solveFiringAngle(start, target, speed, platform, cfg, AIR, 1e-5f);
            assertFalse(hits.isEmpty(), () -> "末步 " + target);
            for (var hit : hits) replay(hit, start, target, Vec3.ZERO, Vec3.ZERO, speed, platform, cfg, ThrustProfile.NONE);
        }
    }

    @Test
    void unconvergedLeadIsNotPublished() {
        assertNull(RealisticTrajectory.solveWithLead(START, START.add(20, 0, 0), new Vec3(20, 0, 0),
                Vec3.ZERO, 60, Vec3.ZERO, LINEAR, AIR, 1, .001f));
        assertNull(RealisticTrajectory.solveWithLead(START, START.add(20, 0, 0), SIDE,
                Vec3.ZERO, 0, Vec3.ZERO, DRAG, AIR, 4, .1f));
        assertTrue(RealisticTrajectory.solveFiringAngle(START, START.add(Double.NaN, 0, 0),
                30, Vec3.ZERO, DRAG, AIR, .001f).isEmpty());
    }

    @Test
    void packedSamplesStayImmutableAndRespectEarlyStop() {
        var cfg = new BallisticConfig(.2f, 1, .002f, 0, .05f, 100);
        var path = RealisticTrajectory.forwardSolve(START, Vec3.ZERO, cfg, AIR);
        assertEquals(2, path.samples().size());
        assertEquals(START, path.first().position());
        assertEquals(.05f, path.last().time());
        assertThrows(IndexOutOfBoundsException.class, () -> path.samples().get(2));
        assertThrows(UnsupportedOperationException.class, () -> path.samples().set(0, path.last()));
        var copy = new java.util.ArrayList<>(path.samples());
        var fromList = new TrajectoryResult(copy);
        copy.clear();
        assertEquals(path, fromList);
        assertEquals(path.hashCode(), fromList.hashCode());
    }

    @Test
    void spatialAndVectorDensityCallbacksDescribeTheSameFlight() {
        DensityFunction.Spatial byCoordinates = (x, y, z) -> (float) Math.exp(-(y - 62) / 8500);
        var v = new Vec3(110, 3, 40);
        assertEquals(AIR.getDensity(v), byCoordinates.getDensity(v));
        assertEquals(RealisticTrajectory.forwardSolve(START, v, DRAG, AIR),
                RealisticTrajectory.forwardSolve(START, v, DRAG, byCoordinates));
        assertEquals(RealisticTrajectory.solveFiringAngle(START, START.add(v), 200, SIDE, DRAG, AIR, 1e-5f),
                RealisticTrajectory.solveFiringAngle(START, START.add(v), 200, SIDE, DRAG, byCoordinates, 1e-5f));
    }

    private static void replay(FiringSolution hit, Vec3 origin, Vec3 target, Vec3 velocity, Vec3 acceleration,
                               float speed, Vec3 shooter, BallisticConfig cfg, ThrustProfile thrust) {
        assertNotNull(hit);
        assertEquals(1, hit.direction().length(), 1e-7);
        double t = hit.flightTime();
        assertTrue(t > 0 && t <= cfg.maxSteps() * cfg.timeStep() + 1e-6);
        var path = RealisticTrajectory.forwardSolve(origin, hit.direction().scale(speed).add(shooter), cfg, AIR, thrust);
        assertClose(path, t / cfg.timeStep(), target.add(velocity.scale(t)).add(acceleration.scale(t * t / 2)));
    }

    private static void assertClose(TrajectoryResult path, double step, Vec3 target) {
        var samples = path.samples();
        int i = Math.min((int) step, samples.size() - 2);
        var actual = samples.get(i).position().lerp(samples.get(i + 1).position(), step - i);
        assertTrue(actual.distanceTo(target) < .005, () -> actual + " vs " + target);
    }
}

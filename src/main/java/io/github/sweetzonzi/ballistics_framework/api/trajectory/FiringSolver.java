package io.github.sweetzonzi.ballistics_framework.api.trajectory;

import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 一次公开调用独占一个探针。搜索的是初始世界速度的仰角。平台横移时，
 * 炮口方向不在目标竖直平面内，只有叠加平台速度后的世界速度在这个平面内。
 * 两种积分器共用穿越判定、可达性检查和提前量迭代。
 */
final class FiringSolver implements TrajectoryIntegrator.Step {
    private static final double HALF_PI = Math.PI / 2;
    private static final double GOLDEN_SECTION = (Math.sqrt(5) - 1) / 2;
    private static final double POSITION_EPS = 1e-5;
    private final Vec3 start;
    private final double speed;
    private final Vec3 shooter;
    private final double speedSquaredDelta;
    private final double dt;
    private final double horizon;
    private final double unitsPerSecond;
    private final double up;
    private final double maxDrop;
    private final boolean powered;
    private final boolean isotropic;
    private final boolean freeFlight;
    private final double gravityStep;
    private final TrajectoryIntegrator flight;

    // 目标平面的横轴与纵轴。向上加速的 MC 投射物在翻转后的纵轴上求解。
    private double nx, nz, range, height, platformAlong;
    private boolean vertical;
    private double initialX, initialY, initialZ;
    private double previousRange, previousHeight;
    private double lastVx, lastVy, lastVz;
    private double time, error;
    private int trials, lastStep;

    FiringSolver(Vec3 start, float speed, Vec3 shooter, double dt, int steps, double unitsPerSecond,
                 double gravity, boolean isotropic, boolean powered, boolean freeFlight,
                 TrajectoryIntegrator flight) {
        this.start = start;
        this.speed = speed;
        this.shooter = shooter;
        this.speedSquaredDelta = (double) speed * speed - shooter.lengthSqr();
        this.dt = dt;
        this.horizon = dt * steps;
        this.unitsPerSecond = unitsPerSecond;
        this.up = gravity < 0 ? -1 : 1;
        this.isotropic = isotropic;
        this.freeFlight = freeFlight;
        this.gravityStep = (float) (gravity * dt);
        this.powered = powered;
        this.flight = flight;
        // 各向同性阻力只会衰减重力累计位移。无推力时用离散自由落体给出搜索上界。
        this.maxDrop = powered && gravity != 0 ? Double.POSITIVE_INFINITY
                : Math.abs(gravity) * horizon * (horizon + dt) * .5 * (1 + 1e-6);
    }

    List<FiringSolution> solve(Vec3 target, float epsilon) {
        if (!prepare(target.x, target.y, target.z) || !Float.isFinite(epsilon) || epsilon <= 0) {
            return List.of();
        }
        FiringSolution low = find(false, epsilon);
        if (low == null) return List.of();
        if (!hasUpperBracket) return List.of(low);
        FiringSolution high = root(upperAngle, upperError, positiveAngle, positiveError, true, epsilon);
        if (high == null || high.flightTime() <= low.flightTime()
                || high.direction().distanceToSqr(low.direction()) <= (double) epsilon * epsilon) {
            return List.of(low);
        }
        return List.of(low, high);
    }

    FiringSolution lead(Vec3 target, Vec3 velocity, Vec3 acceleration, double estimateSpeed,
                        int maxIterations, float tolerance) {
        if (!(tolerance > 0) || !Float.isFinite(tolerance) || !(estimateSpeed > 0)) return null;
        double guess = Math.min(horizon, target.distanceTo(start) / estimateSpeed);
        for (int i = 0; i < maxIterations; i++) {
            double halfT2 = .5 * guess * guess;
            if (!prepare(target.x + velocity.x * guess + acceleration.x * halfT2,
                    target.y + velocity.y * guess + acceleration.y * halfT2,
                    target.z + velocity.z * guess + acceleration.z * halfT2)) return null;
            FiringSolution hit = find(true, 1e-6);
            if (hit == null) return null;
            // 时间始终在模型本身的单位下迭代，只有公开的 flightTime 才统一换算为秒。
            double actual = hit.flightTime() * unitsPerSecond;
            double delta = actual - guess;
            double delta2 = delta * .5 * (actual + guess);
            double dx = delta * velocity.x + delta2 * acceleration.x;
            double dy = delta * velocity.y + delta2 * acceleration.y;
            double dz = delta * velocity.z + delta2 * acceleration.z;
            if (dx * dx + dy * dy + dz * dz <= (double) tolerance * tolerance) {
                return new FiringSolution(hit.direction(), hit.flightTime(), hit.terminalVelocity(), false, i + 1);
            }
            guess = actual;
        }
        return null;
    }

    private boolean prepare(double x, double y, double z) {
        double dx = x - start.x, dz = z - start.z;
        range = Math.sqrt(dx * dx + dz * dz);
        height = up * (y - start.y);
        if (!(speed > 0 && horizon > 0 && dt > 0) || !Double.isFinite(speedSquaredDelta)
                || !Double.isFinite(range + Math.abs(height) + horizon)
                || range == 0 && height == 0) return false;
        vertical = range < 1e-10;
        nx = vertical ? 0 : dx / range;
        nz = vertical ? 0 : dz / range;
        platformAlong = shooter.x * nx + shooter.z * nz;
        if (!powered) {
            // 同向衰减且无推力时，连续真空抛物线给出保守射程上限。
            if (isotropic && gravityStep != 0) {
                double maxSpeed = speed + shooter.length();
                double required = Math.abs(gravityStep) / dt * (height + Math.hypot(height, range));
                if (required > maxSpeed * maxSpeed * (1 + 1e-6)) return false;
            }
            if (height > 0 && height > (speed + shooter.y * up) * horizon + POSITION_EPS) return false;
            double transverse = shooter.x * nz - shooter.z * nx;
            double forward2 = speed * speed - transverse * transverse;
            if (forward2 < 0 || range > (platformAlong + Math.sqrt(forward2)) * horizon + POSITION_EPS) {
                return false;
            }
        }
        trials = 0;
        hasUpperBracket = false;
        return true;
    }

    private boolean hasUpperBracket;
    private double positiveAngle, positiveError, upperAngle, upperError;

    private FiringSolution find(boolean firstOnly, double epsilon) {
        if (vertical) {
            probe(Math.copySign(HALF_PI, height));
            return solution(false);
        }
        double lo = isotropic ? Math.atan2(height, range) : -HALF_PI;
        double hi = isotropic ? Math.atan2(height + maxDrop, range) : HALF_PI;
        // 平台比出膛速度快时，只有围绕平台速度的一个方向锥可达。
        if (speedSquaredDelta <= 0) {
            double radius2 = speedSquaredDelta + platformAlong * platformAlong + shooter.y * shooter.y;
            if (radius2 < 0) return null;
            double axis = Math.atan2(up * shooter.y, platformAlong);
            double half = Math.atan2(Math.sqrt(radius2), Math.sqrt(-speedSquaredDelta));
            lo = Math.max(lo, axis - half);
            hi = Math.min(hi, axis + half);
        }
        if (lo > hi) return null;
        double lowerError = probe(lo);
        if (lo == hi) return solution(false);
        FiringSolution low = solution(false);
        if (low != null && firstOnly) return low;

        // 先试重力偏移估计。短程提前量只需第一条弧，通常在这里就能括住根。
        if (firstOnly && time > 0 && lowerError < 0) {
            double guess = Math.atan2(height - lowerError, range);
            if (guess > lo && guess < hi) {
                double residual = probe(guess);
                if (converged()) return solution(false);
                if (residual > 0) return root(lo, lowerError, guess, residual, false, epsilon);
            }
        }

        upperAngle = hi;
        upperError = probe(hi);
        positiveAngle = hi;
        positiveError = upperError;
        if (upperError <= 0) {
            // 有限寿命和阻力会把两条弧挤到同一侧，不能固定在 45° 处分割。
            // 只在端点未夹住根时搜索正残差，近切线时保留峰值。
            searchPeak(lo, hi);
            if (positiveError <= 0) {
                if (low != null) return low;
                probe(positiveAngle);
                return solution(false);
            }
            hasUpperBracket = !firstOnly;
        }
        return low != null ? low : root(lo, lowerError, positiveAngle, positiveError, false, epsilon);
    }

    /** 黄金分割每轮复用一次试射。远离零点时按缺口放宽区间精度，切线附近保留完整精度。 */
    private void searchPeak(double a, double b) {
        double scale = range + Math.abs(height) + speed * horizon;
        double left = b - (b - a) * GOLDEN_SECTION;
        double right = a + (b - a) * GOLDEN_SECTION;
        double l = probe(left), r = probe(right);
        while (true) {
            if (Math.max(l, r) > positiveError) {
                positiveAngle = l > r ? left : right;
                positiveError = Math.max(l, r);
            }
            if (positiveError > 0 || b - a < 1e-12) return;
            if (b - a < .01 && positiveError < -POSITION_EPS && (b - a) * scale < -.1 * positiveError) return;
            if (l < r) {
                a = left;
                left = right;
                l = r;
                right = a + (b - a) * GOLDEN_SECTION;
                r = probe(right);
            } else {
                b = right;
                right = left;
                r = l;
                left = b - (b - a) * GOLDEN_SECTION;
                l = probe(left);
            }
        }
    }

    /** 弦截法配合二分保护。寿命截断点也会产生符号变化，只接受实际穿越且高度吻合的候选。 */
    private FiringSolution root(double a, double fa, double b, double fb, boolean high, double epsilon) {
        if (fa > 0 || fb < 0) return null;
        double prev = a, prevValue = fa;
        double angle = a + (b - a) * (fa / (fa - fb));
        for (int i = 0; i < 56; i++) {
            if (!((angle - a) * (angle - b) < 0) || i % 4 == 3) angle = .5 * (a + b);
            double value = probe(angle);
            if (converged() && (Math.abs(b - a) <= epsilon || Math.abs(value) <= 1e-7)) {
                return solution(high);
            }
            if (value > 0) {
                b = angle;
                fb = value;
            } else {
                a = angle;
                fa = value;
            }
            if (Math.abs(b - a) < 1e-13) break;
            double next = angle - value * (angle - prev) / (value - prevValue);
            prevValue = value;
            prev = angle;
            angle = next;
        }
        return solution(high);
    }

    /** 求使 |世界初速 - 平台速度| 等于给定出膛速率的正向速度。 */
    private double probe(double angle) {
        trials++;
        time = 0;
        double cos = vertical ? 0 : Math.cos(angle), sin = up * Math.sin(angle);
        double projection = cos * platformAlong + sin * shooter.y;
        double discriminant = projection * projection + speedSquaredDelta;
        if (discriminant < 0) return Double.NEGATIVE_INFINITY;
        double worldSpeed = projection < 0
                ? speedSquaredDelta / (Math.sqrt(discriminant) - projection)
                : projection + Math.sqrt(discriminant);
        if (!(worldSpeed > 0)) return Double.NEGATIVE_INFINITY;
        initialX = lastVx = nx * cos * worldSpeed;
        initialY = lastVy = sin * worldSpeed;
        initialZ = lastVz = nz * cos * worldSpeed;
        previousRange = previousHeight = 0;
        // 无阻力、无推力时可直接求两个相邻离散状态之间的位置，无需逐步推进。
        if (freeFlight && !vertical) {
            double duration = range / (cos * worldSpeed);
            double t = Math.min(horizon, duration);
            double steps = t / dt;
            double whole = Math.floor(steps);
            double drop = gravityStep * dt * (whole + 1) * (steps - .5 * whole);
            previousRange = cos * worldSpeed * t;
            previousHeight = up * (initialY * t - drop);
            lastVy -= gravityStep * steps;
            if (duration <= horizon) {
                time = duration;
                error = previousHeight - height;
                return error;
            }
            lastStep = (int) Math.round(steps);
        } else {
            flight.run(initialX, initialY, initialZ, this);
        }
        if (time > 0) return error;
        // 末步正好到达时，远原点加法的舍入可能把投影留在平面前几个 ulp。
        // 只接受末位置本身已与目标重合的情况，不向模拟时限外延长线段。
        if (Math.abs(range - previousRange) <= POSITION_EPS && Math.abs(previousHeight - height) <= POSITION_EPS) {
            time = lastStep * dt;
            error = previousHeight - height;
            return error;
        }
        // 没到目标距离的试射不构成解。给峰值搜索保留距目标平面的缺口。
        return Math.min(0, previousHeight - height) - (range - previousRange);
    }

    @Override
    public boolean accept(int step, double x, double y, double z, double vx, double vy, double vz) {
        double horizontal = (x - start.x) * nx + (z - start.z) * nz;
        double altitude = (y - start.y) * up;
        boolean reached = vertical ? (height > 0 ? altitude >= height : altitude <= height)
                : horizontal >= range;
        if (reached) {
            double f = vertical ? (height - previousHeight) / (altitude - previousHeight)
                    : (range - previousRange) / (horizontal - previousRange);
            time = (step - 1 + f) * dt;
            error = vertical ? 0 : previousHeight + (altitude - previousHeight) * f - height;
            lastVx += (vx - lastVx) * f;
            lastVy += (vy - lastVy) * f;
            lastVz += (vz - lastVz) * f;
            return true;
        }
        lastStep = step;
        previousRange = horizontal;
        previousHeight = altitude;
        lastVx = vx;
        lastVy = vy;
        lastVz = vz;
        return false;
    }

    private boolean converged() {
        return time > 0 && Math.abs(error) <= POSITION_EPS;
    }

    private FiringSolution solution(boolean high) {
        if (!converged()) return null;
        Vec3 direction = new Vec3((initialX - shooter.x) / speed,
                (initialY - shooter.y) / speed, (initialZ - shooter.z) / speed);
        Vec3 terminal = new Vec3(lastVx * unitsPerSecond, lastVy * unitsPerSecond, lastVz * unitsPerSecond);
        return new FiringSolution(direction, (float) (time / unitsPerSecond), terminal, high, trials);
    }
}

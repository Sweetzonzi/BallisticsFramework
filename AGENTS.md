# BallisticsFramework — AGENTS.md

Minecraft terminal & external ballistics API library (`mod_id: ballistics_framework`, package `io.github.sweetzonzi.ballistics_framework`, LGPL 3.0). One branch per loader: `1.21.1-neoforge` (NeoForge, Java 21) and `1.20.1-forge` (Forge, Java 17); exact versions and `archivesName` live in `gradle.properties` and `build.gradle`.

## Quick Start

```bash
./gradlew build                # Output: build/libs/<mod_id>-<mc>-<loader>-<version>.jar
./gradlew trajectoryBenchmark  # Time trajectory calls and measure allocation after warm-up
./gradlew runGameTestServer    # Headless GameTests (exit 0 + "All N required tests passed")
```

## Architecture & Pipeline

- `api/` — terminal ballistics public API (`BFDamageApi#hurt`, `BFDamageApi#deliverTo`, `BFDamageContext`, `BFDamageHandler`, `BFHurtTarget`, `BFHitResolver`, `BFArmorMaterial`, etc.)
- `api/trajectory/` — external ballistics (`MinecraftTrajectory`, `RealisticTrajectory`, `BallisticConfig`, `ThrustProfile`, `DensityFunction`, `TrajectoryResult`, `TrajectorySample`, `FiringSolution`, package-private `FiringSolver` & `TrajectoryIntegrator`)
- `internal/` — private implementation (never reference from external mods)
- `mixin/` — `EntityHurtMixin`, `LivingEntityHurtMixin` redirect non-protocol damage on protocol-aware targets through `BFHurtInterceptor`
- `example/` — dev-only fixtures and GameTests (enabled when `!FMLLoader.isProduction()`)

### `BFDamageApi.hurt()` Dispatch Order (Matches Source & `docs/wiki/4-协议内幕/4.1-穿甲判定管线.md`)

0. **BFHurtTarget + BFArmorMaterial armor** → armor layer first, then entity body (dual pipeline, two callback rounds)
1. **BFHurtTarget** → full pipeline via target methods
1.5. **Pure BFHitResolver** (not `BFHurtTarget`) → `resolveHit(ctx.hitPoint(), BFHitResolver.searchDelta(ctx.hitVelocity()))`, forwarded to branch 1 via `BFDamageApi.contextForResolvedTarget` (applies `correctedHitPoint`/`correctedHitNormal`, merges extensions; returns `0f` on miss; contract: `docs/BFDamageApi-hurt解析器转发计划.md`)
2. **LivingEntity w/ BFArmorMaterial armor** → adapter wraps entity
3. **Plain Entity** → vanilla `entity.hurt()` fallback (re-enters interceptor cases 2/3/4)
4. **Neither BFHurtTarget nor Entity** → logs error and returns `0f`

Both forwarding paths (branch 1.5 and `BFHurtInterceptor` case 3) rebuild context via `BFDamageApi.contextForResolvedTarget` so armor `mapHitToSlot` receives the resolved hit point rather than the proxy AABB intersection.

## Key Invariants & Conventions

- **Init & SI units**: call `BFDamageExtensions.init()` before API use (done in mod constructor). All API values are SI: penetration in **mm** RHA, velocity in **m/s**, caliber in **m**, mass in **kg**.
- **Trajectory units**: `MinecraftTrajectory` takes **m/tick** (matching `Entity.getDeltaMovement()`) and outputs **m/s** (×20); `RealisticTrajectory` uses full SI throughout.
- **Thrust & solver internals**: `ThrustProfile` is an optional overload on `RealisticTrajectory` (never a `BallisticConfig` field; base mass + unburned segment propellant mass; contracts in `docs/推力分段与燃烧质量流失-实施计划.md` and `docs/弹道求解器-推力项设计.md`). Both solvers evaluate via `api/trajectory/FiringSolver.java#probe` without allocating sample lists; fixed-target solves return empty list on failure, lead solves return `null` on failure (`docs/wiki/5-外弹道工具/5.3-瞄准反解.md`, `5.4-动目标提前量.md`). `api/trajectory/TrajectoryIntegrator.java#Step` feeds probe or `api/trajectory/TrajectoryResult.java#Samples`; `DensityFunction.Spatial` accepts 3 coordinates (`docs/弹道求解器-求角免物化与采样存储改造计划.md`).
- **Damage pipeline & callbacks**: call order `getRHA` → `modifyPenetration` → `resolvePenetration` → `calculateFinalDamage` → `hurt`, with `before*` (pre-`hurt`) and `on*` (post-`hurt`) phases per layer (two rounds on branch 0). `BFDamageContext` is a `record` (modify via `Builder` / `withHandler` / `childContext`); `api/BFDamageApi.java#getContextFor` returns the current stage's context without identity guarantee (see `api/BFDamageContext.java#penetrationResult`). Context stack guards re-entry with `==`. Weapon mods use `BFDamageHandler.dealDamage(target, ctx)`. `hurt()` return value may differ from actual HP loss due to vanilla armor.
- **Carrier delivery (`api/BFDamageApi.deliverTo`)**: pushes carrier, runs only the carrier's `BFArmorMaterial` layer (skippable via `ignoreBFArmor`), never runs body layer or `BFHitResolver` (contract: `docs/BFDamageApi-deliverTo投递计划.md`).

## Testing Quirks

- 26 GameTest scenarios live in `example/gametest/BallisticsGameTest.java` (details: `docs/GameTest自动化指南.md`); class requires `@PrefixGameTestTemplate(false)` on both loaders.
- Arena (5×3×5 stone bricks): built programmatically in `@BeforeBatch` on `1.21.1-neoforge`; data-pack NBT `data/ballistics_framework/structures/empty_arena.nbt` on `1.20.1-forge`.
- Assert via `CallbackRecorder` / `DeliveryRecorder` (not log scraping), throw `GameTestAssertException` (not JUnit assertions), compare floats with epsilon `0.01f`, and call `helper.succeed()` explicitly.
- Carrier-delivery fixtures: `ExampleProxyEntity`, `ExampleCarrierEntity`, `ExampleDeliveryArmorItem` (call `ExampleDeliveryArmorItem.resetCounters()` before asserting).

## Documentation, Skills & Release

- **Docs & Javadoc**: use locatable `path#symbol` coordinates (no bare line numbers), single-home rule, and absolute present-tense phrasing. Full audit checklist: [bf-doc-audit](skills/bf-doc-audit/SKILL.md) (skills live in `skills/`, linked locally via `.agents/skills`).
- **CI / Release**: pushing tag `v*` selects JDK from `gradle.properties` (`forge_version` → 17, `neo_version` → 21) and publishes a GitHub prerelease; pushing `docs/**` on `1.21.1-neoforge` deploys the MkDocs wiki (`docs/mkdocs.yml`).

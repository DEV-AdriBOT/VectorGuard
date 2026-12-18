# VectorGuard Architecture (Phase 1)

## Observed Cheat Patterns

VectorGuard is designed against recurring combat behavior patterns observed in public cheat clients (Meteor Client and derivatives).

Key patterns identified:

- Server-bound rotation injection via `Rotations.rotate(...)` and movement packets.
- KillAura and TriggerBot attack scheduling around cooldown windows.
- Multi-target selection by angle/range priority with rapid switching.
- Rotation smoothing logic with bounded yaw/pitch step.
- GCD-like quantization of yaw/pitch deltas (sensitivity-based stepping).
- Automated inventory behavior for offhand totem swapping.

## Implemented Structure

```
VectorGuard
├── src/main/java/dev/vectorguard
│   ├── VectorGuardPlugin.java
│   ├── analytics
│   │   ├── RotationAnalyticsEngine.java
│   │   └── model
│   │       ├── AimError.java
│   │       └── RotationWindowMetrics.java
│   ├── check
│   │   ├── Check.java
│   │   ├── CheckCategory.java
│   │   ├── CheckManager.java
│   │   └── combat
│   │       └── AimbotCheckV1.java
│   ├── command
│   │   └── VectorGuardCommand.java
│   ├── data
│   │   ├── PlayerData.java
│   │   ├── PlayerDataManager.java
│   │   └── model
│   │       ├── AttackSample.java
│   │       ├── InventoryClickSample.java
│   │       └── RotationSample.java
│   ├── debug
│   │   └── DebugManager.java
│   ├── listener
│   │   └── CombatEventListener.java
│   ├── packet
│   │   ├── PacketEventsBridge.java
│   │   └── VectorPacketListener.java
│   ├── punish
│   │   └── PunishmentPipeline.java
│   ├── util
│   │   ├── AngleUtil.java
│   │   └── StatsUtil.java
│   └── violation
│       ├── ViolationManager.java
│       └── ViolationState.java
├── src/main/resources
│   ├── config.yml
│   └── plugin.yml
├── build.gradle.kts
└── settings.gradle.kts
```

## Core Design

- `Check` base class standardizes:
  - enable/disable
  - config-backed thresholds
  - buffered evidence -> VL conversion
  - decay
  - debug + punishment handoff
- `CheckManager` isolates check lifecycle and event fan-out.
- `PlayerData` tracks high-frequency combat telemetry:
  - rotation history with delta/acceleration
  - attack timeline and target switching
  - CPS windowing support
  - inventory click stream
  - totem and lethal-damage markers
- `PacketEventsBridge` bootstraps embedded PacketEvents runtime, ingests packet data, and drains into a main-thread queue each tick.
- Tick engine is centralized in `VectorGuardPlugin` for deterministic processing.

## First Working Check: Aimbot (v1)

`AimbotCheckV1` currently scores evidence from multiple independent signals:

- high yaw acceleration + immediate low aim error
- snap-to-target behavior within short windows
- suspiciously smooth high-speed rotation curves
- long-session sub-human alignment precision profile
- rapid multi-target switching under tight aim error
- high CPS + precision overlap

To reduce false positives:

- requires multi-signal agreement before failing
- includes ping gating
- excludes unstable movement contexts (elytra/riptide/vehicle/etc.)
- applies buffered VL accumulation rather than direct hard flags

## Added Combat Checks (Phase 2)

- `TriggerBotCheck`
  - Tracks alignment windows from ray-traced crosshair targets.
  - Correlates attack moment to alignment-entry tick.
  - Scores repeated near-zero reaction windows with low aim error.
- `AutoTotemCheck`
  - Uses lethal-damage and totem-pop windows.
  - Detects repeated ultra-fast offhand totem swaps.
  - Correlates with recent inventory click activity.
- `ReachCheck`
  - Eye-to-target-box distance validation.
  - Ping/sprint/target-motion leniency model.
  - Wall obstruction + wall reach handling.

## Punishment Pipeline

- Stages are config-driven:
  - flag (state update)
  - alert
  - setback (teleport to recent safe position)
  - punish (command execution)
- Cooldowns avoid alert/punish spam.

## Next Check Roadmap

### TriggerBotCheck

- Correlate `INTERACT_ENTITY` ATTACK timing with alignment entry window.
- Model reaction-delay distribution (human floor + variance).
- Score repeated near-zero delays with low jitter.

### AutoTotemCheck

- Use lethal-damage window markers + click-window packet timings.
- Detect repeated offhand swaps in sub-human windows (< configurable floor).
- Track consistency across many events, not single pops.

### ReachCheck (ray-trace)

- Maintain eye-position snapshots at attack tick boundaries.
- Ray trace attacker eye -> victim hitbox with interpolation compensation.
- Separate strict/lenient reach profiles for ping and sprint state.

## ML-Ready Extension Points

- Add feature emitters per check (`FeatureVector` DTOs) without changing detection API.
- Persist compact per-fight telemetry for offline model training.
- Keep real-time checks rule-based as a deterministic fallback.

## Runtime GUI Configuration

- `/vg gui` opens an inventory-based admin UI.
- Supports:
  - enabling/disabling checks
  - editing core check buffering/VL values
  - editing punishment VL stages
- Changes are written into `config.yml` and reloaded into runtime immediately.

## Movement Prediction Engine

```
movement/
├── MovementManager        Bukkit side: one tracker per player, per-tick server sampling
│                          (attributes, effects, states) with a transaction behind each change,
│                          setbacks, proxy version reports, dispatch to the movement checks
├── MovementTracker        Per player: candidate search, lag compensation, resync and grace
├── MovementPacket / PredictionResult
├── physics/               Platform-free and unit-tested
│   ├── PlayerPhysics      One vanilla client tick: aiStep, travel, move, collide (+ step-up)
│   ├── Region / BoxList   Blocks around the player, read once per packet into flat arrays
│   ├── PlayerState / MovementInput / PhysicsEnvironment / BlockKind / MathHelper
└── bukkit/
    ├── BukkitPhysicsWorld Block kinds and collision shapes, cached per block state
    └── EnvironmentSampler Attribute and effect values, looked up by key across versions
proxy/                     ProxyMessage (signed version report), Velocity and BungeeCord companions
check/movement/            PredictionCheck, GroundSpoofCheck
```

Flow per movement packet (main thread, in arrival order through the packet bridge):

1. Build the possible start states: acknowledged knockback must be applied; unacknowledged
   knockback, explosions and environment changes may or may not be; attacks may have slowed the player.
2. Read the surrounding blocks once into a `Region`. Skip judging (but keep tracking) in states the
   engine does not model yet.
3. Pass 1: the claimed sprint/sneak/item-use state with every input, likely input first, stopping
   at an exact match. Pass 2, only if nothing matched: sprint/sneak/item-use desyncs, the jump delay
   after idle ticks, and per-player client-version variants, which are adopted once they keep winning.
4. Report the closest prediction's offset. A failure near desynced blocks or collidable entities
   is not judged. After a failure the tracked velocity follows the client, so each tick's offset is
   only that tick's illegal movement.

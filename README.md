# VectorGuard

**Production-grade combat and movement anti-cheat for Paper servers.**

VectorGuard is a 100% server-side anti-cheat plugin for **combat and movement**. Combat checks use packet-level analysis, tick-based telemetry, and multi-signal detection; movement checks run on a prediction engine that re-simulates the client's physics for every movement packet.

The Paper plugin targets Minecraft 1.20.x, 1.21.x through 1.21.11, and 26.1–26.4. No client mod is required for detection.

---

## Product Overview

VectorGuard is designed to catch the most common PvP and movement exploits while staying light on performance and fair on legitimate players. Every check uses multiple independent signals (rotation, timing, movement, cooldown usage, and hit validation) and applies buffered violations with decay, so one-off spikes do not punish normal players. Ping-aware thresholds and packet-timing compensation reduce false positives for high-latency players.


Administrators get a fast response workflow: clickable in-game alerts with action buttons, a threat score that aggregates risk across checks, and a visual report command for quick evidence review. A built-in GUI lets staff adjust thresholds, toggle checks, and tune punishments without editing files or restarting the server. Alerts can also be mirrored to Discord for off-server monitoring.

VectorGuard ships as a single jar with no external dependencies. PacketEvents is embedded, and the plugin runs entirely server-side with no client mod required.

---

## What's New in 1.9.0

- **Prevention**: cheated hits, breaks, placements, inventory actions and bow shots are cancelled as they happen, not only punished. Reach, wall, out-of-view and multi-target hits are stopped per hit; aimbot, killaura, autoclicker and scaffold patterns stop that player's actions for a few seconds after a flag.

## What's New in 1.8.0

- **Movement checks** on a new prediction engine: every movement packet is re-simulated for each input the player could have pressed, with lag-compensated knockback, effects, attributes and teleports, on land, in water and lava, flying and gliding. Catches speed, fly, jesus, step, high jump, air strafe, no-slow, omni-sprint, fast-fall, elytra speed, anti-knockback and NoFall (whose fall damage is then applied).
- **World and packet checks**: FastBreak, Place (scaffold, air-place, reach-place) and BadPackets.
- **Instant setbacks** other players never see, **on/off switches** for alerts, setbacks and punishments (per check and global), and **strictness profiles** per permission group.
- **More GUI**: live flag feed, strictness profiles, personal alert settings, engine quick settings.
- **Proxy companion** for ViaVersion/ViaBackwards on Velocity or BungeeCord, so translated older clients are recognised.
- **Redesigned `/vg gui`** with a live dashboard and a Players view.

## What's New in 1.7.0

- **Fewer false positives**: Timer uses a time balance instead of packets per second, Velocity only judges knockback the client has acknowledged and could physically act on, and Sprint no longer flags sprint-jumping, turning or knockback.
- **Violation history** on disk with `/vg history`, including a short movement and rotation snapshot of each flag.
- **Bypass permissions and automatic exemptions** (join, teleport, respawn, world/gamemode change, low TPS, unstable connections), plus `/vg exempt`.
- **Per-check punishments**, per-world and per-gamemode control, and per-admin `/vg alerts`.
- **Config auto-update**, `/vg top`, Bukkit events for other plugins, and optional PlaceholderAPI placeholders.

See [CHANGELOG.md](CHANGELOG.md) for the full list.

---


## Features

### Detection Engine
- **26 checks** targeting combat automation and manipulation (including mace PvP, explosive PvP, bows, and combat inventory actions) and movement
- **Movement prediction engine** — the client's movement physics re-run server-side for every packet; legitimate movement matches to floating-point noise
- **Multi-signal compound detection** — each check combines multiple independent signals for high confidence
- **Buffered violation system** with configurable decay — prevents single-tick flukes from triggering punishments
- **Latency compensation** — all checks account for player ping to avoid false-flagging high-ping players, and skip evaluation while a connection's round trips are unstable
- **Tick-based analytics** with per-player position history and rotation profiling

### Admin Experience
- **Clickable chat alerts** with action buttons: `[TP]` `[VL]` `[DBG]` `[RPT]`
- **Threat score system** — composite 0–100% risk assessment across all checks
- **Visual threat reports** via `/vg report <player>`
- **Sound alerts** for online admins (configurable)
- **Discord webhook integration** for off-server monitoring
- **In-game GUI** for editing thresholds, toggling checks, and tuning punishments

### Architecture
- **100% server-side** — no client mod required
- **PacketEvents** embedded and shaded — zero external dependencies
- **Modular check system** — each check is independent and fully configurable
- **Performance profiler** built-in (`/vg profile`)
- **Multi-version support** — legacy and calendar-numbered Paper releases, with PacketEvents 2.15.0 embedded

---

## Checks

### Combat

| Check | Description |
|-------|-------------|
| **Aimbot** | Detects snap rotations, acceleration spikes, over-smooth curves, and precision patterns consistent with aim assistance |
| **TriggerBot** | Identifies automated attack timing with near-zero reaction delay after crosshair alignment |
| **AutoTotem** | Catches unrealistically fast offhand totem swaps during lethal damage windows |
| **Reach** | Eye-to-hitbox distance verification with ping, sprint, and movement leniency |
| **Velocity** | Detects Anti-Knockback. Only knockback from a melee or projectile hit is verified. A ping is sent right behind the velocity packet and travel is measured only after the client answers it, then compared with the least travel vanilla physics allows (ground friction, full input against the knockback). Walls, ceilings, liquids, cobwebs, ladders, vehicles, flight, creative and spectator are not judged |
| **Criticals** | Identifies fake critical hits via spoofed position packets (abnormal crit rate, ground-flag oscillation, tiny Y offsets) |
| **AutoClicker** | Catches robotic click patterns through timing variance analysis (stddev, CPS, coefficient of variation) |
| **KillAura** | Detects multi-target attacks, angle mismatch, wall attacks, and perfect cooldown abuse |
| **Sprint** | Identifies sustained backwards sprinting on the ground, judged from the client's own positions. Air ticks, ice, and the moments after a hit are not judged. KeepSprint and sprint-toggle signals are available but off by default |
| **MaceSpoof** | Detects spoofed fall-distance position packets for fake Mace smash damage (Criticals-Mace exploit) |
| **MaceNoFall** | Catches NoFall + Mace combos: players deal Mace fall-bonus damage but evade fall damage on landing |
| **MaceSwap** | Identifies automated weapon switching to Mace during falls (AttributeSwap / auto-swap patterns) |
| **CrystalAura** | Measures distinct server-observed crystal attacks. A rapid placement/attack pair only counts when the attacker placed that exact crystal. High attack rates require both a minimum number and a sufficient fraction of rapid pairs; extreme rates can flag independently. |
| **AnchorAura** | Experimental. Looks for rapid, regular respawn-anchor detonations attributed to a player's interaction with the exploding block. Off by default; alerts only when enabled. |
| **BedAura** | Experimental. Looks for rapid, regular bed detonations attributed to a player's interaction with either half of the same bed. Off by default; alerts only when enabled. |
| **BowManipulation** | Catches BowSpam and BowAimbot via charge variance analysis, fire rate, and abnormal hit rates at distance |
| **InventoryCleaner** | Identifies inhuman inventory manipulation speed (AutoTotem swaps, chest stealing, combat inventory use) |
| **AutoWeapon** | Detects automated weapon switching around attacks (pre-attack swap ratio, A→B→A swap-back patterns) |
| **HitboxExpand** | Catches expanded entity hitboxes via lateral offset analysis and edge-hit rate tracking |
| **AutoArmor** | Detects automated armor equipping during combat (rapid armor clicks, anti-break durability swaps) |

### Movement

Movement checks run on the prediction engine (see [Movement Engine](#movement-engine)).

| Check | Description |
|-------|-------------|
| **Prediction** | Simulates every input the player could have pressed and flags movement none of them explains: speed, fly, jesus, step, high jump, air strafe, no-slow, omni-sprint, fast-fall, elytra speed and anti-knockback. The flag names the likely cheat. Players are set back to the last ground position the engine verified |
| **GroundSpoof** | Flags an on-ground flag that contradicts verified movement: NoFall (claiming ground in mid-air) and denying ground while standing. The fall damage NoFall avoided is applied when the fall lands |

### World

| Check | Description |
|-------|-------------|
| **FastBreak** | Blocks broken faster than the player's tool, enchantments and effects allow, counted per server tick from the start of digging |
| **Place** | Impossible placements: beyond reach, against a face pointing away from the eye, without looking at the block, against air, fabricated cursor positions, too many in one tick. Catches scaffold, tower and air-place |

### Packet

| Check | Description |
|-------|-------------|
| **BadPackets** | Packets a vanilla client never sends: pitch beyond 90, invalid coordinates, attacking yourself, re-selecting the selected hotbar slot, switching on flight without permission |
| **Timer** | Detects game speed manipulation with a time balance: each movement packet earns 50 ms against the wall clock. Packets bunched after jitter only repay the delay; a surplus that stays above the tolerance is flagged. The balance resets on join, teleport, world and gamemode change, respawn and server lag spikes |

---

## Requirements

- **Java 21** for Paper 1.20.x–1.21.x; **Java 25** for Paper 26.x
- **Paper**. Startup smoke-tested on 1.20.1, 1.21.4, 1.21.11, 26.1.2, 26.2, 26.3, and 26.4 (Alpha). This does not certify every check in live PvP or every Paper fork.
- No external dependencies — PacketEvents is embedded
- Optional: PlaceholderAPI for placeholders

---

## Building from source

Install JDK 21 and JDK 25 (for the Velocity companion). Run `./gradlew clean build`
or `gradlew.bat clean build` on Windows. Use `build/libs/VectorGuard-<version>.jar`
for deployment, not the `-dev` or `-sources` jar.

## Installation

1. Download `VectorGuard-x.y.z.jar`
2. Place it in your server's `plugins/` folder
3. Start or restart the server
4. Edit `plugins/VectorGuard/config.yml` to customize thresholds
5. Use `/vg reload` to apply changes without restarting

When you update the plugin, settings added by the new version are merged into your existing `config.yml` and `messages.yml` on the next startup. Your values are kept, the previous file is saved as `config.yml.<date>.bak`, and the console lists what was added.


---

## Commands

| Command | Description |
|---------|-------------|
| `/vg reload` | Reload configuration |
| `/vg debug <player\|*>` | Toggle debug output for a player (or all) |
| `/vg vl <player>` | View violation levels |
| `/vg report <player>` | Generate a visual threat report |
| `/vg gui` | Open the control panel: dashboard, checks, players, recent flags, prevention, strictness profiles, punishments, settings |
| `/vg profile [seconds]` | Run performance profiler |
| `/vg alerts [on\|off\|min <vl>]` | Mute or unmute your own alerts, or only receive alerts from a minimum VL (needs `vectorguard.alert`; saved per admin) |
| `/vg exempt <player> [minutes]` | Exempt a player from all checks for a while (default 10 minutes; survives relogs, not restarts) |
| `/vg exempt remove <player>` / `/vg exempt list` | End an exemption early / list active exemptions |
| `/vg top [n]` | Rank online players by current threat score |
| `/vg history <player> [page]` | List recorded flags, newest first (works for offline players) |
| `/vg history <player> #<entry>` | Show one recorded flag in full |

---

## Permissions

| Permission | Default | Description |
|------------|---------|-------------|
| `vectorguard.admin` | op | All `/vg` commands and the `/vg gui` control panel |
| `vectorguard.alert` | op | Receive cheat alerts (chat, sound, action buttons); `/vg alerts` |
| `vectorguard.debug.view` | op | See `/vg debug` output, including movement near-misses and prevented actions |
| `vectorguard.report` | true | Use `/vg report <player>` |
| `vectorguard.bypass` | false | Exempt from every check and from prevention |
| `vectorguard.bypass.<check-id>` | false | Exempt from one check, e.g. `vectorguard.bypass.reach` |
| `vectorguard.strictness.<profile>` | false | Use a strictness profile from `strictness.profiles` (`strict`, `lenient`, or your own) |

The bypass nodes default to false even for ops, but a permissions plugin that grants `*` also grants
them: give staff `vectorguard.bypass false` explicitly if they should still be checked.

Check ids for `vectorguard.bypass.<check-id>`:
`aimbot-v1`, `triggerbot`, `autototem`, `reach`, `velocity`, `criticals`, `autoclicker`, `killaura`,
`sprint`, `mace-spoof`, `mace-nofall`, `mace-swap`, `crystal-aura`, `anchor-aura`, `bed-aura`,
`bow-manipulation`, `inventory-cleaner`, `auto-weapon`, `hitbox-expand`, `auto-armor`, `prediction`,
`groundspoof`, `fastbreak`, `place`, `badpackets`, `timer`.

### LuckPerms examples

Staff who see alerts and use the panel, but are still checked:
```
/lp group staff permission set vectorguard.admin true
/lp group staff permission set vectorguard.alert true
/lp group staff permission set vectorguard.debug.view true
/lp group staff permission set vectorguard.bypass false
```

Stricter checks for one group, more lenient for another:
```
/lp group minehut permission set vectorguard.strictness.strict true
/lp group bedrock permission set vectorguard.strictness.lenient true
```

A player the movement checks should leave alone (e.g. a build team member flying with a plugin):
```
/lp user Name permission set vectorguard.bypass.prediction true
/lp user Name permission set vectorguard.bypass.groundspoof true
```

---

## Configuration

All settings are in `plugins/VectorGuard/config.yml`.

### Check Configuration
Each check has:
- `enabled` — toggle the check on/off
- `buffer-threshold` — buffer must exceed this to flag
- `buffer-decay-per-tick` — buffer decreases each tick
- `vl-per-breach` — violation level added per flag
- `vl-decay-per-tick` — VL decreases each tick
- `thresholds.*` — check-specific tuning values

### Punishment Stages
```yaml
punishments:
  alert-vl: 2.5      # Send alert to admins
  setback-vl: 6.0     # Teleport player to last safe position
  punish-vl: 12.0     # Execute punishment command
  punish-command: "kick %player% Unfair combat behavior detected by VectorGuard."
```
`punish-command` takes one command or a list, with `%player%`, `%check%` and `%vl%`.

Any check can override these values in its own `punishments` section. Keys it leaves out fall back to the global ones:
```yaml
checks:
  combat:
    reach:
      punishments:
        punish-vl: 20.0
        punish-command:
          - "kick %player% Reach (%vl%)"
          - "broadcast %player% was removed by %check%"
```
In the GUI, open a check's detail page and click the axe to create, edit or (shift-click) remove its override.

### Worlds and Gamemodes
```yaml
worlds:
  mode: exclude        # exclude: skip the listed worlds; include: check only the listed worlds
  list: [minigames]
gamemodes:             # empty list = all gamemodes
  - SURVIVAL
  - ADVENTURE
```
Any check can override `worlds` or `gamemodes` in its own section; the other key keeps the global value:
```yaml
checks:
  combat:
    reach:
      worlds:
        mode: include
        list: [pvp_arena]
```

### Exemptions
Every check passes through one gate that applies bypass permissions, short exemptions and a low-TPS pause
(only for checks that measure time with server ticks; movement, packet and placement checks keep running).
```yaml
exemptions:
  bedrock-bypass: true     # skip checks and prevention for confirmed Bedrock players
  bypass-permission: true   # honor vectorguard.bypass and vectorguard.bypass.<check-id>
  join-ms: 3000             # skip all checks this long after joining (0 disables)
  teleport-ms: 1000         # ender pearls and chorus fruit are not exempted
  respawn-ms: 2000
  world-change-ms: 2000
  gamemode-change-ms: 1000
  min-tps: 17.0             # below this TPS, pause tick-timed checks (Timer, FastBreak, combat); movement keeps running
  lag-spike-ms: 250         # a longer server tick resets Timer and Velocity tracking
```

### Bedrock players (Geyser / Floodgate)

With `exemptions.bedrock-bypass: true` (default), Bedrock players identified by
Floodgate or Geyser-Spigot on this Paper server skip all VectorGuard checks,
setbacks, action cancellation and punishments. Set it to `false` and run `/vg reload`
to check them again. Identification runs on join and reload.

If Geyser runs on a proxy, install Floodgate on the proxy and each Paper backend,
enable `send-floodgate-data: true` in the proxy's Floodgate config and use the same
Floodgate `key.pem` on the backends. Keep that key private. If neither backend API
confirms a Bedrock session, normal checks apply regardless of the player's name.

### Connection Stability
VectorGuard sends each player a small vanilla ping packet every second (no plugin channel, nothing for the client to install) and tracks the round trips. Ping-sensitive checks skip evaluation while the connection is unstable, in addition to their own `ping-cutoff-ms`.
```yaml
latency:
  enabled: true
  probe-interval-ticks: 20
  max-jitter-ms: 50        # smoothed change between consecutive round trips
  spike-ms: 150            # a round trip this much slower than the last starts the hold
  stall-ms: 1500           # a ping unanswered this long means the connection is stalled
  unstable-hold-ms: 3000
```

### Console Logging
```yaml
logging:
  console-all-flags: false    # print every flag (noisy)
  console-alert-flags: true   # print flags once the VL reaches that check's alert-vl
  console-alerts: true        # print the alert line
```
Every flag is written to the history regardless of these settings.

### Violation History
Every flag is appended to `plugins/VectorGuard/history/<uuid>.jsonl`, one JSON object per line, on a background thread:
```json
{"time":1765390000000,"uuid":"…","name":"Steve","check":"reach","evidence":1.250,"vl":3.500,"ping":42,"details":"…"}
```
```yaml
history:
  enabled: true
  retention-days: 30   # older entries are removed at startup and daily (0 keeps everything)
  page-size: 10
  snapshot-ticks: 60   # rotation deltas and positions stored with each flag (max 60 = 3 s, 0 = none)
```
Each entry also stores a compact snapshot of the seconds before the flag (at most 3000 characters). `/vg history <player> #<entry>` shows it: every rotation as `tick:dYaw/dPitch` and every position as `tick:dx,dy,dz` relative to the player's position at the flag, with a summary line for each.

Names are resolved from `history/names.properties` and the server's user cache, so lookups never contact Mojang.

### Discord Webhooks
```yaml
notifications:
  discord:
    enabled: true
    webhook-url: "https://discord.com/api/webhooks/..."
    min-vl: 5.0
    cooldown-ms: 10000
```

### Admin Alerts
```yaml
notifications:
  admin:
    sound-enabled: true
    clickable-actions: true
    show-threat-score: true
```

---

## PlaceholderAPI

If [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) is installed, VectorGuard registers these placeholders. It is optional; VectorGuard runs the same without it.

| Placeholder | Value |
|-------------|-------|
| `%vectorguard_threat%` | Threat score, 0–100 |
| `%vectorguard_total_vl%` | Sum of the player's violation levels |
| `%vectorguard_vl_<check-id>%` | Violation level for one check, e.g. `%vectorguard_vl_reach%` |

Violation levels are kept in memory while the player is online, so offline players read as 0.

---

## Developer API

VectorGuard fires two Bukkit events, both on the main thread. Add `softdepend: [VectorGuard]` to your `plugin.yml` and listen like any other event.

| Event | When | Cancellable |
|-------|------|-------------|
| `dev.vectorguard.api.event.VectorGuardFlagEvent` | After a check flagged a player and the flag was recorded (VL already updated) | No |
| `dev.vectorguard.api.event.VectorGuardPunishEvent` | Right before the punish commands run | Yes. Cancelling skips the commands; the punish cooldown still applies |

```java
@EventHandler
public void onFlag(VectorGuardFlagEvent event) {
    // event.getPlayer(), getCheckId(), getCheckName(), getCategory(),
    // getEvidence(), getViolationLevel(), getDetails(), isAlertOnly()
}

@EventHandler
public void onPunish(VectorGuardPunishEvent event) {
    if (event.getPlayer().hasPermission("myserver.trusted")) {
        event.setCancelled(true);
        return;
    }
    event.getCommands().add("say " + event.getPlayer().getName() + " was removed");
}
```

---

## Movement Engine

For every movement packet, the engine re-runs the client's tick (input, jump, friction, air control,
collision with step-up, sneaking edges, ladders, slime, beds, ice, soul sand, honey, water and lava
with currents and swimming, bubble columns, cobwebs, berry bushes, powder snow, scaffolding, creative
flight, elytra with fireworks, effects and attributes)
for each input the player could have pressed, and keeps the prediction closest to the reported
position. A vanilla client matches to about 1.0E-7 blocks; the `offset-threshold` is 0.001.

- **Lag compensation.** Knockback, explosions, attribute and effect changes and teleports reach the
  client one round trip later, so a ping is sent behind each change and both states are accepted until
  the client answers it.
- **Cost.** The blocks around the player are read once per packet, the likely input (the client's own
  input packet on 1.21.2+, else the last tick's) is tried first, and the search stops at an exact match.
  The dashboard in `/vg gui` shows the running cost per packet.
- **Not judged** (tracked, so judging resumes cleanly afterwards): vehicles, riptide, moving pistons,
  big dripleaf, shulker boxes, players pushed by entities, and blocks that changed near the player
  within the last round trip.
- **Client versions.** Clients from 1.20 are judged; older ones are not. Physics differences between
  versions are set from the client version and learned per player.
- **Checking it on your server.** `/vg debug <player>` also prints near-misses (offsets above float
  noise that did not flag). On a legitimate player these should stay near 0.

### Proxies with ViaVersion / ViaBackwards

With Via on Velocity or BungeeCord, every client looks like the server's own version to the backend,
so a translated 1.20 or 1.8 client would be judged with the wrong physics. Install the companion:

1. Put the **same VectorGuard jar** in the proxy's `plugins/` folder and start it. It writes
   `vectorguard-proxy.properties` with a random `secret` (in `plugins/vectorguard/` on Velocity,
   `plugins/VectorGuard/` on BungeeCord).
2. On every backend set `proxy.companion: true` and `proxy.secret: <that secret>`, then `/vg reload`.

The proxy reports each player's real version (from ViaVersion's API when it is installed there) in a
signed message; clients cannot send on that channel, and a message with a wrong signature is rejected
and logged. A backend behind a proxy without the companion logs a warning at startup.

### Strictness profiles

Players with `vectorguard.strictness.<name>` use that profile from `strictness.profiles` (the first match
wins). A profile scales the evidence each flag adds, the alert/setback/punish VLs and the movement
tolerance. For example, stricter checks for one group:

```
/lp group minehut permission set vectorguard.strictness.strict true
```

---

## GUI Config Editor

Run `/vg gui` to open the control panel:
- **Dashboard** with TPS, checks enabled, and the movement engine's players judged and cost per packet
- **Checks by category** with descriptions, current violators, enable/disable-all, and per-check settings
  (buffer, VL, thresholds, and its own punishment ladder)
- **Players** sorted by threat score, with client version, movement status and top VLs; open one to
  teleport, view history or a report, toggle debug, exempt for 5 minutes, or clear violations
- **Punishments** and **Settings** (movement engine, exemptions, latency, worlds, history, logging,
  notifications)
- Left/right click changes a number, shift for bigger steps, Q resets it to the default. Numbers and
  toggles apply immediately; lists and text are edited in `config.yml` followed by `/vg reload`

---

## FAQ

**Q: Does this require players to install anything?**
A: No. VectorGuard is 100% server-side.

**Q: Is PacketEvents required as a separate plugin?**
A: No. PacketEvents is embedded inside the VectorGuard jar.

**Q: Does it work with Purpur/Pufferfish/other Paper forks?**
A: It may work on compatible forks, but only Paper is covered by the smoke tests above.

**Q: Will it conflict with other anti-cheats?**
A: VectorGuard now covers combat and movement, so running it next to another anti-cheat gives duplicate flags and fighting setbacks. Disable the overlapping checks in one of them.

**Q: How do I reduce false positives?**
A: Increase the `buffer-threshold` and `ping-cutoff-ms` values for checks that are flagging incorrectly. The defaults are tuned conservatively.

---

## Credits

**Created by Mr. Dev**

---

## License

Copyright (c) 2026 NeonDev.

VectorGuard is licensed under the [GNU General Public License, version 3](LICENSE)
(`GPL-3.0-only`). It includes [PacketEvents](https://github.com/retrooper/packetevents).


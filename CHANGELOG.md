# Changelog

All notable changes to VectorGuard will be documented in this file.

---

## [1.9.6]

- Added `exemptions.bedrock-bypass` (default true) for Bedrock sessions identified by Floodgate or Geyser on Paper. Covers checks, movement prediction and active prevention.
- Released VectorGuard under the GNU GPL v3.0.

## [1.9.5]

### Fixed
- Other players could still see a cheated move: when a flag also reached the punish VL inside the setback cooldown, the player was kicked without being set back, and Paper sends a kicked player's last position to everyone before removing it. A movement check now always undoes the move before punishing.

### Changed
- Illegal moves are rejected before the server accepts them. When Paper handles a movement packet (PlayerMoveEvent), VectorGuard judges it right there and cancels the event if it fails, so Paper puts the player back and the illegal position is never stored or sent to anyone. Small moves Paper does not fire the event for are still set back in the same tick, before positions are sent.

## [1.9.4]

### Fixed
- One failed movement could set a player back twice in the same tick (the instant setback and the VL ladder's), sending the client two teleports in a row. One setback per player per tick now.

### Changed
- Prediction flags include what the client did against the prediction: actual and predicted movement, the start velocity and the packets since the last teleport.

## [1.9.3]

### Fixed
- Ender pearls failed Prediction and were set back to where they were thrown (since 1.9.1). A pearl teleport keeps the player's velocity, which the engine cannot know, but 1.9.1 judged the first tick after every teleport with zero velocity. Immediate judging now applies only after VectorGuard's own setbacks (zero velocity, known exactly); pearls, /tp and other plugins' teleports get the normal grace while the velocity is learned.

## [1.9.2]

### Fixed
- Low server TPS no longer pauses the checks that judge each packet on its own (Prediction, GroundSpoof, Place, BadPackets): a lagging server let cheaters move freely exactly when it was struggling. Checks that measure time with server ticks (Timer, FastBreak, combat timing) still pause below `exemptions.min-tps`.
- Prevention (cancelling reach, wall, out-of-view and multi-target hits, invalid placements) also keeps running at low TPS.
- Server lag spikes no longer reset the movement engine, which left every player unjudged for a few packets after each spike.

## [1.9.1]

### Fixed
- Other players could see a fly cheat before its setback. Movement setbacks are now instant from `instant-setback-offset` (0.03 blocks; replaces `immediate-setback-offset`, whose old value of 0.5 stayed in existing configs and let typical fly speeds through to the slower VL setback). The failed move is undone in the same server tick, before the position is sent to anyone else.
- Movement right after a teleport or setback is judged immediately instead of after 3 grace packets, which let fly cheats move between setbacks.
- Standing near another player no longer suspends movement judging; it adds 0.1 blocks of tolerance for being pushed. Desynced blocks only excuse offsets under 1.5 blocks.

## [1.9.0]

### Added
- Prevention: cheated actions are stopped while the server handles them instead of only being punished afterwards (`prevention:` section, all switches in `/vg gui` → Prevention).
  - Hits are cancelled when they are beyond reach (compensated for ping and the victim's position on the attacker's screen), through walls, at targets further than `max-attack-angle` from the look (KillAura), or on a second entity in the same client tick (multi-aura).
  - Critical hits are brought back to normal damage when the movement engine knows the attacker is not falling, and mace smashes from a fall the engine did not see are cancelled.
  - While KillAura, Aimbot, TriggerBot, AutoClicker, Reach, HitboxExpand, Criticals or the mace checks flagged a player recently (`prevent-vl`, `window-ms`), their hits are cancelled (or scaled by `damage-multiplier`); the same for crystal hits after CrystalAura, bow shots after BowManipulation, and inventory clicks and hand swaps after InventoryCleaner, AutoArmor or AutoTotem.
  - Blocks broken before their break time stay; placements too far, against a face pointing away or against air are cancelled; blocks placed without looking at them are taken back and the item returned; all placements are cancelled while Place flagged recently.
  - Timer sets back by default.
- The GUI shows how many actions of each kind were stopped.

### Changed
- FastBreak follows the server's own dig start and break events, so a break can be cancelled before the block is gone.

## [1.8.0]

### Added
- Movement prediction engine. For every movement packet the server re-runs the client's movement physics (input, jump, friction, air control, collision with step-up, sneaking edges, ladders, slime, beds, ice, soul sand, honey, effects and attributes) for each input the player could have pressed, and keeps the prediction closest to the reported position. Knockback, explosions, attribute and effect changes and teleports are lag-compensated with transactions: both the old and the new state are accepted until the client has answered the ping sent behind the change. Configured in the new `movement-engine:` section.
- `Prediction` check (`checks.movement.prediction`): flags movement no legitimate input explains (speed, fly, step, high jump, air strafe, no-slow, omni-sprint, fast-fall, anti-knockback), names the likely cheat in the flag details, and sets the player back to the last position the engine verified on the ground. Offsets at least `immediate-setback-offset` are set back at once.
- `GroundSpoof` check (`checks.movement.groundspoof`): flags an on-ground flag that contradicts verified movement (NoFall, and denying ground while standing). When a fall the client spoofed lands, the fall damage it avoided is applied (`apply-fall-damage`), with armor, Feather Falling and effects counted.
- The engine models water and lava (currents, swimming, sprint-swimming, depth strider, dolphin's grace, jumping out onto ledges), bubble columns, cobwebs, sweet berry bushes, powder snow (with and without leather boots), honey sliding, scaffolding, creative flight and elytra gliding with firework boosts. Jesus, unauthorized flight and elytra speed are caught by Prediction.
- Clients from 1.20 are judged (previously 1.21); 1.20.x physics differences (step-up, sneak edges, jump) are set from the client version and learned per player.
- `BadPackets` check (`checks.packet.badpackets`): pitch beyond 90, invalid coordinates, attacking yourself, re-selecting the selected hotbar slot, switching on flight without permission.
- `FastBreak` check (`checks.world.fastbreak`): blocks broken faster than the tool, enchantments and effects allow, counted per server tick like vanilla's own validation but requiring the full break time (vanilla accepts 70%).
- `Place` check (`checks.world.place`): placements beyond reach, against a face pointing away from the eye, without looking at the block, against air, with a fabricated cursor, or too many in one tick. Judged with the rotation of the client's next movement packet, the one its crosshair used.
- Proxy companion for ViaVersion/ViaBackwards on Velocity or BungeeCord. The same jar loads on the proxy, writes a random secret to `vectorguard-proxy.properties` and reports each player's real client version to the backend, signed with HMAC-SHA256; clients cannot send on that channel. Backends read it with the new `proxy.companion` and `proxy.secret` settings and only judge movement once the version is known. A backend behind a proxy without the companion logs a warning at startup.
- The engine learns small client-version differences per player (trigonometry tables, velocity zeroing, pre-1.21 step-up, the pre-1.18.2 0.03 position threshold), so clients translated by ViaFabricPlus or a proxy are predicted with the right physics. Clients older than 1.21 are not judged by the movement checks.
- With `/vg debug <player>` on, Prediction also reports near-misses (offsets above float noise that did not flag), to verify on a live server that legitimate movement predicts to ~0.
- Instant setbacks: Prediction failures above `immediate-setback-offset` (now 0.1 blocks) are set back within the same server tick, before the server sends the position to other players, so they never see the illegal move.
- Switches to turn actions off rather than only raising VLs: per check `alert-only`, `setback` and `punish`, and global `punishments.alerts-enabled`, `setbacks-enabled` and `punish-enabled`. All in the GUI.
- Strictness profiles (`strictness.profiles`): players with `vectorguard.strictness.<name>` (e.g. a LuckPerms group) get scaled evidence, VL thresholds and movement tolerance. Ships with `strict` and `lenient`; profiles can be added, edited and deleted in the GUI.
- GUI: a live Recent flags feed, a Strictness profiles page, a My alerts page (mute, minimum VL, debug on yourself, debug everyone), an Engine & setbacks quick-settings page, alert-only/setback/punish switches and "reset VLs" on every check, per-check VL reset and 5/30-minute or ended exemptions on the player page, and the player's strictness profile and exemption shown.
- New `world` check category, shown as its own tile in the GUI.
- Redesigned `/vg gui`: a live dashboard (TPS, checks enabled, players judged by the movement engine and its cost per packet), checks by category with icons, descriptions, current violators and enable/disable-all, paging everywhere, a Players view sorted by threat score (client version, movement status, top VLs) with teleport, history, report, debug, 5-minute exempt and clear-VL actions, readable setting names with their defaults, and Q to reset a value to its default.

### Changed
- Setbacks go to the last ground position the movement engine verified for players it tracks, instead of the last position the client claimed to be on the ground.
- VectorGuard's own movement setbacks no longer grant the 1-second teleport exemption.
- Setbacks are on by default only for movement checks; combat, inventory and world checks alert and punish but no longer teleport the player.
- GroundSpoof only flags when the world confirms it: claiming ground needs a real fall with nothing under the feet, denying ground needs a block right there, and nothing is judged right after a teleport or setback. Fixes flags while standing still.
- Place skips placements around teleports and setbacks (fixes "far" flags right after being set back).
- Transaction ids now stay in a negative 16-bit range, so pings survive ViaVersion's translation for pre-1.17 clients (knockback acknowledgements and latency tracking work for them again).

---

## [1.7.0]

### Added
- `vectorguard.bypass` exempts a player from every check, and `vectorguard.bypass.<check-id>` from one check. Both default to false, including for ops. They are applied in one central place that every check passes through.
- New `exemptions:` section. All checks are skipped for a short time after join, teleport, respawn, world change and gamemode change, and paused while the server's average TPS is below `min-tps`. Ender pearl and chorus fruit teleports are not exempted. A server tick longer than `lag-spike-ms` resets Timer and Velocity tracking.
- Violation history. Every flag (time, player, check, evidence, VL, ping, details) is appended to `plugins/VectorGuard/history/<uuid>.jsonl` on a background thread. Entries older than `history.retention-days` are removed at startup and once a day. `/vg history <player> [page]` lists flags newest first and works for offline players; `/vg history <player> #<entry>` shows one flag in full. Names are resolved from a local index and the server's user cache, never from Mojang.
- Config auto-update. `config.yml` now has a `config-version`. On startup, settings that are missing from the server's `config.yml` and `messages.yml` are added from the plugin's defaults, with their comments; existing values are never changed. The previous file is kept as `<name>.<date>.bak` and the added settings are logged. Files with invalid YAML are left untouched.
- Per-check punishments. `checks.<category>.<id>.punishments` can override `alert-vl`, `setback-vl`, `punish-vl` and `punish-command`; keys it leaves out use the global `punishments.*` values, so existing configs behave exactly as before. `punish-command` accepts one command or a list (globally too), with `%player%`, `%check%` and `%vl%`. The check detail page in the GUI creates, edits and removes the override.
- Bukkit events for other plugins: `VectorGuardFlagEvent` after each recorded flag, and the cancellable `VectorGuardPunishEvent` right before the punish commands run (its command list can be changed). Both fire on the main thread.
- New `logging:` section. By default a flag is printed to the console only once the player's VL for that check reaches its alert threshold (`console-alert-flags`); `console-all-flags` restores printing every flag and `console-alerts` controls the alert line. History still records every flag.
- Per-world and per-gamemode control. `worlds` (`mode: include|exclude` plus `list`) and `gamemodes` set where checks run, and any check can override either in its own section. By default checks run in every world, in survival and adventure only.
- `/vg alerts [on|off|min <vl>]` lets each admin with `vectorguard.alert` mute their own alerts or only receive those from a minimum VL. Settings are kept per admin in `alerts.yml` across restarts and apply to chat alerts, sounds and action buttons.
- `/vg exempt <player> [minutes]` exempts a player from every check (default 10 minutes, at most 7 days) through the same gate as the automatic exemptions; it expires on its own and survives relogs, but not a restart. `/vg exempt remove <player>` ends it early and `/vg exempt list` shows the active ones.
- `/vg top [n]` ranks online players by threat score (default 10, at most 50), computed from their current violation levels.
- History entries carry a compact snapshot of the last `history.snapshot-ticks` (up to 3 seconds) of rotation deltas and positions, capped at 3000 characters per flag. `/vg history <player> #<entry>` shows it with a short summary (largest and mean yaw change, air ticks, horizontal path). Position history now covers 3 seconds instead of 2.
- Optional PlaceholderAPI support (soft dependency; VectorGuard loads normally without it): `%vectorguard_threat%`, `%vectorguard_total_vl%` and `%vectorguard_vl_<check-id>%`.
- Connection stability gate. A small vanilla ping is sent to each player every second (`latency.probe-interval-ticks`) and its round trips are tracked with the Velocity knockback acknowledgements. While the round-trip jitter exceeds `max-jitter-ms`, after a sudden spike, or while a ping stays unanswered (a stalled connection or throttled client), every ping-sensitive check skips evaluation in addition to its own `ping-cutoff-ms`, and Timer discards the surplus collected meanwhile. Configured in the new `latency:` section.
- The admin GUI has a generic settings editor for the new config sections. Numbers and toggles apply immediately without a restart. The per-check thresholds editor can now also toggle on/off thresholds.

### Changed
- Checks now run only in survival and adventure by default (`gamemodes:`). Add `CREATIVE` or `SPECTATOR`, or leave the list empty, to check every gamemode.
- The console is quieter by default: a flag is printed only once the VL for that check reaches its alert threshold. Set `logging.console-all-flags: true` for the previous behaviour.
- The Sprint KeepSprint and sprint-toggle signals are off by default.
- The bypass permissions default to false even for ops; a permissions plugin that grants `*` includes them.

### Fixed
- Timer no longer flags packets that arrive bunched after network jitter. The per-second packet count is replaced by a time balance: each movement packet earns 50 ms against the wall clock, a stall followed by a burst nets zero, and only a surplus that stays above `tolerance-ms` for `sustain-ms` is flagged. The balance resets on join, teleport (after the client confirms it), world change, gamemode change, respawn and server lag spikes. New thresholds: `tolerance-ms`, `sustain-ms`, `max-bank-ms`, `lag-credit-ms`; the old packet-rate thresholds are no longer read.
- Velocity no longer flags players who were not able to move. It used to treat every velocity packet as knockback and judge the position after a fixed 10 ticks, so a client that had not processed the knockback yet (for example a throttled background window), velocity from other plugins or setbacks, and the landing after the knockback jump all looked like Anti-KB. Now only knockback right after a melee or projectile hit is verified, a ping is sent behind the velocity packet and travel is measured only after the client answers it, and the result is compared with the least travel vanilla physics allows, including drag and a player pushing against the knockback. Axes blocked by walls or a ceiling are not judged, nor are liquids, cobwebs, powder snow, honey, ladders, vehicles, flying, gliding, creative and spectator. Shield-blocked hits are ignored. New thresholds: `min-expected-displacement`, `max-opposing-accel`, `measure-ticks`, `ack-timeout-ticks`; `confirm-window-ticks`, `horizontal-weight` and `vertical-weight` are no longer read. With debug on, passed knockbacks are also printed with their measured and expected travel.
- Sprint no longer flags sprint-jumping and turning, or being knocked back while facing the attacker. Backwards sprint read the server-side velocity, which for players mostly holds the last knockback. It now uses the client's own positions, judges ground ticks only, needs `backwards-ticks-required` consecutive ticks, and skips ice, slime and the `damage-exempt-ms` after a hit. The KeepSprint signal counted lifetime attacks; it now counts attacks in the last five seconds. KeepSprint and the sprint-toggle signal match vanilla sprint resets and W-tapping, so both are off by default (`keep-sprint-enabled`, `toggle-pattern-enabled`).

---

## [1.5.4]

### Fixed
- Toggling a check or changing a value in the admin GUI now sticks. The change was written in memory and then discarded by a config reload from disk. GUI edits also no longer reset debug mode.
- Timer evaluated the same one-second packet-rate sample on every tick, so a single lag spike could add evidence about 20 times. Each sample is now evaluated once.
- Sweep attacks and thorns damage no longer count as the player's own attacks, which caused KillAura multi-target flags.
- Reach no longer evaluates creative or spectator players.
- HitboxExpand measures the aim offset horizontally only. Aiming at the head or legs was counted as an edge hit.
- AutoWeapon reads the slot that was actually left, and detects the swap-back when it happens instead of before the attack.
- Only arrows count toward the bow hit rate; snowballs, tridents and similar projectiles no longer inflate it.
- A zero `buffer-threshold` in the config no longer overflows the violation counter.
- `/vg profile` shows the result of a finished run instead of starting a new one.

### Removed
- Item duplication actions on the plugin channel, including one that did not check permissions, together with the `testing.inventory-copy-enabled` option and the `vectorguard.test.copy` permission. Servers on earlier releases should update.
- The optional Fabric client mod and the `vectorguard:private` plugin channel it used. VectorGuard is fully server-side.

---

## [1.5.0]

### Added
- AnchorAura and BedAura monitor repeated, server-confirmed detonations. Both are off by default and alert-only.
- Paper 26.x version recognition and target-specific optional Fabric client builds.

### Changed
- CrystalAura now receives actual crystal events and verifies rapid placement/attack pairs by crystal identity.
- Updated embedded PacketEvents to 2.15.0 and added the dedicated modern attack-packet path.
- Retired the unrestricted inventory action; its replacement is disabled unless the server explicitly enables it and the player has the test permission.

---

## [1.4.0]

### Added
- New `vectorguard.report` permission — the `/vg report <player>` command is now available to all players by default, not just operators. This lets regular players generate threat reports on suspected cheaters.

### Changed
- `/vg report` no longer requires `vectorguard.admin`; it uses its own `vectorguard.report` permission (default: `true`).
- Tab completion for `/vg` now shows only commands the sender has permission to use. Players without `vectorguard.admin` will only see `report` if they have `vectorguard.report`.

---

## [1.3.0]

- Initial public release with 19 combat checks, buffered VL system, admin GUI, Discord webhooks, and performance profiler.

# Server Balance

🇷🇧 [Русская версия](README.md)

A server-side balance mod for **Minecraft 26.4.1 / NeoForge 26.4.1.x** (Java 25).

12 independent modules that rebalance vanilla survival: death and respawn become
more expensive, potions are no longer a cure-all, elytra flight demands caution,
and the beacon turns into a multi-purpose altar.

Every parameter is configurable by admins on the fly — via the `/sbalance`
command or the `serverbalance.json` file (created on first launch; each parameter
inside carries a "default / allowed values" description).

## Modules

| Module | What it changes |
|--------|-----------------|
| `respawn` | Respawn sickness: debuffs after respawning |
| `death_wear` | Equipment durability loss on death |
| `totem` | Totem sickness: the price of the immortality totem |
| `shield` | Shields: reduced absorption, upgrades, parrying |
| `sleep` | Sleep restrictions |
| `elytra` | Elytra: rain damage under open sky, thunderstorms, fatigue after long flights, firework cooldown |
| `alchemy` | Brewing: toxicity from frequent potion drinking, mixed potions, oils |
| `bosses` | Boss anti-farm |
| `drops` | Iron golem and zombified piglin drops — only when killed by a player |
| `mending` | Mending: vanilla enchantment removed + repair potion brewed from phantom membrane |
| `beacon` | Beacon: extra potion slot activated via the Done button |
| `nether` | Nether danger at high altitude |

Also (no config, always enabled): crafting of **stairs, fences, gates, buttons
and pressure plates** is removed from the crafting table (including wooden and
wool ones) — all of it is crafted on the stonecutter, renamed to the
**"Stationary Saw"**. From 1 block: 3 fences, 6 buttons, 4 pressure plates,
1 gate, 1 stair.

## Key mechanics

- **Beacon with potion.** The beacon GUI has an extra slot (green frame,
  "Potion" label, remaining-time timer). The potion is only "drunk" after
  pressing the Done button, and only if the pyramid is fully built;
  otherwise the bottle stays untouched. Potions with the Instant Damage
  effect are forbidden in the beacon. Positive effects apply to friendly
  entities, negative effects — to hostile ones.
- **Toxicity.** Every potion drunk adds toxicity; exceeding the limit
  applies strong debuffs. Toxicity decays over time.
- **Elytra in the rain.** Under open sky in rain, elytra lose durability
  (with a sound notification); in a thunderstorm, lightning strikes.
  Flight is not interrupted.
- **Mending without the enchantment.** The vanilla "Mending" enchantment is
  removed; in its place — a repair potion brewed from phantom membrane.
- **Nether at altitude.** In the Nether, above a configurable height, danger
  applies: building ban, health clamping and nausea.

## Commands

```
/sbalance [status]                   — module status
/sbalance list                       — list all modules
/sbalance show <module> [key]        — current values
/sbalance set <module> <key> <value>
/sbalance toggle <module>            — enable/disable module
/sbalance reset <module> [key]       — default values
/sbalance reload                     — re-read serverbalance.json
```

Alias: `/sbal`. Operator level (2+) required.

## Building

JDK 25 required.

```bash
./gradlew build
# result: build/libs/serverbalance-1.0.2.jar
```

## Installation

1. NeoForge 26.4.1.x for Minecraft 26.4.1, Java 25.
2. Copy `serverbalance-1.0.2.jar` into the server's `mods/` folder
   (and onto the client — for custom items, effects and the beacon HUD).
3. Start the server: settings will be created in `serverbalance.json`.

## Documentation

Full description of all mechanics, parameters and recipes (Russian):
[MOD_DESCRIPTION_RU.txt](MOD_DESCRIPTION_RU.txt)

Changelog: [CHANGELOG.md](CHANGELOG.md) · Releases with jar:
[github.com/AmilicK/serverbalance/releases](https://github.com/AmilicK/serverbalance/releases)
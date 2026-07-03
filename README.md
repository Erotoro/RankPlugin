![RankPlugin](https://github.com/user-attachments/assets/7eb1b447-5035-4229-9711-52a6e6486bfd)

# RankPlugin

![Platform](https://img.shields.io/badge/Platform-Paper%20%7C%20Spigot-brightgreen)
![Java](https://img.shields.io/badge/Java-8%2B-orange)
![Minecraft](https://img.shields.io/badge/Minecraft-1.16%20--%20latest-red)
![Storage](https://img.shields.io/badge/Storage-SQLite%20%7C%20MySQL-blue)
![PlaceholderAPI](https://img.shields.io/badge/PlaceholderAPI-supported-9cf)

RankPlugin is a lightweight **Minecraft PvP rank plugin** (kill-points / PTS system) for **Paper and Spigot** servers running **1.16 up to the latest release**. Players earn points for every kill, lose points when they die, and climb a server-wide leaderboard — all stored safely in **SQLite or MySQL**.

If you want a simple **PvP points plugin** or **kill-based ranking plugin** that is fully asynchronous, multi-language, and PlaceholderAPI-ready out of the box, that is exactly what RankPlugin does.

> Plugin folder: `plugins/RankPlugin`

## Features

- Kill-points (PTS) system: gain points for kills, lose points on death
- Two scoring modes: **fixed** points or **Elo-style** rating (killing stronger players is worth more)
- **Named ranks / leagues** (Bronze → Champion): fully configurable score thresholds, MiniMessage colours and a progress bar — an **optional** layer, off by default
- **Separate combat stats**: kills, deaths, KDR, current and best killstreak — each with its own leaderboard
- **Killstreak rewards**: bonus points for consecutive kills without dying
- **Rank-up & milestone rewards**: run commands and pay Vault money when players reach a rank or a kill milestone — **optional**, off by default
- **GUI leaderboard**: a paginated inventory with player heads and score / kills / deaths / KDR / streak tabs — **optional**, off by default
- **Seasons**: archive the leaderboard, reward the top players and reset for a fresh race (manual or scheduled) — **optional**, off by default
- Server-wide leaderboard with `/rank top` and per-stat leaderboards via placeholders
- **SQLite** (zero-setup) and **MySQL** storage, with the JDBC drivers bundled — no extra installs
- Fully **asynchronous** database access — never blocks the main server thread
- Anti-farm protection: per-victim cooldown and optional same-IP (alt) detection
- Configurable points, score caps, and starting balance
- Admin tools: `set`, `add`, `take`, and `reset` — working on **online and offline** players
- Auto-save on an interval so progress survives a crash
- **MiniMessage** messages: hex colours, gradients, hover/click — on Spigot *and* Paper
- Separate **first-join** greeting for new players; join messages can be turned off with `join-message: false`
- **PlaceholderAPI** integration: score and leaderboard placeholders
- 17 bundled locales: `en`, `ru`, `ua`, `zh`, `ko`, `ja`, `cs`, `it`, `pl`, `fr`, `es`, `hi`, `id`, `ro`, `pt`, `pt_br`, `be` (fully editable in the `lang/` folder)
- Tab-completion for every command
- Paper and Spigot compatibility, 1.16 → latest

## Installation

1. Download the latest release from [Releases](https://github.com/Erotoro001/RankPlugin/releases)
2. Put `RankPlugin-1.3.0.jar` into your server `plugins` folder
3. (Optional) Install [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) for placeholders, and [Vault](https://www.spigotmc.org/resources/vault.34315/) + an economy plugin for money rewards
4. Restart the server
5. Configure `plugins/RankPlugin/config.yml` and the files in `plugins/RankPlugin/lang/`

## Why RankPlugin

- Drop-in **PvP ranking** for SMP, factions, and arena servers
- No database setup required — SQLite works instantly, MySQL is one config block away
- Async by design, so big PvP servers stay lag-free
- Anti-farm rules stop alt accounts from inflating the leaderboard
- Clean, editable messages in three languages

## Commands

| Command | Description | Permission |
|---|---|---|
| `/rank` | Show your own points (and rank, when ranks are enabled) | *everyone* |
| `/rank top` | Show the leaderboard | *everyone* |
| `/rank stats [player]` | Show kills / deaths / KDR / killstreaks | *everyone* (others: `rankplugin.others`) |
| `/rank <player>` | Show another player's points | `rankplugin.others` |
| `/rank set\|add\|take <player> <amount>` | Manage a player's points | `rankplugin.admin` |
| `/rank reset <player>` | Reset a player's points | `rankplugin.admin` |
| `/rankscore` | Print only your raw point value | *everyone* |
| `/ranksystem reload` | Reload config and language files | `rankplugin.admin` |
| `/ranksystem set\|add\|take <player> <amount>` | Manage a player's points | `rankplugin.admin` |
| `/ranksystem season [reset confirm]` | Show the season, or archive & reset the leaderboard | `rankplugin.admin` |
| `/reset <player>` | Reset a player's points (online or offline) | `rankplugin.admin` |

## Permissions

- `rankplugin.admin` — access to `/ranksystem` and `/reset` (default: op)
- `rankplugin.others` — view another player's rank via `/rank <player>` (default: op)

## PlaceholderAPI

| Placeholder | Description |
|---|---|
| `%ranksystem_score%` | The player's current points |
| `%ranksystem_kills%` / `%ranksystem_deaths%` | Total PvP kills / deaths |
| `%ranksystem_kdr%` | Kill/Death ratio (e.g. `2.50`) |
| `%ranksystem_killstreak%` / `%ranksystem_max_killstreak%` | Current / best killstreak |
| `%ranksystem_rank%` / `%ranksystem_rank_color%` | Current rank name / its colour tag *(ranks enabled)* |
| `%ranksystem_next_rank%` / `%ranksystem_next_score%` | Next rank / the score it requires |
| `%ranksystem_progress%` / `%ranksystem_progress_bar%` | Progress to next rank: percent / rendered bar |
| `%ranksystem_season%` | The current season number |
| `%ranksystem_top_1_name%` | Name of the #1 player by score (1…N) |
| `%ranksystem_top_1_score%` | Points of the #1 player by score (1…N) |
| `%ranksystem_top_<board>_1_name%` | #1 name on a board — `board` ∈ `kills`, `deaths`, `kdr`, `streak` |
| `%ranksystem_top_<board>_1_value%` | #1 value on that board |

## Configuration

```yaml
language: en            # any bundled locale (en, ru, ua, zh, ko, ja, cs, it, pl, fr, es, hi, id, ro, pt, pt_br, be)
join-message: true      # greet players on join; false = stay silent

database:
  type: sqlite          # sqlite or mysql
  initial-points: 100

points:
  mode: fixed           # "fixed" or "elo"
  add: 5                # [fixed] points the killer gains
  subtract: 5           # [fixed] points the victim loses
  max: -1               # -1 = unlimited
  allow-negative: false
  elo:
    k-factor: 32        # [elo] bigger = larger swings per kill

anti-farm:
  enabled: true
  cooldown-seconds: 60
  check-same-ip: false

killstreak:
  enabled: true
  broadcast: true
  rewards:              # streak length: bonus points
    5: 10
    10: 25
    15: 50
    20: 100

save:
  interval-minutes: 5

leaderboard:
  size: 10

# Optional named ranks / leagues. Off by default; every rank placeholder is empty until enabled.
ranks:
  enabled: false
  max-rank-text: "<gold>Max</gold>"
  progress-bar:
    length: 10
    symbol: "|"
    completed-color: "<green>"
    remaining-color: "<dark_gray>"
  tiers:                      # a player holds the highest tier whose min-score they reached
    bronze:  { min-score: 0,    display: "<gray>Bronze</gray>",  color: "<gray>" }
    gold:    { min-score: 1000, display: "<gold>Gold</gold>",    color: "<gold>" }
    diamond: { min-score: 3000, display: "<aqua>Diamond</aqua>", color: "<aqua>" }
```

When `ranks.enabled` is `false` the plugin behaves exactly as before (raw points only) — the whole
rank layer is opt-in, so nothing changes for servers that don't want it. Existing databases are
upgraded automatically: the `kills`, `deaths` and `max_streak` columns are added on first start,
and all existing scores are preserved.

### Optional feature toggles

Every advanced feature is **off by default** and enabled with a single switch, so the plugin stays
lightweight until you want more:

| Section | Toggle | What it adds |
|---|---|---|
| `ranks` | `ranks.enabled` | Named ranks / leagues with a progress bar |
| `rewards` | `rewards.enabled` | Commands + Vault money on rank-up and kill milestones |
| `season` | `season.enabled` | Leaderboard archive, top-player prizes and periodic resets |
| `leaderboard.gui` | `leaderboard.gui.enabled` | Interactive inventory leaderboard for `/rank top` |

Reward and season prizes share one format: an optional `money` (needs Vault), a list of console
`commands` and a MiniMessage `message`, with `%player%` (and PlaceholderAPI) resolved.

Messages live in `lang/en.yml`, `lang/ru.yml`, and `lang/ua.yml` and use the **MiniMessage** format, so you can use hex colours (`<#ff0000>`), gradients (`<gradient:#ffd700:#ff8c00>`), and hover/click tags.

## Compatibility

| Platform | Support |
|---|---|
| Paper 1.16 – latest | Full |
| Spigot 1.16 – latest | Full |
| Java | 8+ (runs on Java 21 servers) |

## Notes

- Storage drivers (SQLite + MySQL) are shaded into the jar — nothing else to download
- Switching the database type requires a server restart
- Plugin data folder: `plugins/RankPlugin`

## Support

- Issues and feature requests: [GitHub Issues](https://github.com/Erotoro001/RankPlugin/issues)

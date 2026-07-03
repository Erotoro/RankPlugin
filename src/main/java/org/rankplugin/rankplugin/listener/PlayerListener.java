package org.rankplugin.rankplugin.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.rankplugin.rankplugin.config.Rank;
import org.rankplugin.rankplugin.config.Reward;
import org.rankplugin.rankplugin.config.Settings;
import org.rankplugin.rankplugin.lang.LanguageManager;
import org.rankplugin.rankplugin.service.RewardService;
import org.rankplugin.rankplugin.service.ScoreService;
import org.jetbrains.annotations.NotNull;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class PlayerListener implements Listener {

    private final ScoreService scores;
    private final Settings settings;
    private final LanguageManager lang;
    private final RewardService rewards;

    // killer -> (victim -> last kill epoch millis), for anti-farm cooldown.
    private final Map<UUID, Map<UUID, Long>> lastKill = new ConcurrentHashMap<>();

    public PlayerListener(@NotNull ScoreService scores, @NotNull Settings settings,
                          @NotNull LanguageManager lang, @NotNull RewardService rewards) {
        this.scores = scores;
        this.settings = settings;
        this.lang = lang;
        this.rewards = rewards;
    }

    @EventHandler
    public void onJoin(@NotNull PlayerJoinEvent e) {
        Player p = e.getPlayer();
        scores.loadAsync(p, (score, firstJoin) -> {
            if (!settings.joinMessageEnabled) {
                return;
            }
            lang.send(p, firstJoin ? "join_first" : "join",
                    "%player%", p.getName(),
                    "%score%", String.valueOf(score));
        });
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        scores.unloadAsync(id);
        lastKill.remove(id);
    }

    @EventHandler
    public void onDeath(@NotNull PlayerDeathEvent e) {
        Player dead = e.getEntity();
        // The victim's death always breaks their own streak, even from non-PvP causes.
        scores.resetStreak(dead.getUniqueId());

        Player killer = dead.getKiller();
        if (killer == null || killer.getUniqueId().equals(dead.getUniqueId())) {
            return; // not a PvP kill
        }

        if (settings.antiFarmEnabled && isFarming(killer, dead)) {
            return; // alt/repeat farming — no points, no stat credit, no streak credit
        }

        UUID killerId = killer.getUniqueId();
        UUID deadId = dead.getUniqueId();

        // Resolve the swing (fixed or Elo) from the scores BEFORE applying it.
        int pointsAdd;
        int pointsSubtract;
        if (settings.isEloMode()) {
            int delta = settings.eloDelta(scores.get(killerId), scores.get(deadId));
            pointsAdd = delta;
            pointsSubtract = delta;
        } else {
            pointsAdd = settings.pointsAdd;
            pointsSubtract = settings.pointsSubtract;
        }

        int killerScore = scores.addOnline(killerId, pointsAdd);
        int deadScore = scores.addOnline(deadId, -pointsSubtract);

        // Count the PvP kill/death (only for kills that actually score — past the anti-farm gate).
        scores.addKill(killerId);
        scores.addDeath(deadId);
        // Advance the streak (and the best-streak stat) BEFORE persisting, so the immediate save
        // below captures the kill, the death and the updated streak together.
        int streak = scores.incrementStreak(killerId);

        // Persist immediately so a crash never rewinds a kill.
        scores.saveAsync(killerId);
        scores.saveAsync(deadId);

        lang.send(killer, "kill",
                "%killer%", killer.getName(),
                "%points_add%", String.valueOf(pointsAdd),
                "%killer_score%", String.valueOf(killerScore));
        lang.send(dead, "death",
                "%dead%", dead.getName(),
                "%points_subtract%", String.valueOf(pointsSubtract),
                "%dead_score%", String.valueOf(deadScore));

        handleKillStreak(killer, streak);
        grantRewards(killer);
    }

    /** Fire rank-up and kill-milestone rewards for the killer (after any streak bonus is applied). */
    private void grantRewards(@NotNull Player killer) {
        if (!settings.rewardsEnabled) {
            return;
        }
        UUID id = killer.getUniqueId();
        for (Rank rank : scores.claimRankUps(id)) {
            rewards.give(killer, rank.reward(),
                    "%rank%", rank.display(),
                    "%score%", String.valueOf(scores.get(id)));
        }
        int kills = scores.getKills(id);
        Reward at = settings.milestoneAt.get(kills);
        if (at != null) {
            rewards.give(killer, at, "%kills%", String.valueOf(kills));
        }
        if (settings.milestoneEvery > 0 && kills % settings.milestoneEvery == 0) {
            rewards.give(killer, settings.milestoneEveryReward, "%kills%", String.valueOf(kills));
        }
    }

    private void handleKillStreak(@NotNull Player killer, int streak) {
        if (!settings.killstreakEnabled || settings.killstreakRewards.isEmpty()) {
            return;
        }
        UUID id = killer.getUniqueId();
        Integer bonus = settings.killstreakRewards.get(streak);
        if (bonus == null) {
            return;
        }
        scores.addOnline(id, bonus);
        scores.saveAsync(id);
        if (settings.killstreakBroadcast) {
            lang.broadcast("killstreak",
                    "%player%", killer.getName(),
                    "%streak%", String.valueOf(streak),
                    "%bonus%", String.valueOf(bonus));
        } else {
            lang.send(killer, "killstreak",
                    "%player%", killer.getName(),
                    "%streak%", String.valueOf(streak),
                    "%bonus%", String.valueOf(bonus));
        }
    }

    /** True when points should be withheld for this kill (same IP, or same victim within cooldown). */
    private boolean isFarming(@NotNull Player killer, @NotNull Player victim) {
        if (settings.antiFarmSameIp && sameIp(killer, victim)) {
            return true;
        }
        if (settings.antiFarmCooldownSeconds <= 0) {
            return false;
        }
        long now = System.currentTimeMillis();
        long cooldownMillis = settings.antiFarmCooldownSeconds * 1000L;
        Map<UUID, Long> victims = lastKill.computeIfAbsent(killer.getUniqueId(), k -> new ConcurrentHashMap<>());
        Long last = victims.get(victim.getUniqueId());
        if (last != null && now - last < cooldownMillis) {
            return true;
        }
        victims.put(victim.getUniqueId(), now);
        return false;
    }

    private static boolean sameIp(@NotNull Player a, @NotNull Player b) {
        InetSocketAddress addrA = a.getAddress();
        InetSocketAddress addrB = b.getAddress();
        if (addrA == null || addrB == null || addrA.getAddress() == null || addrB.getAddress() == null) {
            return false;
        }
        return addrA.getAddress().equals(addrB.getAddress());
    }
}

package me.hsgamer.morefoworld.listener;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.projectunified.minelib.plugin.base.BasePlugin;
import io.github.projectunified.minelib.plugin.listener.ListenerComponent;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import me.earthme.luminol.api.entity.player.PostPlayerRespawnEvent;
import net.minecraft.server.level.ServerPlayer;
import net.playavalon.mythicdungeons.MythicDungeons;
import net.playavalon.mythicdungeons.api.parents.instances.InstancePlayable;
import net.playavalon.mythicdungeons.listeners.dungeonlisteners.PlayListener;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;

/** Target-specific Shiroha 26.2 bridge, without changing MD bytecode or inventory data. */
public final class DungeonRespawnListener implements ListenerComponent {
    private final BasePlugin plugin;
    private final long delay;
    private final boolean debug;
    private final NamespacedKey recoveryKey;
    private final ConcurrentHashMap<UUID, Request> pending = new ConcurrentHashMap<>();
    private volatile boolean active;

    public DungeonRespawnListener(BasePlugin plugin, long delay, boolean debug) {
        this.plugin = plugin;
        this.delay = Math.clamp(delay, 1, 20);
        this.debug = debug;
        this.recoveryKey = new NamespacedKey(plugin, "dungeon_respawn_recovery_v1");
    }

    @Override public BasePlugin getPlugin() { return plugin; }
    @Override public void enable() {
        active = true;
        ListenerComponent.super.enable();
        // Restoration runs on each player's entity scheduler, including after a hot reload.
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.getScheduler().runDelayed(plugin, task -> {
                if (active) restore(player);
            }, null, 1);
        }
        plugin.getLogger().info("已启用 Shiroha 26.2 地牢重生兼容（MythicDungeons 2.0.1）。");
    }

    @Override public void disable() {
        active = false;
        ListenerComponent.super.disable();
        pending.values().forEach(Request::cancel);
        pending.clear();
        // Do not write players from the global disable thread. The persisted marker is
        // restored by quit/join or by the new listener's entity task after reload.
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        if (!active || event.isCancelled()) return;
        Player player = event.getEntity();
        Request old = pending.remove(player.getUniqueId());
        if (old != null) old.cancel();
        if (!restore(player)) return;
        var mythic = MythicDungeons.inst().getMythicPlayer(player);
        if (mythic == null || !(mythic.getInstance() instanceof InstancePlayable instance)
                || !instance.isLoaded() || instance.isCancelled() || instance.isDungeonFinished()
                || mythic.isDisconnecting() || mythic.isSpectating()) return;

        // MD decrements lives at HIGHEST, before this MONITOR snapshot.
        boolean exhausted = instance.isLivesEnabled()
                && instance.getPlayerLives().getOrDefault(player.getUniqueId(), 0) <= 0;
        Location target = exhausted ? mythic.getSavedPosition() : mythic.getDungeonRespawn();
        if (!valid(target)) {
            plugin.getLogger().warning("未接管无效地牢重生目标：" + player.getUniqueId());
            return;
        }
        if (!exhausted && !target.getWorld().equals(instance.getInstanceWorld())) return;
        var handle = ((CraftPlayer) player).getHandle();
        var original = handle.getRespawnConfig();
        // Vanilla must choose the correct dimension before it emits a world-change;
        // otherwise MD removes the member and disposes the dungeon before a later teleport.
        var temporary = new ServerPlayer.RespawnConfig(
                net.minecraft.world.level.storage.LevelData.RespawnData.of(
                        ((CraftWorld) target.getWorld()).getHandle().dimension(),
                        new net.minecraft.core.BlockPos(target.getBlockX(), target.getBlockY(), target.getBlockZ()),
                        target.getYaw(), target.getPitch()), true);
        JsonObject recovery = new JsonObject();
        recovery.add("original", original == null ? com.google.gson.JsonNull.INSTANCE
                : ServerPlayer.RespawnConfig.CODEC.encodeStart(JsonOps.INSTANCE, original).getOrThrow());
        recovery.add("temporary", ServerPlayer.RespawnConfig.CODEC.encodeStart(JsonOps.INSTANCE, temporary).getOrThrow());
        player.getPersistentDataContainer().set(recoveryKey, PersistentDataType.STRING, recovery.toString());
        // The recovery marker and the native spawn are saved in the same player data.
        // Prepare the marker first so an exception can never lose the original point.
        player.setRespawnLocation(target, true);
        if (!temporary.equals(handle.getRespawnConfig())) {
            restore(player);
            plugin.getLogger().warning("临时地牢重生点被其他插件拦截：" + player.getUniqueId());
            return;
        }
        Request request = new Request(RespawnListener.Target.of(target),
                instance.getInstanceWorld().getUID(), exhausted, player.getUniqueId());
        pending.put(player.getUniqueId(), request);
        if (debug) plugin.getLogger().info("地牢重生已记录：" + player.getName() + " -> "
                + target.getWorld().getKey() + " " + target.getX() + "," + target.getY() + "," + target.getZ()
                + (exhausted ? "（生命耗尽，返回入本前位置）" : "（副本检查点）"));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPostRespawn(PostPlayerRespawnEvent event) {
        if (!active) return;
        Player player = event.getPlayer();
        Request request = pending.get(player.getUniqueId());
        if (request == null) return;
        // Native respawn has consumed the temporary configuration; restore the full
        // original bed/anchor/forced flag now, before subsequent plugin callbacks.
        restore(player);
        var mythic = MythicDungeons.inst().getMythicPlayer(player);
        if (mythic != null && mythic.getInstance() instanceof InstancePlayable instance
                && instance.getInstanceWorld().getUID().equals(request.instanceWorld)
                && mythic.isDead()) {
            // Forward the actual Shiroha event to MD's public Folia completion handler.
            // It owns lives/spectator/exit state; do not recreate that business here.
            new PlayListener(instance).handleFoliaPostRespawn(player);
        }
        if (request.exhausted) {
            pending.remove(player.getUniqueId(), request);
            request.cancel();
            return;
        }
        if (!request.scheduled.compareAndSet(false, true)) return;
        try {
        ScheduledTask task = player.getScheduler().runDelayed(plugin, ignored -> {
            if (!active || !pending.remove(player.getUniqueId(), request)) return;
            request.cancel();
            if (!player.isOnline() || player.isDead()) return;
            var current = MythicDungeons.inst().getMythicPlayer(player);
            if (current == null || !(current.getInstance() instanceof InstancePlayable instance)
                    || !instance.isLoaded() || instance.isCancelled() || instance.isDungeonFinished()
                    || !instance.getInstanceWorld().getUID().equals(request.instanceWorld)
                    || current.isSpectating() || current.isDisconnecting()) return;
            var world = Bukkit.getWorld(request.target.world());
            if (world == null) return;
            player.setFallDistance(0);
            player.teleportAsync(request.target.toLocation(world)).whenComplete((success, error) -> {
                if (error != null) plugin.getLogger().log(Level.WARNING, "地牢重生校正失败", error);
                else if (!Boolean.TRUE.equals(success)) plugin.getLogger().warning("地牢重生校正未成功：" + request.playerId);
                else if (debug) plugin.getLogger().info("地牢重生校正完成：" + request.playerId);
            });
        }, () -> { pending.remove(request.playerId, request); request.cancel(); }, delay);
        if (task == null) { pending.remove(request.playerId, request); request.cancel(); }
        request.attach(task);
        } catch (RuntimeException error) {
            pending.remove(request.playerId, request);
            request.cancel();
            plugin.getLogger().log(Level.WARNING, "无法安排地牢重生校正", error);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Request request = pending.remove(event.getPlayer().getUniqueId());
        if (request != null) request.cancel();
        restore(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) { if (active) restore(event.getPlayer()); }

    boolean restore(Player player) {
        String json = player.getPersistentDataContainer().get(recoveryKey, PersistentDataType.STRING);
        if (json == null) return true;
        try {
            JsonObject data = JsonParser.parseString(json).getAsJsonObject();
            var temporary = ServerPlayer.RespawnConfig.CODEC.parse(JsonOps.INSTANCE, data.get("temporary")).getOrThrow();
            var handle = ((CraftPlayer) player).getHandle();
            if (temporary.equals(handle.getRespawnConfig())) {
                var original = data.get("original").isJsonNull() ? null
                        : ServerPlayer.RespawnConfig.CODEC.parse(JsonOps.INSTANCE, data.get("original")).getOrThrow();
                handle.setRespawnPosition(original, false);
                if (!java.util.Objects.equals(original, handle.getRespawnConfig())) {
                    plugin.getLogger().warning("原重生点恢复被拦截，保留恢复标记：" + player.getUniqueId());
                    return false;
                }
            }
            // A newer bed/anchor change wins over our snapshot.
            player.getPersistentDataContainer().remove(recoveryKey);
            return true;
        } catch (RuntimeException error) {
            plugin.getLogger().log(Level.SEVERE, "无法恢复原重生点，保留恢复标记：" + player.getUniqueId(), error);
            return false;
        }
    }

    static boolean valid(Location location) {
        return location != null && location.getWorld() != null
                && RespawnListener.Target.of(location).isFinite()
                && location.getY() >= location.getWorld().getMinHeight()
                && location.getY() < location.getWorld().getMaxHeight();
    }

    static boolean matches(ServerPlayer.RespawnConfig config, Location target) {
        var data = config.respawnData();
        return config.forced() && data.dimension().identifier().toString().equals(target.getWorld().getKey().toString())
                && data.pos().getX() == target.getBlockX() && data.pos().getY() == target.getBlockY()
                && data.pos().getZ() == target.getBlockZ();
    }

    private static final class Request {
        final RespawnListener.Target target;
        final UUID instanceWorld;
        final boolean exhausted;
        final UUID playerId;
        final java.util.concurrent.atomic.AtomicBoolean scheduled = new java.util.concurrent.atomic.AtomicBoolean();
        final AtomicReference<ScheduledTask> task = new AtomicReference<>();
        volatile boolean cancelled;
        Request(RespawnListener.Target target, UUID instanceWorld, boolean exhausted, UUID playerId) {
            this.target = target; this.instanceWorld = instanceWorld; this.exhausted = exhausted; this.playerId = playerId;
        }
        void attach(ScheduledTask scheduled) {
            task.set(scheduled);
            if (cancelled && scheduled != null) scheduled.cancel();
        }
        void cancel() {
            cancelled = true;
            ScheduledTask scheduled = task.getAndSet(null);
            if (scheduled != null) scheduled.cancel();
        }
    }
}

package dev.multiverse.world;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRuleMap;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.SavedDataStorage;
import org.jspecify.annotations.Nullable;

/**
 * Eigene Spiel-Einstellungen pro Multiverse-Welt: Gamerules (u. a. Mob-Spawning) und Uhr/Zeit. Das Wetter haengt direkt
 * an der Overworld-Dimension der Welt. Gespeichert wird im Datenordner der Overworld der Welt, wie bei Vanilla.
 */
public final class WorldSettings {
	public record Settings(String world, GameRules rules, ServerClockManager clocks) {}

	private static final Map<String, Settings> BY_WORLD = new HashMap<>();
	private static final Map<ServerClockManager, Settings> BY_CLOCK = new IdentityHashMap<>();
	private static MinecraftServer server;

	private WorldSettings() {}

	/**
	 * @param fresh true, wenn die Welt noch keine eigenen Einstellungen hat: Gamerules und Zeit werden dann einmalig von
	 *              der Vanilla-Welt uebernommen.
	 */
	public static void init(MinecraftServer srv, String world, ServerLevel overworld, boolean fresh) {
		server = srv;
		SavedDataStorage storage = overworld.getDataStorage();
		GameRuleMap map = storage.computeIfAbsent(GameRuleMap.TYPE);
		GameRules rules = new GameRules(srv.getWorldData().enabledFeatures(), map);
		ServerClockManager clocks = storage.computeIfAbsent(ServerClockManager.TYPE);
		clocks.init(srv);
		Settings settings = new Settings(world, rules, clocks);
		BY_WORLD.put(world, settings);
		BY_CLOCK.put(clocks, settings);
		if (fresh) {
			rules.setAll(srv.getGameRules(), null);
			map.setDirty();
			for (Holder<WorldClock> clock : srv.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).listElements().toList()) {
				clocks.setTotalTicks(clock, ((net.minecraft.world.clock.ClockManager) srv.clockManager()).getInstance(clock).totalTicks());
			}
		}
	}

	public static void remove(String world) {
		Settings s = BY_WORLD.remove(world);
		if (s != null) {
			BY_CLOCK.remove(s.clocks());
		}
	}

	public static void clear() {
		BY_WORLD.clear();
		BY_CLOCK.clear();
		RESYNC.clear();
		server = null;
	}

	public static @Nullable Settings of(ResourceKey<Level> dimension) {
		WorldManager.DimRef ref = WorldManager.ref(dimension);
		return ref == null ? null : BY_WORLD.get(ref.def().name());
	}

	public static @Nullable Settings ofManager(ServerClockManager manager) {
		return BY_CLOCK.get(manager);
	}

	/** Uhren, deren Stand nach einer Aenderung noch einmal komplett an die Spieler geschickt wird (Faelligkeit in Server-Ticks). */
	private static final Map<ServerClockManager, Long> RESYNC = new IdentityHashMap<>();

	/**
	 * Uhr-Aenderungen nur an die Spieler senden, deren Dimension diese Uhr benutzt. Kurz danach wird der volle Stand noch einmal
	 * gesendet: Beim Schlafen (Nacht ueberspringen) uebernimmt der Client die Aenderung sonst nicht immer.
	 */
	public static boolean broadcastClock(ServerClockManager manager, Packet<?> packet) {
		if (server == null) {
			return false; // noch keine Multiverse-Welt: normales Vanilla-Verhalten
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.level().clockManager() == manager) {
				player.connection.send(packet);
			}
		}
		RESYNC.put(manager, server.getTickCount() + 5L);
		return true;
	}

	private static void flushResync(MinecraftServer srv) {
		if (RESYNC.isEmpty()) {
			return;
		}
		long now = srv.getTickCount();
		var it = RESYNC.entrySet().iterator();
		while (it.hasNext()) {
			var e = it.next();
			if (e.getValue() > now) {
				continue;
			}
			ServerClockManager key = e.getKey();
			it.remove();
			Packet<?> full = key.createFullSyncPacket();
			for (ServerPlayer player : srv.getPlayerList().getPlayers()) {
				if (player.level().clockManager() == key) {
					player.connection.send(full);
				}
			}
		}
	}

	public static void tick(MinecraftServer srv) {
		flushResync(srv);
		if (BY_WORLD.isEmpty()) {
			return;
		}
		for (Settings s : BY_WORLD.values()) {
			s.clocks().tick();
		}
		long t = srv.getTickCount();
		if (t % 40 != 0) {
			return;
		}
		// Der Client simuliert die Uhr selbst; globale Zeit-Meldungen koennen sie ueberschreiben, daher regelmaessig
		// (bei angehaltener Zeit oefter) den Stand der eigenen Welt erneut senden.
		for (ServerPlayer player : srv.getPlayerList().getPlayers()) {
			Settings s = of(player.level().dimension());
			if (s != null && (t % 200 == 0 || !s.rules().get(net.minecraft.world.level.gamerules.GameRules.ADVANCE_TIME))) {
				player.connection.send(s.clocks().createFullSyncPacket());
			}
		}
	}
}

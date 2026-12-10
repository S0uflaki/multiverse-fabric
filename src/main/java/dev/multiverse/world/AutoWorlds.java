package dev.multiverse.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.multiverse.MultiverseMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/**
 * Laedt Multiverse-Welten bei Bedarf (Teleport, Portal, Reisepunkt) und entlaedt leere Welten nach einer einstellbaren Zeit,
 * damit viele Welten keinen Arbeitsspeicher im Leerlauf kosten. Eine Welt, in der ein (auch abwesender) Spieler zuletzt war,
 * bleibt geladen, damit er beim naechsten Anmelden dort ankommt.
 */
public final class AutoWorlds {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** Standard: leere Welten nach 5 Minuten entladen (0 = nie). */
	private static int unloadMinutes = 5;
	private static boolean autoLoad = true;
	private static final Map<String, Long> LAST_ACTIVE = new HashMap<>();

	private AutoWorlds() {}

	private static boolean worldTitle = false;

	private record Data(int unloadMinutes, boolean autoLoad, boolean worldTitle) {}

	public static boolean worldTitle() {
		return worldTitle;
	}

	public static void setWorldTitle(MinecraftServer server, boolean on) {
		worldTitle = on;
		save(server);
	}

	public static int unloadMinutes() {
		return unloadMinutes;
	}

	public static boolean autoLoad() {
		return autoLoad;
	}

	public static void setUnloadMinutes(MinecraftServer server, int minutes) {
		unloadMinutes = Math.max(0, minutes);
		save(server);
	}

	public static void setAutoLoad(MinecraftServer server, boolean on) {
		autoLoad = on;
		save(server);
	}

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("settings.json");
	}

	public static void load(MinecraftServer server) {
		unloadMinutes = 5;
		autoLoad = true;
		worldTitle = false;
		LAST_ACTIVE.clear();
		Path f = file(server);
		if (!Files.exists(f)) {
			return;
		}
		try {
			Data data = GSON.fromJson(Files.readString(f), Data.class);
			if (data != null) {
				unloadMinutes = Math.max(0, data.unloadMinutes());
				autoLoad = data.autoLoad();
				worldTitle = data.worldTitle();
			}
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("settings.json could not be read", e);
		}
	}

	public static void clear() {
		LAST_ACTIVE.clear();
	}

	private static void save(MinecraftServer server) {
		Path f = file(server);
		try {
			Files.createDirectories(f.getParent());
			Files.writeString(f, GSON.toJson(new Data(unloadMinutes, autoLoad, worldTitle)));
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("settings.json could not be saved", e);
		}
	}

	/** Welt kuerzlich benutzt: der Leerlauf-Zaehler beginnt neu. */
	public static void touch(MinecraftServer server, String world) {
		LAST_ACTIVE.put(world, server.getTickCount() + 0L);
	}

	/** Name der Multiverse-Welt zu einem Welt- oder Dimensionsnamen (auch "multiverse:abc_nether"), sonst null. */
	public static @Nullable String worldName(String dimOrWorld) {
		if (dimOrWorld.contains(":") && !dimOrWorld.startsWith(WorldManager.NAMESPACE + ":")) {
			return null; // Vanilla-Dimension (minecraft:...) oder fremder Namensraum
		}
		String name = dimOrWorld.startsWith(WorldManager.NAMESPACE + ":") ? dimOrWorld.substring(WorldManager.NAMESPACE.length() + 1) : dimOrWorld;
		WorldManager.DimRef ref = WorldManager.ref(WorldManager.keyFor(name));
		if (ref != null) {
			return ref.def().name();
		}
		return WorldManager.definition(name) != null ? name : null;
	}

	/**
	 * Laedt die Welt zu einem Welt-/Dimensionsnamen, falls sie entladen ist und das automatische Laden an ist.
	 *
	 * @return true, wenn jetzt geladen wurde
	 */
	public static boolean ensureLoaded(MinecraftServer server, String dimOrWorld) {
		if (!autoLoad) {
			return false;
		}
		String name = worldName(dimOrWorld);
		WorldDefinition def = name == null ? null : WorldManager.definition(name);
		if (def == null || !def.unloaded()) {
			return false;
		}
		try {
			WorldManager.loadWorld(server, def.name());
			touch(server, def.name());
			MultiverseMod.LOGGER.info("World '{}' was loaded automatically.", def.name());
			return true;
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("World '{}' could not be loaded automatically", def.name(), e);
			return false;
		}
	}

	/** Alle 5 Sekunden: leere Welten, in denen niemand mehr (auch nicht abwesend) zuletzt war, nach der eingestellten Zeit entladen. */
	public static void tick(MinecraftServer server) {
		if (unloadMinutes <= 0 || server.getTickCount() % 100 != 0) {
			return;
		}
		long now = server.getTickCount();
		Set<String> activeGroups = null;
		for (WorldDefinition def : java.util.List.copyOf(WorldManager.definitions())) {
			if (def.unloaded()) {
				LAST_ACTIVE.remove(def.name());
				continue;
			}
			boolean occupied = false;
			for (String dim : WorldManager.dimNames(def)) {
				ServerLevel level = server.getLevel(WorldManager.keyFor(dim));
				if (level != null && !level.players().isEmpty()) {
					occupied = true;
					break;
				}
			}
			if (occupied) {
				LAST_ACTIVE.put(def.name(), now);
				continue;
			}
			long last = LAST_ACTIVE.computeIfAbsent(def.name(), n -> now);
			if (now - last < unloadMinutes * 1200L) {
				continue;
			}
			if (activeGroups == null) {
				activeGroups = PlayerStates.knownActiveGroups(server);
			}
			if (activeGroups.contains(Groups.groupOfWorld(def.name()))) {
				continue; // ein Spieler war zuletzt hier und meldet sich evtl. wieder an
			}
			try {
				WorldManager.unloadWorld(server, def.name());
				LAST_ACTIVE.remove(def.name());
				MultiverseMod.LOGGER.info("World '{}' was unloaded after {} minute(s) without players.", def.name(), unloadMinutes);
			} catch (IOException | RuntimeException e) {
				MultiverseMod.LOGGER.warn("World '{}' could not be unloaded automatically", def.name(), e);
			}
		}
	}

	/** Beim Wechsel in eine andere Welt (nur wenn eingeschaltet): Name der Welt kurz ueber der Hotbar. */
	public static void announceWorld(net.minecraft.server.level.ServerPlayer player, ServerLevel origin, ServerLevel destination) {
		if (!worldTitle) {
			return;
		}
		String from = WorldManager.worldNameOf(origin.dimension());
		String to = WorldManager.worldNameOf(destination.dimension());
		if (from.equals(to)) {
			return;
		}
		player.connection.send(new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(Lang.lit(player, "Welt: " + to)));
	}
}

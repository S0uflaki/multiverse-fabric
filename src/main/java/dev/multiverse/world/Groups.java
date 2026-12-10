package dev.multiverse.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.multiverse.MultiverseMod;
import dev.multiverse.world.PlayerStates.Aspect;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Gruppen bestimmen, welche Welten sich einen Spielerzustand (Inventar usw.) teilen. Jede Welt ist standardmaessig
 * in einer eigenen Gruppe mit ihrem Namen; die Vanilla-Dimensionen bilden die Gruppe "vanilla".
 */
public final class Groups {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Map<String, String> ASSIGN = new LinkedHashMap<>();
	private static final Set<Aspect> ISOLATED = EnumSet.noneOf(Aspect.class);
	/** Feste Spielart je Gruppe (wird beim Wechsel in die Gruppe gesetzt). */
	private static final Map<String, String> GAMEMODES = new LinkedHashMap<>();
	/** Feste Schwierigkeit je Gruppe (gilt fuer alle Multiverse-Welten der Gruppe). */
	private static final Map<String, String> DIFFICULTIES = new LinkedHashMap<>();

	private Groups() {}

	/** Gespeicherte Datei-Struktur. */
	private record Data(Map<String, String> assign, List<String> isolated, int version, Map<String, String> gamemodes, Map<String, String> difficulties) {}

	private static final int VERSION = 3;

	public static String groupOf(ResourceKey<Level> dimension) {
		return groupOfWorld(WorldManager.worldNameOf(dimension));
	}

	public static String groupOfWorld(String world) {
		return ASSIGN.getOrDefault(world, world);
	}

	/** Feste Spielart der Gruppe oder null. */
	public static net.minecraft.world.level.GameType gamemodeOf(String group) {
		String name = GAMEMODES.get(group);
		return name == null ? null : net.minecraft.world.level.GameType.byName(name, null);
	}

	public static void setGamemode(MinecraftServer server, String group, net.minecraft.world.level.GameType mode) {
		if (mode == null) {
			GAMEMODES.remove(group);
		} else {
			GAMEMODES.put(group, mode.getName());
		}
		save(server);
	}

	public static net.minecraft.world.Difficulty difficultyOf(String group) {
		String name = DIFFICULTIES.get(group);
		return name == null ? null : net.minecraft.world.Difficulty.byName(name);
	}

	public static void setDifficulty(MinecraftServer server, String group, net.minecraft.world.Difficulty difficulty) {
		if (difficulty == null) {
			DIFFICULTIES.remove(group);
		} else {
			DIFFICULTIES.put(group, difficulty.getSerializedName());
		}
		save(server);
		WorldManager.refreshDifficulty(server);
	}

	public static Set<Aspect> isolated() {
		return EnumSet.copyOf(ISOLATED.isEmpty() ? EnumSet.noneOf(Aspect.class) : ISOLATED);
	}

	public static boolean isIsolated(Aspect aspect) {
		return ISOLATED.contains(aspect);
	}

	public static void setIsolated(MinecraftServer server, Aspect aspect, boolean on) {
		if (on) {
			ISOLATED.add(aspect);
		} else {
			ISOLATED.remove(aspect);
		}
		save(server);
	}

	public static void assign(MinecraftServer server, String world, String group) {
		if (group.equals(world)) {
			ASSIGN.remove(world);
		} else {
			ASSIGN.put(world, group);
		}
		save(server);
	}

	/** Alle bekannten Welten mit ihrer Gruppe (Vanilla zuerst). */
	public static Map<String, String> overview() {
		Map<String, String> result = new LinkedHashMap<>();
		result.put(WorldManager.VANILLA, groupOfWorld(WorldManager.VANILLA));
		for (WorldDefinition def : WorldManager.definitions()) {
			result.put(def.name(), groupOfWorld(def.name()));
		}
		return result;
	}

	public static List<String> groupNames() {
		return new ArrayList<>(new TreeSet<>(overview().values()));
	}

	/** Entfernt Zuordnungen zu nicht mehr existierenden Welten. */
	public static void forget(MinecraftServer server, String world) {
		if (ASSIGN.remove(world) != null) {
			save(server);
		}
	}

	// --- Persistenz ---------------------------------------------------------------------------

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("groups.json");
	}

	public static void load(MinecraftServer server) {
		ASSIGN.clear();
		ISOLATED.clear();
		GAMEMODES.clear();
		DIFFICULTIES.clear();
		Path f = file(server);
		boolean loaded = false;
		if (Files.exists(f)) {
			try {
				Data data = GSON.fromJson(Files.readString(f), Data.class);
				if (data != null) {
					if (data.assign() != null) {
						ASSIGN.putAll(data.assign());
					}
					if (data.difficulties() != null) {
						DIFFICULTIES.putAll(data.difficulties());
					}
					if (data.gamemodes() != null) {
						GAMEMODES.putAll(data.gamemodes());
					}
					if (data.isolated() != null) {
						for (String id : data.isolated()) {
							Aspect a = Aspect.byId(id);
							if (a != null) {
								ISOLATED.add(a);
							}
						}
					}
					loaded = true;
					if (data.version() < VERSION) {
						if (data.version() < 2) {
							// Version 0.2.0 kannte nur Inventar, Enderchest, XP, Leben und Gamemode.
							ISOLATED.addAll(EnumSet.of(Aspect.ADVANCEMENTS, Aspect.RECIPES, Aspect.STATS, Aspect.SPAWN));
						}
						if (data.version() < 3) {
							ISOLATED.add(Aspect.MODDATA); // Daten anderer Mods am Spieler getrennt halten
						}
						MultiverseMod.LOGGER.info("groups.json migrated to version {}: new aspects are now separated per group.", VERSION);
						save(server);
					}
				}
			} catch (IOException | RuntimeException e) {
				MultiverseMod.LOGGER.error("groups.json could not be read", e);
			}
		}
		if (!loaded) {
			ISOLATED.addAll(Aspect.defaults());
		}
	}

	public static void clear() {
		ASSIGN.clear();
		ISOLATED.clear();
		GAMEMODES.clear();
		DIFFICULTIES.clear();
	}

	private static void save(MinecraftServer server) {
		Path f = file(server);
		try {
			Files.createDirectories(f.getParent());
			List<String> ids = ISOLATED.stream().map(a -> a.id).toList();
			Files.writeString(f, GSON.toJson(new Data(new LinkedHashMap<>(ASSIGN), ids, VERSION, new LinkedHashMap<>(GAMEMODES), new LinkedHashMap<>(DIFFICULTIES))));
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("groups.json could not be saved", e);
		}
	}

	// --- Umbenennen ---------------------------------------------------------------------------

	/** Verschiebt alle Daten einer Gruppe (Ordner, aktive Zuordnung, Spielart, Schwierigkeit) unter einen neuen Namen. */
	private static void moveGroupData(MinecraftServer server, String old, String neu) throws IOException {
		Path players = PlayerStates.root(server);
		Path from = players.resolve(old);
		Path to = players.resolve(neu);
		if (Files.isDirectory(from)) {
			Files.move(from, to);
		}
		Path active = players.resolve("active");
		if (Files.isDirectory(active)) {
			try (var files = Files.list(active)) {
				for (Path f : files.toList()) {
					if (Files.readString(f).trim().equals(old)) {
						Files.writeString(f, neu);
					}
				}
			}
		}
		String mode = GAMEMODES.remove(old);
		if (mode != null) {
			GAMEMODES.put(neu, mode);
		}
		String diff = DIFFICULTIES.remove(old);
		if (diff != null) {
			DIFFICULTIES.put(neu, diff);
		}
	}

	/** Prueft, ob der Gruppenname schon als Gruppe oder als Weltname vergeben ist oder noch Daten dafuer existieren. */
	public static boolean nameTaken(MinecraftServer server, String name) {
		return groupNames().contains(name) || WorldManager.definition(name) != null || name.equals(WorldManager.VANILLA)
			|| Files.exists(PlayerStates.root(server).resolve(name));
	}

	/** Gruppe umbenennen: alle ihre Welten (auch die mit der Gruppe als Standard) und alle Daten ziehen mit. */
	public static void renameGroup(MinecraftServer server, String old, String neu) throws IOException {
		moveGroupData(server, old, neu);
		for (var entry : new LinkedHashMap<>(overview()).entrySet()) {
			if (entry.getValue().equals(old)) {
				if (entry.getKey().equals(neu)) {
					ASSIGN.remove(entry.getKey());
				} else {
					ASSIGN.put(entry.getKey(), neu);
				}
			}
		}
		save(server);
	}

	/** Eine Welt bekommt einen neuen Namen: Zuordnung und (bei Standard-Gruppe) die Gruppe ziehen mit. */
	public static void renameWorld(MinecraftServer server, String old, String neu) throws IOException {
		boolean implicit = !ASSIGN.containsKey(old);
		String group = groupOfWorld(old);
		ASSIGN.remove(old);
		if (implicit) {
			moveGroupData(server, old, neu);
			for (var entry : new LinkedHashMap<>(ASSIGN).entrySet()) {
				if (entry.getValue().equals(old)) {
					ASSIGN.put(entry.getKey(), neu);
				}
			}
		} else {
			ASSIGN.put(neu, group);
		}
		save(server);
	}
}

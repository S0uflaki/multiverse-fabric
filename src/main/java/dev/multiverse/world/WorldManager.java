package dev.multiverse.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.multiverse.MultiverseMod;
import dev.multiverse.mixin.MinecraftServerAccessor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.flat.FlatLayerInfo;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.HolderSet;
import org.jspecify.annotations.Nullable;

/** Erstellt, laedt und loescht Welten zur Laufzeit und speichert sie im Weltordner. */
public final class WorldManager {
	public static final String NAMESPACE = "multiverse";
	public static final String VANILLA = "vanilla";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Map<String, WorldDefinition> DEFINITIONS = new LinkedHashMap<>();
	/** Dimensions-Pfad (multiverse:<pfad>) -> zugehoerige Welt und Rolle. */
	private static final Map<String, DimRef> DIMS = new java.util.HashMap<>();

	public enum Role { OVERWORLD, NETHER, END }

	public record DimRef(WorldDefinition def, Role role) {}

	public static String dimName(WorldDefinition def, Role role) {
		return switch (role) {
			case OVERWORLD -> def.name();
			case NETHER -> def.name() + "_nether";
			case END -> def.name() + "_the_end";
		};
	}

	public static List<String> dimNames(WorldDefinition def) {
		return def.roles().stream().map(r -> dimName(def, r)).toList();
	}

	/** Alle Dimensionsnamen (inkl. Nether/End) fuer Tab-Completion. */
	public static List<String> allDimNames() {
		List<String> names = new ArrayList<>();
		for (WorldDefinition def : DEFINITIONS.values()) {
			names.addAll(dimNames(def));
		}
		return names;
	}

	public static boolean isFree(WorldDefinition def) {
		for (String dim : dimNames(def)) {
			if (DIMS.containsKey(dim) || List.of("overworld", "nether", "end", "the_nether", "the_end", VANILLA).contains(dim)) {
				return false;
			}
		}
		return true;
	}

	public static @Nullable DimRef ref(ResourceKey<Level> key) {
		if (!key.identifier().getNamespace().equals(NAMESPACE)) {
			return null;
		}
		return DIMS.get(key.identifier().getPath());
	}

	/** Name der Welt, zu der eine Dimension gehoert ("vanilla" fuer die Minecraft-Dimensionen). */
	public static String worldNameOf(ResourceKey<Level> key) {
		DimRef ref = ref(key);
		return ref != null ? ref.def().name() : VANILLA;
	}

	/** Welttyp, der fuer diese Dimension tatsaechlich gilt (z. B. NETHER fuer ein Set-Nether). */
	public static WorldType effectiveType(ServerLevel level) {
		DimRef ref = ref(level.dimension());
		if (ref == null) {
			if (level.dimension() == Level.NETHER) {
				return WorldType.NETHER;
			}
			return level.dimension() == Level.END ? WorldType.END : WorldType.NORMAL;
		}
		return switch (ref.role()) {
			case NETHER -> WorldType.NETHER;
			case END -> WorldType.END;
			case OVERWORLD -> ref.def().type();
		};
	}

	/** Die Schwester-Dimension derselben Welt (null, wenn es sie nicht gibt oder die Dimension nicht von Multiverse ist). */
	public static @Nullable ServerLevel sibling(ServerLevel current, Role wanted) {
		DimRef ref = ref(current.dimension());
		if (ref == null || !ref.def().roles().contains(wanted)) {
			return null;
		}
		return current.getServer().getLevel(keyFor(dimName(ref.def(), wanted)));
	}

	private WorldManager() {}

	public static ResourceKey<Level> keyFor(String name) {
		return ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath(NAMESPACE, name));
	}

	public static Collection<WorldDefinition> definitions() {
		return List.copyOf(DEFINITIONS.values());
	}

	public static @Nullable WorldDefinition definition(String name) {
		return DEFINITIONS.get(name);
	}

	/** Eigene Schwierigkeit fuer eine Dimension (Welt vor Gruppe) oder null = Server-Einstellung. */
	public static net.minecraft.world.@Nullable Difficulty difficultyOverride(ResourceKey<Level> key) {
		DimRef ref = ref(key);
		if (ref == null) {
			return null;
		}
		String own = ref.def().difficulty();
		net.minecraft.world.Difficulty d = own != null ? net.minecraft.world.Difficulty.byName(own) : null;
		return d != null ? d : Groups.difficultyOf(Groups.groupOfWorld(ref.def().name()));
	}

	public static void setWorldDifficulty(MinecraftServer server, String name, net.minecraft.world.@Nullable Difficulty difficulty) {
		WorldDefinition def = DEFINITIONS.get(name);
		if (def == null) {
			return;
		}
		register(def.withDifficulty(difficulty == null ? null : difficulty.getSerializedName()));
		save(server);
		refreshDifficulty(server);
	}

	/** Sorgt dafuer, dass die Welt dieser Dimension einen gespeicherten Welt-Spawn hat (sucht und speichert ihn bei Bedarf). */
	public static void ensureSpawn(ServerLevel level) {
		DimRef ref = ref(level.dimension());
		if (ref == null || ref.def().spawn() != null) {
			return;
		}
		ServerLevel overworld = level.getServer().getLevel(keyFor(dimName(ref.def(), Role.OVERWORLD)));
		if (overworld != null) {
			SafeSpawn.find(overworld);
		}
	}

	/** Eigener Welt-Spawn fuer eine Dimension oder null (dann gilt der globale Vanilla-Spawn). */
	public static net.minecraft.world.level.storage.LevelData.@Nullable RespawnData spawnOf(ResourceKey<Level> key) {
		DimRef ref = ref(key);
		if (ref == null || ref.def().spawn() == null) {
			return null;
		}
		SpawnPoint sp = ref.def().spawn();
		int i = sp.dim().indexOf(':');
		ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION,
			Identifier.fromNamespaceAndPath(sp.dim().substring(0, i), sp.dim().substring(i + 1)));
		return net.minecraft.world.level.storage.LevelData.RespawnData.of(dim, new net.minecraft.core.BlockPos(sp.x(), sp.y(), sp.z()), sp.yaw(), sp.pitch());
	}

	/** /setworldspawn in einer Multiverse-Dimension: gilt fuer die ganze Welt (Overworld, Nether, End). */
	public static void setSpawn(MinecraftServer server, ResourceKey<Level> key, net.minecraft.world.level.storage.LevelData.@Nullable RespawnData data) {
		DimRef ref = ref(key);
		if (ref == null) {
			return;
		}
		SpawnPoint sp = data == null ? null : new SpawnPoint(data.dimension().identifier().toString(),
			data.pos().getX(), data.pos().getY(), data.pos().getZ(), data.yaw(), data.pitch());
		register(ref.def().withSpawn(sp));
		save(server);
		if (data != null) {
			var packet = new net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket(data);
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				DimRef pr = ref(player.level().dimension());
				if (pr != null && pr.def().name().equals(ref.def().name())) {
					player.connection.send(packet);
				}
			}
		}
	}

	/** Mob-Spawning neu berechnen und die aktuelle Schwierigkeit an alle Spieler senden. */
	public static void refreshDifficulty(MinecraftServer server) {
		server.updateMobSpawningFlags();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			ServerLevel level = player.level();
			player.connection.send(new net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket(
				level.getDifficulty(), level.getLevelData().isDifficultyLocked()));
		}
	}

	/** Loest einen Dimensionsnamen auf: overworld, nether, end oder eine Multiverse-Dimension (z. B. abenteuer_nether). */
	public static @Nullable ServerLevel resolve(MinecraftServer server, String name) {
		return switch (name) {
			case "overworld" -> server.getLevel(Level.OVERWORLD);
			case "nether", "the_nether" -> server.getLevel(Level.NETHER);
			case "end", "the_end" -> server.getLevel(Level.END);
			default -> level(server, name);
		};
	}

	/** Ersetzt die gespeicherte Beschreibung einer Welt (Zugang, Schutz ...) und schreibt sie auf die Platte. */
	public static void updateDefinition(MinecraftServer server, WorldDefinition def) {
		register(def);
		save(server);
	}

	/** Ist der Name eine bekannte Welt oder Dimension (auch eine gerade entladene)? */
	public static boolean isKnown(MinecraftServer server, String name) {
		return resolve(server, name) != null || AutoWorlds.worldName(name) != null;
	}

	public static @Nullable ServerLevel level(MinecraftServer server, String name) {
		return server.getLevel(keyFor(name));
	}

	// --- Lebenszyklus -------------------------------------------------------------------------

	/** Beim Serverstart: gespeicherte Welten wieder laden. */
	public static void loadAll(MinecraftServer server) {
		DEFINITIONS.clear();
		Path file = configFile(server);
		if (!Files.exists(file)) {
			return;
		}
		try {
			List<WorldDefinition> list = GSON.fromJson(Files.readString(file), new TypeToken<List<WorldDefinition>>() {}.getType());
			if (list == null) {
				return;
			}
			for (WorldDefinition def : list) {
				register(def);
				if (def.unloaded() || def.temporary()) {
					continue; // temporaere Welten werden nicht geladen, sondern unten verworfen
				}
				try {
					load(server, def);
				} catch (Exception e) {
					MultiverseMod.LOGGER.error("World '{}' could not be loaded", def.name(), e);
				}
			}
			TempWorlds.purgeAll(server);
			MultiverseMod.LOGGER.info("{} Multiverse world(s) loaded.", DEFINITIONS.size());
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("worlds.json could not be read", e);
		}
	}

	public static void clear() {
		WorldSettings.clear();
		for (WorldDefinition def : DEFINITIONS.values()) {
			for (String dim : dimNames(def)) {
				SeedOverrides.remove(keyFor(dim));
			}
		}
		DEFINITIONS.clear();
		DIMS.clear();
	}

	private static void register(WorldDefinition def) {
		DEFINITIONS.put(def.name(), def);
		for (Role role : def.roles()) {
			DIMS.put(dimName(def, role), new DimRef(def, role));
		}
	}

	private static void unregister(WorldDefinition def) {
		DEFINITIONS.remove(def.name());
		for (String dim : dimNames(def)) {
			DIMS.remove(dim);
		}
	}

	/** Neue Welt anlegen (muss auf dem Server-Thread laufen). */
	public static ServerLevel create(MinecraftServer server, WorldDefinition def) {
		register(def);
		ServerLevel level = load(server, def);
		save(server);
		return level;
	}

	/** Laedt alle Dimensionen einer Welt und gibt die Overworld zurueck. */
	private static ServerLevel load(MinecraftServer server, WorldDefinition def) {
		ServerLevel overworld = null;
		for (Role role : def.roles()) {
			ServerLevel level = loadDim(server, def, role);
			if (role == Role.OVERWORLD) {
				overworld = level;
			}
		}
		return overworld;
	}

	private static ServerLevel loadDim(MinecraftServer server, WorldDefinition def, Role role) {
		ResourceKey<Level> key = keyFor(dimName(def, role));
		MinecraftServerAccessor accessor = (MinecraftServerAccessor) server;
		ServerLevel existing = accessor.multiverse$getLevels().get(key);
		if (existing != null) {
			return existing;
		}

		SeedOverrides.put(key, def.seed());
		LevelStem stem = switch (role) {
			case NETHER -> stemFor(server, WorldType.NETHER);
			case END -> stemFor(server, WorldType.END);
			case OVERWORLD -> stemFor(server, def.type());
		};
		MvLevelData levelData = new MvLevelData(server.getWorldData(), server.getWorldData().overworldData(), key);
		ServerLevel level = new ServerLevel(
			server,
			accessor.multiverse$getExecutor(),
			accessor.multiverse$getStorageSource(),
			levelData,
			key,
			stem,
			server.getWorldData().isDebugWorld(),
			BiomeManager.obfuscateSeed(def.seed()),
			List.of(),
			false
		);
		accessor.multiverse$getLevels().put(key, level);
		if (role == Role.OVERWORLD) {
			// Eigene Gamerules, Wetter und Zeit pro Welt; beim ersten Mal von der Vanilla-Welt uebernommen.
			Path rulesFile = accessor.multiverse$getStorageSource().getDimensionPath(key).resolve("data").resolve("minecraft").resolve("game_rules.dat");
			WorldSettings.init(server, def.name(), level, !Files.exists(rulesFile));
			// Die Umwelt-Attribute (Himmelshelligkeit: Schlafen, Monster-Spawn, Sonnenbrand ...) wurden im Konstruktor mit der globalen
			// Vanilla-Uhr gebaut; jetzt mit der Uhr dieser Welt neu bauen.
			level.setEnvironmentAttributes(net.minecraft.world.attribute.EnvironmentAttributeSystem.builder().addDefaultLayers(level).build());
			level.updateSkyBrightness();
		}
		level.getWorldBorder().setAbsoluteMaxSize(server.getAbsoluteMaxWorldSize());
		server.getPlayerList().addWorldborderListener(level);
		ServerLevelEvents.LOAD.invoker().onLevelLoad(server, level);
		return level;
	}

	/**
	 * Welt entladen und aus der Liste entfernen. Spieler werden vorher in die Overworld gebracht.
	 *
	 * @param purge Weltdaten (Chunks, Entities) von der Festplatte loeschen
	 */
	public static void delete(MinecraftServer server, String name, boolean purge) throws IOException {
		WorldDefinition def = DEFINITIONS.get(name);
		if (def == null) {
			return;
		}
		MinecraftServerAccessor accessor = (MinecraftServerAccessor) server;
		ServerLevel overworld = server.overworld();
		for (String dim : dimNames(def)) {
			ResourceKey<Level> key = keyFor(dim);
			ServerLevel level = accessor.multiverse$getLevels().get(key);
			if (level != null) {
				for (ServerPlayer player : new ArrayList<>(level.players())) {
					if (def.temporary()) {
						TempWorlds.sendHome(player); // zurueck zum Herkunftsort
					} else {
						SafeSpawn.teleport(player, overworld);
					}
				}
				ServerLevelEvents.UNLOAD.invoker().onLevelUnload(server, level);
				level.save(null, true, false);
				accessor.multiverse$getLevels().remove(key);
				level.close();
			}
			SeedOverrides.remove(key);
			if (purge || def.temporary()) {
				Path dir = accessor.multiverse$getStorageSource().getDimensionPath(key);
				if (Files.exists(dir)) {
					try (Stream<Path> walk = Files.walk(dir)) {
						for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
							Files.delete(p);
						}
					}
				}
			}
		}
		WorldSettings.remove(def.name());
		unregister(def);
		save(server);
	}

	// --- Hardcore, Entladen, Laden -----------------------------------------------------------

	public static boolean isHardcore(ResourceKey<Level> key) {
		DimRef ref = ref(key);
		return ref != null && ref.def().hardcore();
	}

	public static void setHardcore(MinecraftServer server, String name, boolean hardcore) {
		WorldDefinition def = DEFINITIONS.get(name);
		if (def == null) {
			return;
		}
		register(def.withHardcore(hardcore));
		save(server);
		refreshDifficulty(server);
	}

	/** Entlaedt eine Welt (Spieler darin kommen in die Vanilla-Welt); sie bleibt in der Liste und behaelt ihre Daten. */
	public static void unloadWorld(MinecraftServer server, String name) throws IOException {
		WorldDefinition def = DEFINITIONS.get(name);
		if (def == null) {
			throw new IOException("Unbekannte Welt '" + name + "'.");
		}
		if (def.unloaded()) {
			throw new IOException("Die Welt '" + name + "' ist bereits entladen.");
		}
		MinecraftServerAccessor accessor = (MinecraftServerAccessor) server;
		java.util.Set<String> dimStrings = new java.util.LinkedHashSet<>();
		for (String dim : dimNames(def)) {
			dimStrings.add(NAMESPACE + ":" + dim);
		}
		PortalManager.clearBlocksIn(server, dimStrings);
		ServerLevel overworld = server.overworld();
		for (String dim : dimNames(def)) {
			ServerLevel level = accessor.multiverse$getLevels().get(keyFor(dim));
			if (level != null) {
				for (ServerPlayer player : new ArrayList<>(level.players())) {
					SafeSpawn.teleport(player, overworld);
					player.sendSystemMessage(Lang.lit(player, "Die Welt '" + name + "' wurde entladen."));
				}
			}
		}
		for (String dim : dimNames(def)) {
			ResourceKey<Level> key = keyFor(dim);
			ServerLevel level = accessor.multiverse$getLevels().get(key);
			if (level != null) {
				ServerLevelEvents.UNLOAD.invoker().onLevelUnload(server, level);
				level.save(null, true, false);
				accessor.multiverse$getLevels().remove(key);
				level.close();
			}
			SeedOverrides.remove(key);
		}
		WorldSettings.remove(name);
		register(def.withUnloaded(true));
		save(server);
	}

	/** Laedt eine entladene Welt wieder und gibt ihre Overworld zurueck. */
	public static ServerLevel loadWorld(MinecraftServer server, String name) throws IOException {
		WorldDefinition def = DEFINITIONS.get(name);
		if (def == null) {
			throw new IOException("Unbekannte Welt '" + name + "'.");
		}
		if (!def.unloaded()) {
			throw new IOException("Die Welt '" + name + "' ist bereits geladen.");
		}
		WorldDefinition loaded = def.withUnloaded(false);
		register(loaded);
		ServerLevel overworld = load(server, loaded);
		save(server);
		ensureSpawn(overworld);
		return overworld;
	}

	/**
	 * Setzt eine Welt zurueck: Gelaende, Bauwerke und Entities (region, entities, poi) werden geloescht und neu erzeugt. Einstellungen
	 * (Gamerules, Zeit, Wetter), Portale, Gruppen und Spielerdaten bleiben. Mit neuem Seed entsteht anderes Gelaende, sonst dasselbe.
	 */
	public static ServerLevel reset(MinecraftServer server, String name, @Nullable Long newSeed) throws IOException {
		WorldDefinition def = DEFINITIONS.get(name);
		if (def == null) {
			throw new IOException("Unbekannte Welt '" + name + "'.");
		}
		if (!def.unloaded()) {
			unloadWorld(server, name);
			def = DEFINITIONS.get(name);
		}
		MinecraftServerAccessor accessor = (MinecraftServerAccessor) server;
		for (String dim : dimNames(def)) {
			Path dir = accessor.multiverse$getStorageSource().getDimensionPath(keyFor(dim));
			for (String sub : List.of("region", "entities", "poi")) {
				Path folder = dir.resolve(sub);
				if (Files.isDirectory(folder)) {
					try (Stream<Path> walk = Files.walk(folder)) {
						for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
							Files.delete(p);
						}
					}
				}
			}
		}
		WorldDefinition fresh = def.withSpawn(null);
		if (newSeed != null) {
			fresh = fresh.withSeed(newSeed);
		}
		register(fresh);
		save(server);
		HardcoreManager.clearWorld(server, name);
		return loadWorld(server, name);
	}

	// --- Klonen -------------------------------------------------------------------------------

	/** Schreibt alle geladenen Dimensionen einer Welt auf die Platte (vor dem Kopieren). */
	public static void flush(MinecraftServer server, String name) {
		WorldDefinition def = DEFINITIONS.get(name);
		if (def == null) {
			return;
		}
		for (String dim : dimNames(def)) {
			ServerLevel level = server.getLevel(keyFor(dim));
			if (level != null) {
				level.save(null, true, false);
			}
		}
	}

	/** Kopiert die Dimensions-Ordner einer Welt in die einer neuen (laeuft im Hintergrund). */
	public static java.util.concurrent.CompletableFuture<Void> copyWorldFolders(MinecraftServer server, WorldDefinition source, WorldDefinition target) {
		Path dims = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(NAMESPACE);
		return java.util.concurrent.CompletableFuture.runAsync(() -> {
			try {
				for (Role role : source.roles()) {
					Path from = dims.resolve(dimName(source, role));
					if (Files.isDirectory(from)) {
						WorldImporter.copyDir(from, dims.resolve(dimName(target, role)));
					}
				}
			} catch (IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
	}

	/** Definition der Kopie: gleiche Eigenschaften, aber neuer Name und der Spawn in den neuen Dimensionen. */
	public static WorldDefinition cloneDefinition(WorldDefinition source, String name) {
		WorldDefinition copy = source.withName(name).withSpawn(null).withUnloaded(false);
		SpawnPoint spawn = source.spawn();
		if (spawn != null) {
			for (Role role : source.roles()) {
				if (spawn.dim().equals(NAMESPACE + ":" + dimName(source, role))) {
					return copy.withSpawn(new SpawnPoint(NAMESPACE + ":" + dimName(copy, role), spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch()));
				}
			}
		}
		return copy;
	}

	// --- Umbenennen ---------------------------------------------------------------------------

	private record PlayerBack(java.util.UUID id, String role, double x, double y, double z, float yRot, float xRot) {}

	/**
	 * Benennt eine Welt um: Spieler werden kurz in die Vanilla-Welt gebracht, die Dimensionen entladen, ihre Ordner verschoben,
	 * Gruppen, Portale und Spielerdaten angepasst und die Welt unter dem neuen Namen wieder geladen. Danach kehren die Spieler
	 * an dieselbe Stelle zurueck.
	 */
	public static void rename(MinecraftServer server, String old, String neu) throws IOException {
		WorldDefinition def = DEFINITIONS.get(old);
		if (def == null) {
			throw new IOException("Unbekannte Welt '" + old + "'.");
		}
		WorldDefinition target = def.withName(neu);
		if (!isFree(target) || WorldImporter.targetExists(server, neu) || Groups.nameTaken(server, neu)) {
			throw new IOException("Der Name '" + neu + "' ist schon vergeben.");
		}
		MinecraftServerAccessor accessor = (MinecraftServerAccessor) server;
		java.util.Map<String, String> dimMap = new java.util.LinkedHashMap<>();
		for (Role role : def.roles()) {
			dimMap.put(NAMESPACE + ":" + dimName(def, role), NAMESPACE + ":" + dimName(target, role));
		}

		// 1) Spieler merken und in die Vanilla-Welt bringen
		java.util.List<PlayerBack> back = new ArrayList<>();
		ServerLevel overworld = server.overworld();
		for (Role role : def.roles()) {
			ServerLevel level = accessor.multiverse$getLevels().get(keyFor(dimName(def, role)));
			if (level == null) {
				continue;
			}
			for (ServerPlayer player : new ArrayList<>(level.players())) {
				back.add(new PlayerBack(player.getUUID(), role.name(), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
				SafeSpawn.teleport(player, overworld);
			}
		}
		PortalManager.clearBlocksIn(server, dimMap.keySet());

		// 2) entladen (ohne Daten zu loeschen)
		for (Role role : def.roles()) {
			ResourceKey<Level> key = keyFor(dimName(def, role));
			ServerLevel level = accessor.multiverse$getLevels().get(key);
			if (level != null) {
				ServerLevelEvents.UNLOAD.invoker().onLevelUnload(server, level);
				level.save(null, true, false);
				accessor.multiverse$getLevels().remove(key);
				level.close();
			}
			SeedOverrides.remove(key);
		}
		WorldSettings.remove(def.name());
		unregister(def);

		// 3) Ordner verschieben (bei Fehler zurueck und alte Welt wieder laden)
		Path dims = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(NAMESPACE);
		java.util.List<Role> moved = new ArrayList<>();
		try {
			for (Role role : def.roles()) {
				Path from = dims.resolve(dimName(def, role));
				if (Files.isDirectory(from)) {
					Files.move(from, dims.resolve(dimName(target, role)));
				}
				moved.add(role);
			}
		} catch (IOException e) {
			for (Role role : moved) {
				Path to = dims.resolve(dimName(target, role));
				if (Files.isDirectory(to)) {
					Files.move(to, dims.resolve(dimName(def, role)));
				}
			}
			register(def);
			load(server, def);
			throw e;
		}

		// 4) Gruppen, Portale, Spielerdaten, Spawn
		Groups.renameWorld(server, old, neu);
		PortalManager.renameWorld(server, dimMap);
		TravelManager.renameWorld(server, dimMap);
		SpawnPoint spawn = def.spawn();
		if (spawn != null && dimMap.containsKey(spawn.dim())) {
			String mapped = dimMap.get(spawn.dim());
			target = target.withSpawn(new SpawnPoint(mapped, spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch()));
		}
		rewritePlayerFiles(server, dimMap);

		// 5) unter neuem Namen laden und Spieler zurueckbringen
		register(target);
		if (!target.unloaded()) {
			load(server, target);
		}
		save(server);
		for (PlayerBack b : back) {
			ServerPlayer player = server.getPlayerList().getPlayer(b.id());
			ServerLevel level = server.getLevel(keyFor(dimName(target, Role.valueOf(b.role()))));
			if (player != null && level != null) {
				player.teleport(new net.minecraft.world.level.portal.TeleportTransition(level, new net.minecraft.world.phys.Vec3(b.x(), b.y(), b.z()),
					net.minecraft.world.phys.Vec3.ZERO, b.yRot(), b.xRot(), net.minecraft.world.level.portal.TeleportTransition.DO_NOTHING));
			}
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			fixRespawn(player, dimMap);
		}
	}

	/** Spawnpunkt und letzte Todesposition eines Online-Spielers auf den neuen Dimensionsnamen umstellen. */
	private static void fixRespawn(ServerPlayer player, java.util.Map<String, String> dimMap) {
		var config = player.getRespawnConfig();
		if (config != null) {
			String mapped = dimMap.get(config.respawnData().dimension().identifier().toString());
			if (mapped != null) {
				var data = config.respawnData();
				player.setRespawnPosition(new ServerPlayer.RespawnConfig(
					net.minecraft.world.level.storage.LevelData.RespawnData.of(keyOf(mapped), data.pos(), data.yaw(), data.pitch()), config.forced()), false);
			}
		}
	}

	private static ResourceKey<Level> keyOf(String id) {
		int i = id.indexOf(':');
		return ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath(id.substring(0, i), id.substring(i + 1)));
	}

	/** Ersetzt Dimensionsnamen in den gespeicherten Spielerdaten (Vanilla-Spielerdaten und Gruppen-Zustaende). */
	private static void rewritePlayerFiles(MinecraftServer server, java.util.Map<String, String> dimMap) throws IOException {
		java.util.List<Path> roots = List.of(server.getWorldPath(LevelResource.PLAYER_DATA_DIR), PlayerStates.root(server));
		for (Path root : roots) {
			if (!Files.isDirectory(root)) {
				continue;
			}
			try (Stream<Path> walk = Files.walk(root)) {
				for (Path file : walk.filter(f -> f.getFileName().toString().endsWith(".dat")).toList()) {
					try {
						net.minecraft.nbt.CompoundTag tag = net.minecraft.nbt.NbtIo.readCompressed(file, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
						if (replaceStrings(tag, dimMap)) {
							net.minecraft.nbt.NbtIo.writeCompressed(tag, file);
						}
					} catch (IOException e) {
						MultiverseMod.LOGGER.warn("Player file {} could not be adjusted", file, e);
					}
				}
			}
		}
	}

	private static boolean replaceStrings(net.minecraft.nbt.Tag tag, java.util.Map<String, String> map) {
		boolean changed = false;
		if (tag instanceof net.minecraft.nbt.CompoundTag compound) {
			for (String key : List.copyOf(compound.keySet())) {
				net.minecraft.nbt.Tag child = compound.get(key);
				if (child instanceof net.minecraft.nbt.StringTag string) {
					String mapped = map.get(string.value());
					if (mapped != null) {
						compound.putString(key, mapped);
						changed = true;
					}
				} else if (child != null) {
					changed |= replaceStrings(child, map);
				}
			}
		} else if (tag instanceof net.minecraft.nbt.ListTag list) {
			for (int i = 0; i < list.size(); i++) {
				net.minecraft.nbt.Tag child = list.get(i);
				if (child instanceof net.minecraft.nbt.StringTag string) {
					String mapped = map.get(string.value());
					if (mapped != null) {
						list.set(i, net.minecraft.nbt.StringTag.valueOf(mapped));
						changed = true;
					}
				} else if (child != null) {
					changed |= replaceStrings(child, map);
				}
			}
		}
		return changed;
	}

	// --- Persistenz ---------------------------------------------------------------------------

	private static Path configFile(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("worlds.json");
	}

	public static void save(MinecraftServer server) {
		Path file = configFile(server);
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(new ArrayList<>(DEFINITIONS.values())));
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("worlds.json could not be saved", e);
		}
	}

	// --- Generatoren --------------------------------------------------------------------------

	private static LevelStem stemFor(MinecraftServer server, WorldType type) {
		Registry<LevelStem> stems = server.registryAccess().lookupOrThrow(Registries.LEVEL_STEM);
		return switch (type) {
			case NORMAL -> stems.getValueOrThrow(LevelStem.OVERWORLD);
			case NETHER -> stems.getValueOrThrow(LevelStem.NETHER);
			case END -> stems.getValueOrThrow(LevelStem.END);
			case FLAT -> flatStem(server, false);
			case VOID -> flatStem(server, true);
		};
	}

	private static LevelStem flatStem(MinecraftServer server, boolean voidWorld) {
		var access = server.registryAccess();
		Holder<DimensionType> overworldType = access.lookupOrThrow(Registries.LEVEL_STEM).getValueOrThrow(LevelStem.OVERWORLD).type();
		var biomes = access.lookupOrThrow(Registries.BIOME);
		var structureSets = access.lookupOrThrow(Registries.STRUCTURE_SET);
		var features = access.lookupOrThrow(Registries.PLACED_FEATURE);

		FlatLevelGeneratorSettings settings;
		if (voidWorld) {
			Holder<Biome> biome = biomes.getOrThrow(Biomes.THE_VOID);
			settings = new FlatLevelGeneratorSettings(Optional.empty(), biome, List.of());
			settings.getLayersInfo().add(new FlatLayerInfo(1, Blocks.AIR));
			settings.updateLayers();
		} else {
			settings = FlatLevelGeneratorSettings.getDefault(biomes, structureSets, features);
		}
		return new LevelStem(overworldType, new FlatLevelSource(settings));
	}
}

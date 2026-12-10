package dev.multiverse.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.multiverse.MultiverseMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Temporaere Welten (fuer Minigames und Events): Sie werden beim Beenden des Servers geloescht. Wer sie betritt, dessen
 * Herkunftsort wird gemerkt; beim Verlassen, Loeschen oder nach einem Neustart kommt er dorthin zurueck. Das Inventar
 * bleibt dank der Gruppen ohnehin getrennt: die temporaere Welt ist eine eigene Gruppe.
 */
public final class TempWorlds {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Map<String, Origin> ORIGINS = new LinkedHashMap<>();
	private static final Random RANDOM = new Random();

	private TempWorlds() {}

	/** Herkunftsort eines Spielers (Dimension z. B. "minecraft:overworld" oder "multiverse:welt2"). */
	public record Origin(String dim, double x, double y, double z, float yaw, float pitch) {}

	public static boolean isTemporary(ResourceKey<Level> key) {
		WorldManager.DimRef ref = WorldManager.ref(key);
		return ref != null && ref.def().temporary();
	}

	/** Zufaelliger, noch freier Name fuer eine temporaere Welt. */
	public static String newName() {
		for (int i = 0; i < 50; i++) {
			String name = "tmp_" + Long.toString(RANDOM.nextLong() & 0xFFFFFFL, 36);
			if (WorldManager.definition(name) == null) {
				return name;
			}
		}
		return "tmp_" + System.nanoTime();
	}

	// --- Herkunft -----------------------------------------------------------------------------

	/** Vor einem Teleport: betritt der Spieler aus einer normalen Welt eine temporaere, wird sein Ort gemerkt. */
	public static void beforeTeleport(ServerPlayer player, ServerLevel destination) {
		if (!isTemporary(destination.dimension()) || isTemporary(player.level().dimension())) {
			return;
		}
		ORIGINS.put(player.getUUID().toString(), new Origin(PortalManager.dimString(player.level()), player.getX(), player.getY(), player.getZ(),
			player.getYRot(), player.getXRot()));
		save(player.level().getServer());
	}

	/** Nach einem Dimensionswechsel: wer wieder in einer normalen Welt ist, hat keinen offenen Herkunftsort mehr. */
	public static void afterChange(ServerPlayer player, ServerLevel destination) {
		if (!isTemporary(destination.dimension()) && ORIGINS.remove(player.getUUID().toString()) != null) {
			save(destination.getServer());
		}
	}

	/** Beim Anmelden: war der Spieler in einer temporaeren Welt, die es nicht mehr gibt, geht es zurueck zum Herkunftsort. */
	public static void onJoin(ServerPlayer player) {
		if (ORIGINS.containsKey(player.getUUID().toString()) && !isTemporary(player.level().dimension())) {
			sendHome(player);
		}
	}

	/** Schickt den Spieler zu seinem Herkunftsort (sonst zum Spawn der Vanilla-Welt). */
	public static void sendHome(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		Origin origin = ORIGINS.remove(player.getUUID().toString());
		save(server);
		ServerLevel level = null;
		if (origin != null) {
			AutoWorlds.ensureLoaded(server, origin.dim());
			level = PortalManager.levelOf(server, origin.dim());
		}
		if (origin == null || level == null) {
			SafeSpawn.teleport(player, server.overworld());
			return;
		}
		player.teleport(new TeleportTransition(level, new Vec3(origin.x(), origin.y(), origin.z()), Vec3.ZERO, origin.yaw(), origin.pitch(),
			TeleportTransition.DO_NOTHING));
	}

	// --- Aufraeumen ---------------------------------------------------------------------------

	/** Loescht eine temporaere Welt samt Daten und Spielerdaten ihrer Gruppe. */
	public static void remove(MinecraftServer server, String name) throws IOException {
		String group = Groups.groupOfWorld(name);
		WorldManager.delete(server, name, true);
		Groups.forget(server, name);
		if (group.equals(name)) {
			PlayerStates.deleteGroupData(server, group);
		}
	}

	/** Beim Serverstart: alle temporaeren Welten verwerfen (sie wurden nie geladen). */
	public static void purgeAll(MinecraftServer server) {
		for (WorldDefinition def : List.copyOf(WorldManager.definitions())) {
			if (def.temporary()) {
				try {
					remove(server, def.name());
					MultiverseMod.LOGGER.info("Temporary world '{}' was deleted.", def.name());
				} catch (IOException | RuntimeException e) {
					MultiverseMod.LOGGER.error("Temporary world '{}' could not be deleted", def.name(), e);
				}
			}
		}
	}

	// --- Persistenz ---------------------------------------------------------------------------

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("temp-origin.json");
	}

	public static void load(MinecraftServer server) {
		ORIGINS.clear();
		Path f = file(server);
		if (!Files.exists(f)) {
			return;
		}
		try {
			Map<String, Origin> map = GSON.fromJson(Files.readString(f), new TypeToken<Map<String, Origin>>() {}.getType());
			if (map != null) {
				ORIGINS.putAll(map);
			}
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("temp-origin.json could not be read", e);
		}
	}

	public static void clear() {
		ORIGINS.clear();
	}

	private static void save(MinecraftServer server) {
		Path f = file(server);
		try {
			Files.createDirectories(f.getParent());
			Files.writeString(f, GSON.toJson(new LinkedHashMap<>(ORIGINS)));
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("temp-origin.json could not be saved", e);
		}
	}

	/** Spieler, die gerade in temporaeren Welten sind. */
	public static List<ServerPlayer> playersInside(MinecraftServer server) {
		List<ServerPlayer> list = new ArrayList<>();
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (isTemporary(p.level().dimension())) {
				list.add(p);
			}
		}
		return list;
	}
}

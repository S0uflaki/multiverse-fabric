package dev.multiverse.world;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Merkt sich je Spieler die Position vor dem letzten Teleport (Befehl, Portal, Reisepunkt) fuer {@code /mv back}. */
public final class BackManager {
	private static final Map<UUID, Spot> LAST = new HashMap<>();
	private static MinecraftServer server;

	private BackManager() {}

	/** Eine Position samt Blickrichtung; die Dimension als Text, z. B. "minecraft:overworld" oder "multiverse:welt2". */
	public record Spot(String dim, double x, double y, double z, float yaw, float pitch) {}

	/** Vor einem Teleport aufrufen: merkt die aktuelle Position des Spielers. */
	public static void record(ServerPlayer player) {
		LAST.put(player.getUUID(), at(player));
		save(player.level().getServer());
	}

	private static java.nio.file.Path file(MinecraftServer srv) {
		return srv.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("multiverse").resolve("back.json");
	}

	public static void load(MinecraftServer srv) {
		server = srv;
		LAST.clear();
		java.nio.file.Path f = file(srv);
		if (!java.nio.file.Files.exists(f)) {
			return;
		}
		try {
			Map<String, Spot> map = new com.google.gson.Gson().fromJson(java.nio.file.Files.readString(f),
				new com.google.gson.reflect.TypeToken<Map<String, Spot>>() {}.getType());
			if (map != null) {
				map.forEach((k, v) -> LAST.put(UUID.fromString(k), v));
			}
		} catch (java.io.IOException | RuntimeException e) {
			dev.multiverse.MultiverseMod.LOGGER.error("back.json could not be read", e);
		}
	}

	private static void save(MinecraftServer srv) {
		try {
			java.nio.file.Path f = file(srv);
			java.nio.file.Files.createDirectories(f.getParent());
			Map<String, Spot> map = new java.util.LinkedHashMap<>();
			LAST.forEach((k, v) -> map.put(k.toString(), v));
			java.nio.file.Files.writeString(f, new com.google.gson.Gson().toJson(map));
		} catch (java.io.IOException e) {
			dev.multiverse.MultiverseMod.LOGGER.error("back.json could not be saved", e);
		}
	}

	public static @Nullable Spot last(ServerPlayer player) {
		return LAST.get(player.getUUID());
	}

	public static void clear() {
		LAST.clear();
		server = null;
	}

	private static Spot at(ServerPlayer player) {
		return new Spot(PortalManager.dimString(player.level()), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
	}

	/** Name der Dimension fuer die Rechtepruefung (overworld, nether, end oder der Multiverse-Name). */
	public static String permissionName(String dim) {
		return switch (dim) {
			case "minecraft:overworld" -> "overworld";
			case "minecraft:the_nether" -> "nether";
			case "minecraft:the_end" -> "end";
			default -> dim.startsWith(WorldManager.NAMESPACE + ":") ? dim.substring(WorldManager.NAMESPACE.length() + 1) : dim;
		};
	}

	/**
	 * Bringt den Spieler zur gemerkten Position zurueck und merkt sich dabei die jetzige (so wechselt man zwischen zwei Orten).
	 *
	 * @return false, wenn der Ort nicht mehr erreichbar ist (Welt geloescht oder nicht ladbar)
	 */
	public static boolean back(ServerPlayer player, Spot spot) {
		MinecraftServer server = player.level().getServer();
		AutoWorlds.ensureLoaded(server, spot.dim());
		ServerLevel level = PortalManager.levelOf(server, spot.dim());
		if (level == null) {
			return false;
		}
		Spot current = at(player);
		PortalManager.disarm(player); // die gemerkte Stelle kann in einem Portal liegen: dort nicht sofort wieder teleportieren
		TempWorlds.beforeTeleport(player, level);
		player.teleport(new TeleportTransition(level, new Vec3(spot.x(), spot.y(), spot.z()), Vec3.ZERO, spot.yaw(), spot.pitch(), TeleportTransition.DO_NOTHING));
		LAST.put(player.getUUID(), current);
		save(server);
		return true;
	}
}

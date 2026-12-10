package dev.multiverse.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.multiverse.MultiverseMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Hardcore pro Welt: Wer in einer Hardcore-Welt stirbt, kann dort nur noch zuschauen (Zuschauermodus) und bleibt in dieser
 * Welt "tot", auch nach einem Neustart. In anderen Welten spielt er normal weiter. Ein Op kann ihn wiederbeleben.
 */
public final class HardcoreManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	/** Welt -> (UUID -> Spielername) der in dieser Welt gestorbenen Spieler. */
	private static final Map<String, Map<String, String>> DEAD = new LinkedHashMap<>();

	private HardcoreManager() {}

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("hardcore.json");
	}

	public static void load(MinecraftServer server) {
		DEAD.clear();
		Path f = file(server);
		if (!Files.exists(f)) {
			return;
		}
		try {
			Map<String, Map<String, String>> data = GSON.fromJson(Files.readString(f), new TypeToken<Map<String, Map<String, String>>>() {}.getType());
			if (data != null) {
				DEAD.putAll(data);
			}
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("hardcore.json could not be read", e);
		}
	}

	public static void clear() {
		DEAD.clear();
	}

	private static void save(MinecraftServer server) {
		Path f = file(server);
		try {
			Files.createDirectories(f.getParent());
			Files.writeString(f, GSON.toJson(DEAD));
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("hardcore.json could not be saved", e);
		}
	}

	public static boolean isDead(String world, UUID player) {
		Map<String, String> dead = DEAD.get(world);
		return dead != null && dead.containsKey(player.toString());
	}

	public static Map<String, String> deadPlayers(String world) {
		return Map.copyOf(DEAD.getOrDefault(world, Map.of()));
	}

	public static void clearWorld(MinecraftServer server, String world) {
		if (DEAD.remove(world) != null) {
			save(server);
		}
	}

	/** Entfernt einen Spieler (nach Name) aus der Todesliste der Welt. Gibt seine UUID zurueck, falls er darin stand. */
	public static Optional<UUID> revive(MinecraftServer server, String world, String name) {
		Map<String, String> dead = DEAD.get(world);
		if (dead == null) {
			return Optional.empty();
		}
		for (var entry : List.copyOf(dead.entrySet())) {
			if (entry.getValue().equalsIgnoreCase(name)) {
				dead.remove(entry.getKey());
				if (dead.isEmpty()) {
					DEAD.remove(world);
				}
				save(server);
				return Optional.of(UUID.fromString(entry.getKey()));
			}
		}
		return Optional.empty();
	}

	/** Spielart, die ein Spieler ausserhalb einer Hardcore-Welt bekommt: feste Spielart der Gruppe, sonst Server-Standard. */
	public static void restoreMode(MinecraftServer server, ServerPlayer player) {
		GameType fixed = Groups.gamemodeOf(Groups.groupOf(player.level().dimension()));
		player.setGameMode(fixed != null ? fixed : server.getDefaultGameType());
	}

	// --- Ereignisse ---------------------------------------------------------------------------

	public static void onDeath(LivingEntity entity, DamageSource source) {
		if (!(entity instanceof ServerPlayer player) || !WorldManager.isHardcore(player.level().dimension())) {
			return;
		}
		String world = WorldManager.worldNameOf(player.level().dimension());
		DEAD.computeIfAbsent(world, w -> new LinkedHashMap<>()).put(player.getUUID().toString(), player.getGameProfile().name());
		MinecraftServer server = player.level().getServer();
		save(server);
		player.sendSystemMessage(Lang.lit(player, "Du bist in der Hardcore-Welt '" + world + "' gestorben und kannst dort nur noch zuschauen."
			+ " In anderen Welten spielst du normal weiter."));
	}

	/** Teilt einem Client mit dem Mod mit, ob seine aktuelle Welt Hardcore ist (damit sich die Herzen sofort aendern). */
	public static void syncClient(ServerPlayer player) {
		if (net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(player, dev.multiverse.net.HardcorePayload.TYPE)) {
			net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player,
				new dev.multiverse.net.HardcorePayload(WorldManager.isHardcore(player.level().dimension())));
		}
	}

	/** Wer in dieser Hardcore-Welt tot ist, bleibt im Zuschauermodus. */
	public static void enforce(ServerPlayer player) {
		var dim = player.level().dimension();
		if (!WorldManager.isHardcore(dim)) {
			return;
		}
		if (isDead(WorldManager.worldNameOf(dim), player.getUUID()) && !player.isSpectator()) {
			player.setGameMode(GameType.SPECTATOR);
		}
	}

	/** Verlaesst ein toter Spieler die Hardcore-Welt, bekommt er seine normale Spielart zurueck. */
	public static void onLeave(ServerPlayer player, ServerLevel origin, ServerLevel destination) {
		if (!WorldManager.isHardcore(origin.dimension())) {
			return;
		}
		String originWorld = WorldManager.worldNameOf(origin.dimension());
		if (isDead(originWorld, player.getUUID()) && player.isSpectator()
			&& !originWorld.equals(WorldManager.worldNameOf(destination.dimension()))) {
			restoreMode(destination.getServer(), player);
		}
	}
}

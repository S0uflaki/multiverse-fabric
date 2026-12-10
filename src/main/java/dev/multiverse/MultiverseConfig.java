package dev.multiverse;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Einstellungen des Mods in {@code config/multiverse.json} (beim Spiel- bzw. Serverstart gelesen, danach nicht mehr geaendert).
 *
 * <p>{@code portalBlock}: true (Standard) = Portale sind eigene Bloecke mit Textur und Effekt wie beim Nether-Portal. Dafuer
 * muss der Mod auch auf jedem Client installiert sein. false = es wird kein Block eingetragen, Portale werden nur mit
 * farbigen Partikeln dargestellt; dann koennen auch Spieler ohne den Mod beitreten.
 */
public final class MultiverseConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static boolean portalBlock = true;

	private MultiverseConfig() {}

	private record Data(boolean portalBlock) {}

	public static boolean portalBlock() {
		return portalBlock;
	}

	public static void load() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("multiverse.json");
		try {
			if (Files.exists(file)) {
				Data data = GSON.fromJson(Files.readString(file), Data.class);
				if (data != null) {
					portalBlock = data.portalBlock();
				}
			} else {
				Files.createDirectories(file.getParent());
				Files.writeString(file, GSON.toJson(new Data(true)));
			}
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("config/multiverse.json could not be read, using defaults", e);
		}
	}
}

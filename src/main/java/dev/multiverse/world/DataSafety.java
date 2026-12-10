package dev.multiverse.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.multiverse.MultiverseMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Datensicherheit bei Updates: Der Ordner multiverse/ im Weltordner bekommt eine meta.json mit Mod- und Datenversion. Wechselt die
 * Mod-Version, werden vor dem Laden alle JSON-Dateien (Welten, Gruppen, Portale, Reisepunkte, Einstellungen ...) nach
 * multiverse/backup/<alte-version>-<zeit>/ kopiert (die letzten fuenf bleiben). Stammen die Daten von einer neueren Version, wird
 * davor gewarnt.
 */
public final class DataSafety {
	/** Version des Datenformats; wird erhoeht, wenn sich Dateiformate so aendern, dass aeltere Mod-Versionen sie nicht mehr lesen. */
	public static final int DATA_VERSION = 1;
	private static final int KEEP_BACKUPS = 5;
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private DataSafety() {}

	private record Meta(int dataVersion, String modVersion) {}

	/** Vor allen anderen load()-Aufrufen ausfuehren. */
	public static void check(MinecraftServer server) {
		Path dir = server.getWorldPath(LevelResource.ROOT).resolve("multiverse");
		Path metaFile = dir.resolve("meta.json");
		String current = FabricLoader.getInstance().getModContainer(MultiverseMod.MOD_ID)
			.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown");
		try {
			Files.createDirectories(dir);
			Meta meta = null;
			if (Files.exists(metaFile)) {
				meta = GSON.fromJson(Files.readString(metaFile), Meta.class);
			}
			boolean hasData = jsonFiles(dir).stream().anyMatch(f -> !f.getFileName().toString().equals("meta.json"));
			if (meta != null && meta.dataVersion() > DATA_VERSION) {
				MultiverseMod.LOGGER.error("The Multiverse data in {} was written by a newer version ({}, data format {}). This version ({}) understands data format {}. "
					+ "Playing with an older version can lose settings - restore a backup from multiverse/backup if something is missing.",
					dir, meta.modVersion(), meta.dataVersion(), current, DATA_VERSION);
			}
			String previous = meta != null ? meta.modVersion() : (hasData ? "legacy" : null);
			if (previous != null && !previous.equals(current)) {
				backup(dir, previous);
			}
			if (meta == null || meta.dataVersion() <= DATA_VERSION) {
				Files.writeString(metaFile, GSON.toJson(new Meta(DATA_VERSION, current)));
			}
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("Data safety check failed", e);
		}
	}

	private static List<Path> jsonFiles(Path dir) throws IOException {
		try (Stream<Path> files = Files.list(dir)) {
			return files.filter(f -> Files.isRegularFile(f) && f.getFileName().toString().endsWith(".json")).toList();
		}
	}

	private static void backup(Path dir, String previousVersion) throws IOException {
		List<Path> files = jsonFiles(dir);
		if (files.isEmpty()) {
			return;
		}
		String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
		Path target = dir.resolve("backup").resolve(previousVersion.replaceAll("[^A-Za-z0-9._+-]", "_") + "-" + stamp);
		Files.createDirectories(target);
		for (Path f : files) {
			Files.copy(f, target.resolve(f.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
		}
		MultiverseMod.LOGGER.info("Multiverse data backed up to {} (version changed from {}).", target, previousVersion);
		// aelteste Sicherungen entfernen
		Path root = dir.resolve("backup");
		try (Stream<Path> backups = Files.list(root)) {
			List<Path> sorted = backups.filter(Files::isDirectory).sorted(Comparator.comparing(p -> p.getFileName().toString())).toList();
			for (int i = 0; i < sorted.size() - KEEP_BACKUPS; i++) {
				try (Stream<Path> walk = Files.walk(sorted.get(i))) {
					for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
						Files.deleteIfExists(p);
					}
				}
			}
		}
	}
}

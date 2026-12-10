package dev.multiverse.world;

import dev.multiverse.MultiverseMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/**
 * Importiert einen vorhandenen Minecraft-Spielstand als Multiverse-Welt: kopiert die Dimensions-Ordner, liest den Seed aus der
 * Quelle und uebernimmt auf Wunsch Spielerdaten (Inventar, Fortschritte, Statistiken) in die Gruppe der neuen Welt.
 */
public final class WorldImporter {
	private WorldImporter() {}

	/** Gefundene Quell-Ordner der drei Dimensionen. */
	public record Source(Path root, boolean legacy, Path overworld, @Nullable Path nether, @Nullable Path end) {}

	/** Name des Ordners, in den man Spielstaende zum Importieren legen kann. */
	public static final String IMPORT_DIR = "import";

	private static final java.util.regex.Pattern SIMPLE = java.util.regex.Pattern.compile("[A-Za-z0-9 _.\\-]+");

	/** Legt den import-Ordner an, damit klar ist, wohin Spielstaende gehoeren. */
	public static void ensureImportDir(MinecraftServer server) {
		try {
			Files.createDirectories(server.getServerDirectory().toAbsolutePath().normalize().resolve(IMPORT_DIR));
		} catch (IOException e) {
			MultiverseMod.LOGGER.warn("Folder '{}' could not be created", IMPORT_DIR, e);
		}
	}

	/** Spielstaende im import-Ordner und im Serververzeichnis (fuer Dialog und Tab-Completion). */
	public static List<String> candidates(MinecraftServer server) {
		Path base = server.getServerDirectory().toAbsolutePath().normalize();
		Path current = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
		List<String> result = new ArrayList<>();
		Path importDir = base.resolve(IMPORT_DIR);
		collect(base, importDir, current, IMPORT_DIR + "/", result);
		collect(base, base, current, "", result);
		return result;
	}

	private static void collect(Path base, Path dir, Path current, String prefix, List<String> out) {
		if (!Files.isDirectory(dir)) {
			return;
		}
		try (Stream<Path> dirs = Files.list(dir)) {
			dirs.filter(Files::isDirectory).sorted().forEach(d -> {
				String name = d.getFileName().toString();
				if (!d.toAbsolutePath().normalize().equals(current) && !name.equals(IMPORT_DIR) && SIMPLE.matcher(name).matches() && looksLikeWorld(d)) {
					out.add(prefix + name);
				}
			});
		} catch (IOException ignored) {
			// keine Vorschlaege
		}
	}

	private static boolean looksLikeWorld(Path dir) {
		return Files.isDirectory(dir.resolve("dimensions")) || Files.isDirectory(dir.resolve("region")) || Files.exists(dir.resolve("level.dat"));
	}

	/** Loest den Quellpfad auf; er muss innerhalb des Serververzeichnisses liegen. */
	public static Path resolveSource(MinecraftServer server, String input) throws IOException {
		Path base = server.getServerDirectory().toAbsolutePath().normalize();
		Path path = base.resolve(input).toAbsolutePath().normalize();
		if (!path.startsWith(base) || path.equals(base)) {
			throw new IOException("Die Quelle muss ein Ordner innerhalb des Serververzeichnisses sein.");
		}
		if (path.equals(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize())) {
			throw new IOException("Das ist der aktuelle Weltordner.");
		}
		if (!Files.isDirectory(path)) {
			throw new IOException("Ordner nicht gefunden: " + base.relativize(path));
		}
		return path;
	}

	public static Source detect(Path root) throws IOException {
		Path modern = root.resolve("dimensions").resolve("minecraft");
		if (Files.isDirectory(modern.resolve("overworld"))) {
			return new Source(root, false, modern.resolve("overworld"), existing(modern.resolve("the_nether")), existing(modern.resolve("the_end")));
		}
		if (!Files.isDirectory(root.resolve("region"))) {
			// Serverordner (z. B. Paper): die Welt liegt in einem Unterordner mit level.dat und region.
			Path inner = findWorldFolder(root, 2);
			if (inner != null && !inner.equals(root)) {
				return detect(inner);
			}
		}
		if (Files.isDirectory(root.resolve("region"))) {
			// Paper/Spigot: Nether und End liegen in Geschwister-Ordnern <welt>_nether/DIM-1 und <welt>_the_end/DIM1.
			Path parent = root.toAbsolutePath().getParent();
			String name = root.getFileName() == null ? "world" : root.getFileName().toString();
			Path nether = existing(root.resolve("DIM-1"));
			Path end = existing(root.resolve("DIM1"));
			if (nether == null && parent != null) {
				nether = existing(parent.resolve(name + "_nether").resolve("DIM-1"));
			}
			if (end == null && parent != null) {
				end = existing(parent.resolve(name + "_the_end").resolve("DIM1"));
			}
			return new Source(root, true, root, nether, end);
		}
		throw new IOException("Kein Spielstand erkannt (weder dimensions/minecraft/overworld noch region gefunden).");
	}

	/** Sucht (breitenweise, bis zur angegebenen Tiefe) einen Ordner, der wie eine Welt aussieht; bevorzugt mit level.dat. */
	public static @Nullable Path findWorldFolder(Path root, int depth) {
		List<Path> level = new ArrayList<>();
		level.add(root);
		for (int d = 0; d <= depth; d++) {
			Path fallback = null;
			List<Path> next = new ArrayList<>();
			for (Path dir : level) {
				boolean world = Files.isDirectory(dir.resolve("region")) || Files.isDirectory(dir.resolve("dimensions").resolve("minecraft"));
				if (world && Files.exists(dir.resolve("level.dat"))) {
					return dir;
				}
				if (world && fallback == null) {
					fallback = dir;
				}
				try (Stream<Path> children = Files.list(dir)) {
					children.filter(Files::isDirectory).filter(c -> !c.getFileName().toString().equals("__MACOSX")).sorted().forEach(next::add);
				} catch (IOException ignored) {
					// nicht lesbar
				}
			}
			if (fallback != null) {
				return fallback;
			}
			level = next;
		}
		return null;
	}

	private static @Nullable Path existing(Path p) {
		return Files.isDirectory(p) ? p : null;
	}

	/** Liest den Seed der Quelle oder gibt null zurueck. */
	public static @Nullable Long readSeed(Source source) {
		Path file = source.legacy() ? source.root().resolve("level.dat") : source.root().resolve("data").resolve("minecraft").resolve("world_gen_settings.dat");
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try {
			return findSeed(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
		} catch (IOException e) {
			return null;
		}
	}

	private static @Nullable Long findSeed(CompoundTag tag) {
		for (String key : new String[] {"seed", "RandomSeed"}) {
			long value = tag.getLongOr(key, Long.MIN_VALUE);
			if (tag.contains(key) && value != Long.MIN_VALUE) {
				return value;
			}
		}
		for (String key : tag.keySet()) {
			Tag child = tag.get(key);
			if (child instanceof CompoundTag compound) {
				Long found = findSeed(compound);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}


	// --- Zip-Dateien und Download-Links ---------------------------------------------------------

	private static final long MAX_DOWNLOAD = 4L << 30;
	private static final long MAX_UNPACKED = 8L << 30;
	private static final int MAX_ENTRIES = 300_000;

	/** Eine fertig vorbereitete Quelle: der Welt-Ordner und ein temporaerer Ordner, der danach geloescht werden muss. */
	public record Prepared(Path root, @Nullable Path tempDir) {}

	public static boolean isRemote(String input) {
		String lower = input.toLowerCase(java.util.Locale.ROOT);
		return lower.startsWith("http://") || lower.startsWith("https://");
	}

	public static boolean isZip(String input) {
		return input.toLowerCase(java.util.Locale.ROOT).endsWith(".zip");
	}

	/** Bereitet eine Quelle vor: Ordner, Zip-Datei im Serververzeichnis oder Download-Link auf eine Zip-Datei. */
	public static CompletableFuture<Prepared> prepare(MinecraftServer server, String input) {
		Path base = server.getServerDirectory().toAbsolutePath().normalize();
		return CompletableFuture.supplyAsync(() -> {
			Path temp = null;
			try {
				if (!isRemote(input) && !isZip(input)) {
					return new Prepared(resolveSource(server, input), null);
				}
				temp = base.resolve("multiverse-tmp").resolve(Long.toHexString(System.nanoTime()));
				Files.createDirectories(temp);
				Path zip;
				if (isRemote(input)) {
					zip = temp.resolve("download.zip");
					download(input, zip);
				} else {
					Path file = base.resolve(input).toAbsolutePath().normalize();
					if (!file.startsWith(base) || !Files.isRegularFile(file)) {
						throw new IOException("Zip-Datei nicht gefunden: " + input);
					}
					zip = file;
				}
				Path out = temp.resolve("content");
				unzip(zip, out);
				Path world = findWorldFolder(out, 3);
				if (world == null) {
					throw new IOException("In der Zip-Datei wurde kein Spielstand gefunden (kein Ordner mit region oder dimensions).");
				}
				return new Prepared(world, temp);
			} catch (IOException e) {
				deleteTemp(temp);
				throw new java.io.UncheckedIOException(e);
			}
		});
	}

	private static void download(String url, Path target) throws IOException {
		try {
			java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
				.followRedirects(java.net.http.HttpClient.Redirect.NORMAL).connectTimeout(java.time.Duration.ofSeconds(20)).build();
			java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
				.timeout(java.time.Duration.ofMinutes(30)).header("User-Agent", "Multiverse-Mod").GET().build();
			java.net.http.HttpResponse<java.io.InputStream> response = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofInputStream());
			if (response.statusCode() / 100 != 2) {
				throw new IOException("Download fehlgeschlagen (HTTP " + response.statusCode() + ").");
			}
			long length = response.headers().firstValueAsLong("Content-Length").orElse(-1);
			if (length > MAX_DOWNLOAD) {
				throw new IOException("Die Datei ist zu gross (mehr als 4 GB).");
			}
			try (java.io.InputStream in = response.body(); java.io.OutputStream out = Files.newOutputStream(target)) {
				byte[] buffer = new byte[1 << 16];
				long total = 0;
				int n;
				while ((n = in.read(buffer)) > 0) {
					total += n;
					if (total > MAX_DOWNLOAD) {
						throw new IOException("Die Datei ist zu gross (mehr als 4 GB).");
					}
					out.write(buffer, 0, n);
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Download abgebrochen.");
		} catch (IllegalArgumentException e) {
			throw new IOException("Ungueltiger Link.");
		}
	}

	/** Entpackt eine Zip-Datei; Eintraege ausserhalb des Zielordners und uebergrosse Archive werden abgelehnt. */
	private static void unzip(Path zip, Path target) throws IOException {
		Files.createDirectories(target);
		Path root = target.toAbsolutePath().normalize();
		long total = 0;
		int entries = 0;
		try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(Files.newInputStream(zip))) {
			java.util.zip.ZipEntry entry;
			byte[] buffer = new byte[1 << 16];
			while ((entry = in.getNextEntry()) != null) {
				if (++entries > MAX_ENTRIES) {
					throw new IOException("Die Zip-Datei enthaelt zu viele Dateien.");
				}
				Path out = root.resolve(entry.getName()).toAbsolutePath().normalize();
				if (!out.startsWith(root)) {
					throw new IOException("Ungueltiger Pfad in der Zip-Datei: " + entry.getName());
				}
				if (entry.isDirectory()) {
					Files.createDirectories(out);
					continue;
				}
				Files.createDirectories(out.getParent());
				try (java.io.OutputStream os = Files.newOutputStream(out)) {
					int n;
					while ((n = in.read(buffer)) > 0) {
						total += n;
						if (total > MAX_UNPACKED) {
							throw new IOException("Die Zip-Datei ist entpackt zu gross (mehr als 8 GB).");
						}
						os.write(buffer, 0, n);
					}
				}
			}
		}
	}

	/** Loescht den temporaeren Ordner einer vorbereiteten Quelle. */
	public static void deleteTemp(@Nullable Path temp) {
		if (temp == null || !Files.isDirectory(temp)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(temp)) {
			for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(p);
			}
		} catch (IOException e) {
			MultiverseMod.LOGGER.warn("Could not delete temporary folder {}", temp, e);
		}
	}

	/** Kopiert im Hintergrund, damit der Server waehrenddessen nicht stockt. */
	public static CompletableFuture<PlayerReport> copyAsync(MinecraftServer server, Source source, String name, boolean players,
		java.util.@Nullable UUID executor) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				Path dims = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(WorldManager.NAMESPACE);
				copyDimension(source, source.overworld(), dims.resolve(name));
				if (source.nether() != null) {
					copyDimension(source, source.nether(), dims.resolve(name + "_nether"));
				}
				if (source.end() != null) {
					copyDimension(source, source.end(), dims.resolve(name + "_the_end"));
				}
				return players ? copyPlayers(server, source, name, executor) : null;
			} catch (IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
	}

	/**
	 * Ergebnis der Spielerdaten-Uebernahme: Anzahl Dateien, ob sie aus level.dat (Einzelspieler) stammen, ob sie dem
	 * ausfuehrenden Spieler zugeordnet wurden und ob fuer ihn nichts vorhanden ist.
	 */
	public record PlayerReport(int files, boolean fromLevelDat, boolean mappedToExecutor, boolean executorMissing, List<String> uuids) {}

	/** Gibt zurueck, ob eines der Zielverzeichnisse schon Inhalt hat (dann wird nicht importiert). */
	public static boolean targetExists(MinecraftServer server, String name) {
		Path dims = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(WorldManager.NAMESPACE);
		for (String dim : List.of(name, name + "_nether", name + "_the_end")) {
			Path dir = dims.resolve(dim);
			try (Stream<Path> list = Files.isDirectory(dir) ? Files.list(dir) : Stream.<Path>empty()) {
				if (list.findAny().isPresent()) {
					return true;
				}
			} catch (IOException e) {
				return true;
			}
		}
		return false;
	}

	private static void copyDimension(Source source, Path from, Path to) throws IOException {
		if (source.legacy()) {
			// Alte Spielstaende: region/entities/poi liegen direkt im Dimensionsordner (neben level.dat usw.).
			for (String sub : List.of("region", "entities", "poi")) {
				Path dir = from.resolve(sub);
				if (Files.isDirectory(dir)) {
					copyTree(dir, to.resolve(sub));
				}
			}
		} else {
			copyTree(from, to);
		}
	}

	private static PlayerReport copyPlayers(MinecraftServer server, Source source, String name, java.util.@Nullable UUID executor) throws IOException {
		Path out = server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("players").resolve(name);
		Path root = source.root();
		Path data = source.legacy() ? root.resolve("playerdata") : root.resolve("players").resolve("data");
		Path advancements = source.legacy() ? root.resolve("advancements") : root.resolve("players").resolve("advancements");
		Path stats = source.legacy() ? root.resolve("stats") : root.resolve("players").resolve("stats");
		copyFiles(data, ".dat", out);
		copyFiles(advancements, ".json", out.resolve("advancements"));
		copyFiles(stats, ".json", out.resolve("stats"));

		// Einzelspieler-Staende speichern den Spieler zusaetzlich (oder nur) in level.dat -> Data.Player.
		boolean fromLevelDat = false;
		if (countDat(out) == 0) {
			fromLevelDat = importFromLevelDat(root.resolve("level.dat"), out);
		}
		// Alte/aeltere Spielerdateien auf das aktuelle Format bringen (wie es Minecraft beim Laden tut).
		try (Stream<Path> files = Files.isDirectory(out) ? Files.list(out) : Stream.<Path>empty()) {
			for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".dat")).toList()) {
				upgrade(server, file);
			}
		}
		List<String> uuids = new ArrayList<>();
		try (Stream<Path> files = Files.isDirectory(out) ? Files.list(out) : Stream.<Path>empty()) {
			files.filter(f -> f.getFileName().toString().endsWith(".dat")).sorted()
				.forEach(f -> uuids.add(f.getFileName().toString().replace(".dat", "")));
		}
		boolean mapped = false;
		boolean missing = false;
		if (executor != null && !uuids.isEmpty() && !uuids.contains(executor.toString())) {
			if (uuids.size() == 1) {
				Files.copy(out.resolve(uuids.get(0) + ".dat"), out.resolve(executor + ".dat"), StandardCopyOption.REPLACE_EXISTING);
				mapped = true;
			} else {
				missing = true;
			}
		}
		return new PlayerReport(uuids.size(), fromLevelDat, mapped, missing, uuids);
	}

	private static int countDat(Path dir) throws IOException {
		if (!Files.isDirectory(dir)) {
			return 0;
		}
		try (Stream<Path> files = Files.list(dir)) {
			return (int) files.filter(f -> f.getFileName().toString().endsWith(".dat")).count();
		}
	}

	private static boolean importFromLevelDat(Path levelDat, Path out) throws IOException {
		if (!Files.isRegularFile(levelDat)) {
			return false;
		}
		CompoundTag root = NbtIo.readCompressed(levelDat, NbtAccounter.unlimitedHeap());
		CompoundTag data = root.getCompoundOrEmpty("Data");
		CompoundTag player = data.getCompoundOrEmpty("Player");
		if (player.isEmpty()) {
			return false;
		}
		int[] id = player.getIntArray("UUID").orElse(null);
		if (id == null || id.length != 4) {
			return false;
		}
		java.util.UUID uuid = new java.util.UUID((long) id[0] << 32 | (id[1] & 0xFFFFFFFFL), (long) id[2] << 32 | (id[3] & 0xFFFFFFFFL));
		CompoundTag copy = player.copy();
		if (!copy.contains("DataVersion")) {
			copy.putInt("DataVersion", data.getIntOr("DataVersion", net.minecraft.nbt.NbtUtils.getDataVersion(root, -1)));
		}
		Files.createDirectories(out);
		NbtIo.writeCompressed(copy, out.resolve(uuid + ".dat"));
		return true;
	}

	private static void upgrade(MinecraftServer server, Path file) {
		try {
			CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
			int version = net.minecraft.nbt.NbtUtils.getDataVersion(tag, -1);
			if (version >= 0) {
				CompoundTag fixed = net.minecraft.util.datafix.DataFixTypes.PLAYER.updateToCurrentVersion(server.getFixerUpper(), tag, version);
				NbtIo.writeCompressed(net.minecraft.nbt.NbtUtils.addCurrentDataVersion(fixed), file);
			}
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.warn("Player data {} could not be upgraded", file, e);
		}
	}

	private static void copyFiles(Path dir, String suffix, Path target) throws IOException {
		if (!Files.isDirectory(dir)) {
			return;
		}
		try (Stream<Path> files = Files.list(dir)) {
			for (Path file : files.filter(f -> f.getFileName().toString().endsWith(suffix)).toList()) {
				Files.createDirectories(target);
				Files.copy(file, target.resolve(file.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}

	/** Kopiert einen Ordner rekursiv (ohne session.lock). */
	public static void copyDir(Path from, Path to) throws IOException {
		copyTree(from, to);
	}

	private static void copyTree(Path from, Path to) throws IOException {
		try (Stream<Path> walk = Files.walk(from)) {
			for (Path path : walk.toList()) {
				if (path.getFileName() != null && path.getFileName().toString().equals("session.lock")) {
					continue;
				}
				Path target = to.resolve(from.relativize(path).toString());
				if (Files.isDirectory(path)) {
					Files.createDirectories(target);
				} else {
					Files.createDirectories(target.getParent());
					Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
				}
			}
		}
	}

	/** Raeumt nach einem fehlgeschlagenen Import die teilweise kopierten Ordner wieder weg. */
	public static void cleanup(MinecraftServer server, String name) {
		Path dims = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(WorldManager.NAMESPACE);
		for (String dim : List.of(name, name + "_nether", name + "_the_end")) {
			Path dir = dims.resolve(dim);
			if (Files.isDirectory(dir)) {
				try (Stream<Path> walk = Files.walk(dir)) {
					for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
						Files.delete(p);
					}
				} catch (IOException e) {
					MultiverseMod.LOGGER.warn("Could not clean up {}", dir, e);
				}
			}
		}
	}
}

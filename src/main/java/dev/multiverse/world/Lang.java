package dev.multiverse.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.multiverse.MultiverseMod;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Meldungen in Deutsch und Englisch. Der Code erzeugt deutsche Texte; fuer englische Empfaenger werden die Textstuecke ueber
 * eine Tabelle ({@code data/multiverse/lang/en.json}) ersetzt. Fehlt ein Stueck, bleibt der deutsche Text (nichts geht kaputt).
 *
 * <p>Sprache: {@code auto} (Spieler nach Client-Sprache, Konsole Deutsch), {@code de} oder {@code en} (fuer alle).
 */
public final class Lang {
	public enum Mode { AUTO, DE, EN }

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static Mode mode = Mode.AUTO;
	private static Pattern pattern;
	private static Map<String, String> english = Map.of();

	private Lang() {}

	/** Laedt die Uebersetzungstabelle aus dem Mod und die Spracheinstellung aus dem Weltordner. */
	public static void load(MinecraftServer server) {
		if (pattern == null) {
			try (InputStream in = Lang.class.getResourceAsStream("/data/multiverse/lang/en.json")) {
				if (in != null) {
					english = GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), new TypeToken<LinkedHashMap<String, String>>() {}.getType());
					String alternatives = english.keySet().stream()
						.sorted(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()))
						.map(Pattern::quote).collect(Collectors.joining("|"));
					pattern = alternatives.isEmpty() ? null : Pattern.compile(alternatives);
				}
			} catch (IOException | RuntimeException e) {
				MultiverseMod.LOGGER.error("English translation table could not be loaded", e);
			}
		}
		mode = Mode.AUTO;
		Path file = configFile(server);
		if (Files.exists(file)) {
			try {
				Map<String, String> config = GSON.fromJson(Files.readString(file), new TypeToken<Map<String, String>>() {}.getType());
				if (config != null && config.get("language") != null) {
					mode = parse(config.get("language"), Mode.AUTO);
				}
			} catch (IOException | RuntimeException e) {
				MultiverseMod.LOGGER.error("config.json could not be read", e);
			}
		}
	}

	private static Path configFile(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("config.json");
	}

	public static Mode mode() {
		return mode;
	}

	public static Mode parse(String text, Mode fallback) {
		return switch (text.toLowerCase(Locale.ROOT)) {
			case "auto" -> Mode.AUTO;
			case "de" -> Mode.DE;
			case "en" -> Mode.EN;
			default -> fallback;
		};
	}

	public static void setMode(MinecraftServer server, Mode newMode) {
		mode = newMode;
		Path file = configFile(server);
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(Map.of("language", newMode.name().toLowerCase(Locale.ROOT))));
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("config.json could not be saved", e);
		}
	}

	// --- Empfaenger ---------------------------------------------------------------------------

	public static boolean english(@org.jspecify.annotations.Nullable Entity entity) {
		return switch (mode) {
			case EN -> true;
			case DE -> false;
			case AUTO -> entity instanceof ServerPlayer player && !player.clientInformation().language().toLowerCase(Locale.ROOT).startsWith("de");
		};
	}

	public static boolean english(CommandSourceStack source) {
		return english(source.getEntity());
	}

	// --- Uebersetzen --------------------------------------------------------------------------

	/** Ersetzt deutsche Textstuecke durch englische (ein Durchgang, laengste Stuecke zuerst). */
	public static String tr(String german, boolean english) {
		if (!english || pattern == null || german.isEmpty()) {
			return german;
		}
		Matcher m = pattern.matcher(german);
		StringBuilder out = new StringBuilder();
		while (m.find()) {
			m.appendReplacement(out, Matcher.quoteReplacement(Lang.english.get(m.group())));
		}
		m.appendTail(out);
		return out.toString();
	}

	public static MutableComponent lit(CommandSourceStack source, String german) {
		return Component.literal(tr(german, english(source)));
	}

	public static MutableComponent lit(@org.jspecify.annotations.Nullable Entity entity, String german) {
		return Component.literal(tr(german, english(entity)));
	}
}

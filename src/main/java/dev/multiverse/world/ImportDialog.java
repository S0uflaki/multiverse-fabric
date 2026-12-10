package dev.multiverse.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.Dialog;

/** Dialog-Fenster fuer /mv import (rein serverseitig, wird von jedem Client angezeigt). */
public final class ImportDialog {
	private ImportDialog() {}

	public static Holder<Dialog> build(MinecraftServer server, List<String> sources, boolean english) {
		JsonObject root = new JsonObject();
		JsonArray body = new JsonArray();
		if (sources.isEmpty()) {
			root.addProperty("type", "minecraft:notice");
			root.addProperty("title", t(english, "Spielstand importieren"));
			root.addProperty("pause", false);
			body.add(message(t(english, "Es wurden keine Spielstaende gefunden.")));
			body.add(message(t(english, "Lege einen Spielstand-Ordner in den Ordner 'import' im Serververzeichnis (oder direkt neben den Weltordner) und oeffne dieses Fenster erneut.")));
			root.add("body", body);
		} else {
			root.addProperty("type", "minecraft:multi_action");
			root.addProperty("title", t(english, "Spielstand importieren"));
			root.addProperty("pause", false);
			body.add(message(t(english, "Waehle einen Spielstand und gib der neuen Welt einen Namen (a-z, 0-9, _ . -). Der Seed wird automatisch aus dem Spielstand gelesen.")));
			root.add("body", body);

			JsonArray inputs = new JsonArray();
			JsonObject source = new JsonObject();
			source.addProperty("type", "minecraft:single_option");
			source.addProperty("key", "source");
			source.addProperty("label", t(english, "Spielstand"));
			source.addProperty("width", 300);
			JsonArray options = new JsonArray();
			for (int i = 0; i < sources.size(); i++) {
				JsonObject option = new JsonObject();
				option.addProperty("id", sources.get(i));
				option.addProperty("display", sources.get(i));
				option.addProperty("initial", i == 0);
				options.add(option);
			}
			source.add("options", options);
			inputs.add(source);

			JsonObject name = new JsonObject();
			name.addProperty("type", "minecraft:text");
			name.addProperty("key", "name");
			name.addProperty("label", t(english, "Name der neuen Welt"));
			name.addProperty("width", 300);
			name.addProperty("max_length", 32);
			inputs.add(name);

			JsonObject players = new JsonObject();
			players.addProperty("type", "minecraft:boolean");
			players.addProperty("key", "players");
			players.addProperty("label", t(english, "Spielerdaten uebernehmen (Inventar, Fortschritte, ...)"));
			players.addProperty("initial", true);
			players.addProperty("on_true", "players");
			players.addProperty("on_false", "noplayers");
			inputs.add(players);

			JsonObject hardcore = new JsonObject();
			hardcore.addProperty("type", "minecraft:boolean");
			hardcore.addProperty("key", "hardcore");
			hardcore.addProperty("label", t(english, "Hardcore (wer stirbt, kann in dieser Welt nur noch zuschauen)"));
			hardcore.addProperty("initial", false);
			hardcore.addProperty("on_true", "hardcore");
			hardcore.addProperty("on_false", "normalmode");
			inputs.add(hardcore);
			root.add("inputs", inputs);

			JsonArray actions = new JsonArray();
			JsonObject go = new JsonObject();
			go.addProperty("label", t(english, "Importieren"));
			go.addProperty("width", 150);
			JsonObject action = new JsonObject();
			action.addProperty("type", "minecraft:dynamic/run_command");
			action.addProperty("template", "mv world import \"$(source)\" $(name) $(players) $(hardcore)");
			go.add("action", action);
			actions.add(go);
			root.add("actions", actions);

			JsonObject cancel = new JsonObject();
			cancel.addProperty("label", t(english, "Abbrechen"));
			root.add("exit_action", cancel);
			root.addProperty("columns", 1);
		}
		JsonElement json = root;
		return Holder.direct(Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow(IllegalStateException::new));
	}

	/** Prueft, dass sich der Dialog fuer das Netzwerk kodieren laesst (ohne ihn zu senden). */
	public static void validate(MinecraftServer server, Holder<Dialog> dialog) {
		RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
		try {
			Dialog.STREAM_CODEC.encode(buf, dialog);
		} finally {
			buf.release();
		}
	}

	private static String t(boolean english, String german) {
		return Lang.tr(german, english);
	}

	private static JsonObject message(String text) {
		JsonObject o = new JsonObject();
		o.addProperty("type", "minecraft:plain_message");
		o.addProperty("contents", text);
		o.addProperty("width", 300);
		return o;
	}
}

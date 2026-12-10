package dev.multiverse.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.server.dialog.Dialog;

/** Dialog-Fenster fuer /mv menu: eine Schaltflaeche je Welt, ein Klick teleportiert (rein serverseitig, jeder Client zeigt es an). */
public final class MenuDialog {
	private MenuDialog() {}

	public static Holder<Dialog> build(List<String> worlds, List<String> extra, boolean english) {
		// Die Art, einen festen Befehl als Schaltflaeche anzugeben, ist je nach Version leicht anders: der Reihe nach versuchen.
		IllegalStateException last = null;
		for (int style = 0; style < 3; style++) {
			try {
				return Holder.direct(Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, json(worlds, extra, english, style)).getOrThrow(IllegalStateException::new));
			} catch (IllegalStateException e) {
				last = e;
			}
		}
		throw last;
	}

	private static JsonObject json(List<String> worlds, List<String> extra, boolean english, int style) {
		JsonObject root = new JsonObject();
		if (worlds.isEmpty() && extra.isEmpty()) {
			root.addProperty("type", "minecraft:notice");
			root.addProperty("title", Lang.tr("Weltenauswahl", english));
			root.addProperty("pause", false);
			JsonArray body = new JsonArray();
			body.add(message(Lang.tr("Du darfst in keine Welt teleportieren.", english)));
			root.add("body", body);
		} else {
			root.addProperty("type", "minecraft:multi_action");
			root.addProperty("title", Lang.tr("Weltenauswahl", english));
			root.addProperty("pause", false);
			JsonArray body = new JsonArray();
			body.add(message(Lang.tr("Waehle eine Welt zum Teleportieren.", english)));
			root.add("body", body);
			JsonArray actions = new JsonArray();
			List<String> all = new java.util.ArrayList<>(worlds);
			all.addAll(extra);
			for (String world : all) {
				JsonObject button = new JsonObject();
				button.addProperty("label", label(world));
				button.addProperty("width", 150);
				JsonObject action = new JsonObject();
				switch (style) {
					case 0 -> {
						action.addProperty("type", "minecraft:run_command");
						action.addProperty("command", "mv tp " + world);
					}
					case 1 -> {
						action.addProperty("action", "run_command");
						action.addProperty("command", "/mv tp " + world);
					}
					default -> {
						action.addProperty("type", "run_command");
						action.addProperty("command", "mv tp " + world);
					}
				}
				button.add("action", action);
				actions.add(button);
			}
			root.add("actions", actions);
			JsonObject close = new JsonObject();
			close.addProperty("label", Lang.tr("Schliessen", english));
			root.add("exit_action", close);
			root.addProperty("columns", 2);
		}
		return root;
	}

	/** Anzeigename: Welt; Nether/End (nur fuer Ops) mit Hinweis. */
	private static String label(String world) {
		if (world.equals("overworld")) {
			return "Overworld";
		}
		if (world.equals("nether")) {
			return "Nether";
		}
		if (world.equals("end")) {
			return "End";
		}
		if (world.endsWith("_nether")) {
			return world.substring(0, world.length() - 7) + " (Nether)";
		}
		if (world.endsWith("_the_end")) {
			return world.substring(0, world.length() - 8) + " (End)";
		}
		return world;
	}

	private static JsonObject message(String text) {
		JsonObject o = new JsonObject();
		o.addProperty("type", "minecraft:plain_message");
		o.addProperty("contents", text);
		o.addProperty("width", 300);
		return o;
	}
}

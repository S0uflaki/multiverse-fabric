package dev.multiverse.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.multiverse.MultiverseMod;
import dev.multiverse.world.Groups;
import dev.multiverse.world.Lang;
import dev.multiverse.world.HardcoreManager;
import dev.multiverse.world.PlayerStates.Aspect;
import dev.multiverse.world.Portal;
import dev.multiverse.world.PortalManager;
import dev.multiverse.world.TravelManager;
import dev.multiverse.world.TravelPoint;
import dev.multiverse.world.SafeSpawn;
import dev.multiverse.world.WorldDefinition;
import dev.multiverse.world.WorldImporter;
import dev.multiverse.world.WorldManager;
import dev.multiverse.world.WorldType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/** /mv world create | tp | list | info | delete | group | isolate */
public final class MvCommand {
	private static final Pattern NAME = Pattern.compile("[a-z0-9_.-]{1,32}");

	/** Standard-Berechtigung fuer die Verwaltungsbefehle: Op-Level Gamemaster. */
	private static final Predicate<CommandSourceStack> OP = Commands.hasPermission(Commands.LEVEL_GAMEMASTERS);

	/** Wartende Rueckfragen (z. B. Loeschen), je Absender; laufen nach 30 Sekunden ab. */
	private record Pending(Runnable action, long expires) {}

	private static final Map<String, Pending> PENDING = new HashMap<>();
	private static final long CONFIRM_MILLIS = 30_000L;

	private static String senderKey(CommandSourceStack source) {
		return source.getEntity() != null ? source.getEntity().getUUID().toString() : "console";
	}

	/** Darf der Absender in die Dimension teleportieren? Ops immer; sonst ueber die Rechte-Knoten multiverse:tp/<welt> bzw. multiverse:tp. */
	private static boolean mayTeleport(CommandSourceStack source, String dim) {
		if (OP.test(source)) {
			return true;
		}
		TriState specific = source.checkPermission(Identifier.fromNamespaceAndPath(WorldManager.NAMESPACE, "tp/" + dim));
		if (specific != TriState.DEFAULT) {
			return specific == TriState.TRUE;
		}
		// Zugang der Welt (/mv world set <welt> access ...)
		String world = dev.multiverse.world.AutoWorlds.worldName(dim);
		WorldDefinition def = world == null ? null : WorldManager.definition(world);
		if (def != null) {
			switch (def.accessMode()) {
				case WorldDefinition.ACCESS_EVERYONE:
					return true;
				case WorldDefinition.ACCESS_PLAYERS:
					ServerPlayer player = source.getPlayer();
					if (player != null && def.allowedNames().stream().anyMatch(n -> n.equalsIgnoreCase(player.getGameProfile().name()))) {
						return true;
					}
					break;
				default:
					break;
			}
		}
		return source.checkPermission(Identifier.fromNamespaceAndPath(WorldManager.NAMESPACE, "tp")) == TriState.TRUE;
	}

	/** Fragt vor einer unumkehrbaren Aktion nach und fuehrt sie nach /mv confirm aus. */
	private static void askConfirmation(CommandSourceStack source, String warning, Runnable action) {
		PENDING.put(senderKey(source), new Pending(action, System.currentTimeMillis() + CONFIRM_MILLIS));
		Component confirm = Lang.lit(source, "[Bestaetigen]").withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand("/mv confirm")));
		source.sendSuccess(() -> Lang.lit(source, warning + " Bestaetige innerhalb von 30 Sekunden mit /mv confirm  ").append(confirm), false);
	}

	private static final SuggestionProvider<CommandSourceStack> CUSTOM_WORLDS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(WorldManager.definitions().stream().map(WorldDefinition::name), builder);

	/** Vanilla + Multiverse-Welten (fuer Gruppen). */
	private static final SuggestionProvider<CommandSourceStack> GROUP_WORLDS = (ctx, builder) -> {
		List<String> names = new ArrayList<>(List.of(WorldManager.VANILLA));
		WorldManager.definitions().forEach(d -> names.add(d.name()));
		return SharedSuggestionProvider.suggest(names, builder);
	};

	/** Vorschlaege fuer /mv tp: pro Welt nur die Overworld (Nether und End sind per Portal oder getippt erreichbar). */
	private static final SuggestionProvider<CommandSourceStack> TP_WORLDS = (ctx, builder) -> {
		List<String> names = new ArrayList<>(List.of("overworld"));
		WorldManager.definitions().forEach(d -> names.add(d.name()));
		return SharedSuggestionProvider.suggest(names.stream().filter(n -> mayTeleport(ctx.getSource(), n)), builder);
	};

	/** Alle Dimensionen, in die man teleportieren kann. */
	private static final SuggestionProvider<CommandSourceStack> ALL_DIMS = (ctx, builder) -> {
		List<String> names = new ArrayList<>(List.of("overworld", "nether", "end"));
		names.addAll(WorldManager.allDimNames());
		return SharedSuggestionProvider.suggest(names.stream().filter(n -> mayTeleport(ctx.getSource(), n)), builder);
	};

	private static final SuggestionProvider<CommandSourceStack> TYPES = (ctx, builder) ->
		SharedSuggestionProvider.suggest(Arrays.stream(WorldType.values()).map(WorldType::id), builder);

	private static final SuggestionProvider<CommandSourceStack> DIMS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(List.of("all", "solo"), builder);

	private static final SuggestionProvider<CommandSourceStack> GROUPS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(Groups.groupNames(), builder);

	private static final SuggestionProvider<CommandSourceStack> PORTALS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(PortalManager.portals().stream().map(Portal::name), builder);

	private static final SuggestionProvider<CommandSourceStack> TRAVELS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(TravelManager.points().stream().map(TravelPoint::name), builder);

	private static final SuggestionProvider<CommandSourceStack> WORLD_ACCESS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(WorldDefinition.ACCESS_MODES, builder);

	private static final SuggestionProvider<CommandSourceStack> ACCESS_MODES = (ctx, builder) ->
		SharedSuggestionProvider.suggest(List.of("everyone", "op", "players"), builder);

	private static final SuggestionProvider<CommandSourceStack> PLAYER_NAMES = (ctx, builder) ->
		SharedSuggestionProvider.suggest(ctx.getSource().getServer().getPlayerList().getPlayers().stream().map(p -> p.getGameProfile().name()), builder);

	private static final SuggestionProvider<CommandSourceStack> COLORS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(PortalManager.colorNames(), builder);

	private static final SuggestionProvider<CommandSourceStack> MODES = (ctx, builder) ->
		SharedSuggestionProvider.suggest(List.of("survival", "creative", "adventure", "spectator", "none"), builder);

	private static final SuggestionProvider<CommandSourceStack> DIFFICULTIES = (ctx, builder) ->
		SharedSuggestionProvider.suggest(List.of("peaceful", "easy", "normal", "hard", "none"), builder);

	private static final SuggestionProvider<CommandSourceStack> LOADED_WORLDS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(WorldManager.definitions().stream().filter(d -> !d.unloaded()).map(WorldDefinition::name), builder);

	private static final SuggestionProvider<CommandSourceStack> TEMP_WORLDS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(WorldManager.definitions().stream().filter(WorldDefinition::temporary).map(WorldDefinition::name), builder);

	private static final SuggestionProvider<CommandSourceStack> UNLOADED_WORLDS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(WorldManager.definitions().stream().filter(WorldDefinition::unloaded).map(WorldDefinition::name), builder);

	private static final SuggestionProvider<CommandSourceStack> HARDCORE_WORLDS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(WorldManager.definitions().stream().filter(WorldDefinition::hardcore).map(WorldDefinition::name), builder);

	private static final SuggestionProvider<CommandSourceStack> DEAD_PLAYERS = (ctx, builder) -> {
		String world = StringArgumentType.getString(ctx, "world");
		return SharedSuggestionProvider.suggest(HardcoreManager.deadPlayers(world).values(), builder);
	};

	private static final SuggestionProvider<CommandSourceStack> IMPORT_SOURCES = (ctx, builder) ->
		SharedSuggestionProvider.suggest(WorldImporter.candidates(ctx.getSource().getServer()).stream()
			.map(c -> c.contains("/") || c.contains(" ") ? "\"" + c + "\"" : c), builder);

	private static final SuggestionProvider<CommandSourceStack> IMPORT_OPTIONS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(List.of("players", "noplayers", "hardcore", "seed="), builder);

	private static final SuggestionProvider<CommandSourceStack> ASPECTS = (ctx, builder) ->
		SharedSuggestionProvider.suggest(Arrays.stream(Aspect.values()).map(a -> a.id), builder);

	private MvCommand() {}

	/**
	 * Befehlsstruktur: /mv <bereich> <aktion> ... mit den Bereichen world, group, portal und config. Dazu kommen
	 * /mv help, /mv confirm und die Kurzform /mv tp.
	 */
	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		// Das Wurzel-Kommando ist fuer alle sichtbar; jede Unterfunktion prueft ihre Berechtigung selbst (tp ueber Rechte-Knoten).
		LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("mv");

		root.then(Commands.literal("help")
			.executes(ctx -> help(ctx, null))
			.then(Commands.argument("section", StringArgumentType.word())
				.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(HelpData.SECTIONS.keySet(), builder))
				.executes(ctx -> help(ctx, StringArgumentType.getString(ctx, "section")))));
		root.then(Commands.literal("confirm").requires(OP).executes(MvCommand::confirm));
		root.then(tpNode()); // Kurzform fuer /mv world tp
		root.then(Commands.literal("menu").executes(MvCommand::menu));
		root.then(Commands.literal("back").executes(MvCommand::back));
		root.then(Commands.literal("version").executes(MvCommand::version));
		root.then(worldNode());
		root.then(groupNode());
		root.then(Commands.literal("wand").requires(OP).executes(MvCommand::portalWand));
		root.then(portalNode());
		root.then(travelNode());
		root.then(configNode());

		dispatcher.register(root);
		dispatcher.register(Commands.literal("multiverse").redirect(dispatcher.getRoot().getChild("mv")));
	}

	private static LiteralArgumentBuilder<CommandSourceStack> tpNode() {
		return Commands.literal("tp")
			.then(Commands.argument("world", StringArgumentType.word()).suggests(TP_WORLDS)
				.executes(ctx -> tp(ctx, ctx.getSource().getPlayerOrException()))
				.then(Commands.argument("player", EntityArgument.player())
					.executes(ctx -> tp(ctx, EntityArgument.getPlayer(ctx, "player")))));
	}

	/** /mv world create|list|info|tp|load|unload|delete|rename|clone|import|set|dead|revive */
	private static LiteralArgumentBuilder<CommandSourceStack> worldNode() {
		return Commands.literal("world")
			.then(Commands.literal("create").requires(OP)
				.then(Commands.argument("name", StringArgumentType.word())
					.executes(ctx -> create(ctx, WorldType.NORMAL, null, null))
					.then(Commands.argument("type", StringArgumentType.word()).suggests(TYPES)
						.executes(ctx -> create(ctx, parseType(ctx), null, null))
						.then(Commands.argument("seed", StringArgumentType.string())
							.executes(ctx -> create(ctx, parseType(ctx), StringArgumentType.getString(ctx, "seed"), null))
							.then(Commands.argument("dims", StringArgumentType.word()).suggests(DIMS)
								.executes(ctx -> create(ctx, parseType(ctx), StringArgumentType.getString(ctx, "seed"),
									StringArgumentType.getString(ctx, "dims"))))))))
			.then(Commands.literal("temp").requires(OP)
				.then(Commands.literal("create")
					.executes(ctx -> createWorld(ctx, dev.multiverse.world.TempWorlds.newName(), WorldType.NORMAL, null, null, true))
					.then(Commands.argument("name", StringArgumentType.word())
						.executes(ctx -> createWorld(ctx, StringArgumentType.getString(ctx, "name"), WorldType.NORMAL, null, null, true))
						.then(Commands.argument("type", StringArgumentType.word()).suggests(TYPES)
							.executes(ctx -> createWorld(ctx, StringArgumentType.getString(ctx, "name"), parseType(ctx), null, null, true))
							.then(Commands.argument("seed", StringArgumentType.string())
								.executes(ctx -> createWorld(ctx, StringArgumentType.getString(ctx, "name"), parseType(ctx), StringArgumentType.getString(ctx, "seed"), null, true))))))
				.then(Commands.literal("leave")
					.executes(ctx -> tempLeave(ctx, java.util.List.of(ctx.getSource().getPlayerOrException())))
					.then(Commands.argument("players", EntityArgument.players())
						.executes(ctx -> tempLeave(ctx, EntityArgument.getPlayers(ctx, "players")))))
				.then(Commands.literal("delete")
					.then(Commands.argument("name", StringArgumentType.word()).suggests(TEMP_WORLDS).executes(MvCommand::tempDelete))))
			.then(Commands.literal("list").requires(OP).executes(MvCommand::list))
			.then(Commands.literal("info").requires(OP)
				.executes(ctx -> worldInfo(ctx, false))
				.then(Commands.argument("world", StringArgumentType.word()).suggests(GROUP_WORLDS)
					.executes(ctx -> worldInfo(ctx, true))))
			.then(tpNode())
			.then(Commands.literal("load").requires(OP)
				.then(Commands.argument("world", StringArgumentType.word()).suggests(UNLOADED_WORLDS).executes(MvCommand::load)))
			.then(Commands.literal("unload").requires(OP)
				.then(Commands.argument("world", StringArgumentType.word()).suggests(LOADED_WORLDS).executes(MvCommand::unload)))
			.then(Commands.literal("delete").requires(OP)
				.then(Commands.argument("name", StringArgumentType.word()).suggests(CUSTOM_WORLDS)
					.executes(ctx -> delete(ctx, false))
					.then(Commands.literal("purge").executes(ctx -> delete(ctx, true)))))
			.then(Commands.literal("rename").requires(OP)
				.then(Commands.argument("world", StringArgumentType.word()).suggests(CUSTOM_WORLDS)
					.then(Commands.argument("newname", StringArgumentType.word()).executes(MvCommand::worldRename))))
			.then(Commands.literal("clone").requires(OP)
				.then(Commands.argument("world", StringArgumentType.word()).suggests(CUSTOM_WORLDS)
					.then(Commands.argument("newname", StringArgumentType.word()).executes(MvCommand::worldClone))))
			.then(Commands.literal("reset").requires(OP)
				.then(Commands.argument("world", StringArgumentType.word()).suggests(CUSTOM_WORLDS)
					.executes(ctx -> worldReset(ctx, null))
					.then(Commands.argument("seed", StringArgumentType.string()).executes(ctx -> worldReset(ctx, StringArgumentType.getString(ctx, "seed"))))))
			.then(Commands.literal("import").requires(OP)
				.executes(MvCommand::importDialog)
				.then(Commands.argument("source", StringArgumentType.string()).suggests(IMPORT_SOURCES)
					.then(Commands.argument("name", StringArgumentType.word())
						.executes(ctx -> importWorld(ctx, ""))
						.then(Commands.argument("options", StringArgumentType.greedyString()).suggests(IMPORT_OPTIONS)
							.executes(ctx -> importWorld(ctx, StringArgumentType.getString(ctx, "options")))))))
			.then(Commands.literal("set").requires(OP)
				.then(Commands.argument("world", StringArgumentType.word()).suggests(CUSTOM_WORLDS)
					.then(Commands.literal("difficulty")
						.then(Commands.argument("value", StringArgumentType.word()).suggests(DIFFICULTIES).executes(MvCommand::worldDifficulty)))
					.then(Commands.literal("access")
						.then(Commands.argument("mode", StringArgumentType.word()).suggests(WORLD_ACCESS).executes(MvCommand::worldAccess)))
					.then(Commands.literal("player")
						.then(Commands.literal("add")
							.then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYER_NAMES).executes(ctx -> worldAllow(ctx, true))))
						.then(Commands.literal("remove")
							.then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYER_NAMES).executes(ctx -> worldAllow(ctx, false)))))
					.then(Commands.literal("spawnprotection")
						.executes(MvCommand::worldProtectionShow)
						.then(Commands.literal("off").executes(ctx -> worldProtection(ctx, 0)))
						.then(Commands.argument("radius", IntegerArgumentType.integer(1, 1000)).executes(ctx -> worldProtection(ctx, IntegerArgumentType.getInteger(ctx, "radius")))))
					.then(Commands.literal("border")
						.executes(MvCommand::worldBorderShow)
						.then(Commands.literal("off").executes(ctx -> worldBorder(ctx, null)))
						.then(Commands.argument("size", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(1.0, 59999968.0))
							.executes(ctx -> worldBorder(ctx, com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "size")))))
					.then(Commands.literal("pvp")
						.then(Commands.argument("on", BoolArgumentType.bool()).executes(ctx -> worldPvp(ctx, true))))
					.then(Commands.literal("hardcore")
						.then(Commands.argument("on", BoolArgumentType.bool()).executes(MvCommand::worldHardcore)))
					.then(Commands.literal("spawn")
						.then(Commands.literal("reset").executes(MvCommand::worldSpawnReset)))))
			.then(Commands.literal("dead").requires(OP)
				.then(Commands.argument("world", StringArgumentType.word()).suggests(HARDCORE_WORLDS).executes(MvCommand::hardcoreDead)))
			.then(Commands.literal("revive").requires(OP)
				.then(Commands.argument("world", StringArgumentType.word()).suggests(HARDCORE_WORLDS)
					.then(Commands.argument("player", StringArgumentType.word()).suggests(DEAD_PLAYERS).executes(MvCommand::hardcoreRevive))));
	}

	/** /mv group list|info|add|remove|rename|set */
	private static LiteralArgumentBuilder<CommandSourceStack> groupNode() {
		return Commands.literal("group").requires(OP)
			.then(Commands.literal("list").executes(MvCommand::groupList))
			.then(Commands.literal("info")
				.then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS).executes(MvCommand::groupInfo)))
			.then(Commands.literal("add")
				.then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
					.then(Commands.argument("world", StringArgumentType.word()).suggests(GROUP_WORLDS).executes(MvCommand::groupSet))))
			.then(Commands.literal("remove")
				.then(Commands.argument("world", StringArgumentType.word()).suggests(GROUP_WORLDS).executes(MvCommand::groupReset)))
			.then(Commands.literal("rename")
				.then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
					.then(Commands.argument("newname", StringArgumentType.word()).executes(MvCommand::groupRename))))
			.then(Commands.literal("set")
				.then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
					.then(Commands.literal("gamemode")
						.then(Commands.argument("mode", StringArgumentType.word()).suggests(MODES).executes(MvCommand::groupGamemode)))
					.then(Commands.literal("difficulty")
						.then(Commands.argument("value", StringArgumentType.word()).suggests(DIFFICULTIES).executes(MvCommand::groupDifficulty)))));
	}

	/** /mv travel create|delete|list|info|tp|set|player */
	private static LiteralArgumentBuilder<CommandSourceStack> travelNode() {
		return Commands.literal("travel").requires(OP)
			.then(Commands.literal("create")
				.then(Commands.argument("name", StringArgumentType.word())
					.then(Commands.argument("world", StringArgumentType.word()).suggests(ALL_DIMS)
						.executes(ctx -> travelCreate(ctx, false))
						.then(Commands.argument("pos", Vec3Argument.vec3()).executes(ctx -> travelCreate(ctx, true))))))
			.then(Commands.literal("delete")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(TRAVELS).executes(MvCommand::travelDelete)))
			.then(Commands.literal("list").executes(MvCommand::travelList))
			.then(Commands.literal("info")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(TRAVELS).executes(MvCommand::travelInfo)))
			.then(Commands.literal("tp")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(TRAVELS).executes(MvCommand::travelTp)))
			.then(Commands.literal("set")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(TRAVELS)
					.then(Commands.literal("target")
						.then(Commands.argument("world", StringArgumentType.word()).suggests(ALL_DIMS)
							.executes(ctx -> travelTarget(ctx, false))
							.then(Commands.argument("pos", Vec3Argument.vec3()).executes(ctx -> travelTarget(ctx, true)))))
					.then(Commands.literal("portal")
						.then(Commands.argument("portal", StringArgumentType.word()).suggests(PORTALS).executes(ctx -> travelLink(ctx, "portal:", "portal"))))
					.then(Commands.literal("travel")
						.then(Commands.argument("other", StringArgumentType.word()).suggests(TRAVELS).executes(ctx -> travelLink(ctx, "travel:", "other"))))
					.then(Commands.literal("name")
						.then(Commands.argument("newname", StringArgumentType.word()).executes(MvCommand::travelRename)))
					.then(Commands.literal("access")
						.then(Commands.argument("mode", StringArgumentType.word()).suggests(ACCESS_MODES).executes(MvCommand::travelAccess)))))
			.then(Commands.literal("player")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(TRAVELS)
					.then(Commands.literal("add")
						.then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYER_NAMES).executes(ctx -> travelAllow(ctx, true))))
					.then(Commands.literal("remove")
						.then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYER_NAMES).executes(ctx -> travelAllow(ctx, false))))));
	}

	/** /mv portal select|create|delete|list|info|tp|set|link|player */
	private static LiteralArgumentBuilder<CommandSourceStack> portalNode() {
		return Commands.literal("portal").requires(OP)
			.then(Commands.literal("select")
				.then(Commands.literal("pos1").executes(ctx -> portalPos(ctx, 1)))
				.then(Commands.literal("pos2").executes(ctx -> portalPos(ctx, 2))))
			.then(Commands.literal("create")
				.then(Commands.argument("name", StringArgumentType.word())
					.then(Commands.argument("target", StringArgumentType.word()).suggests(ALL_DIMS)
						.executes(ctx -> portalCreate(ctx, "cyan"))
						.then(Commands.argument("color", StringArgumentType.word()).suggests(COLORS)
							.executes(ctx -> portalCreate(ctx, StringArgumentType.getString(ctx, "color")))))))
			.then(Commands.literal("delete")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(PORTALS).executes(MvCommand::portalDelete)))
			.then(Commands.literal("list").executes(MvCommand::portalList))
			.then(Commands.literal("info")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(PORTALS).executes(MvCommand::portalInfo)))
			.then(Commands.literal("tp")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(PORTALS).executes(MvCommand::portalTp)))
			.then(Commands.literal("set")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(PORTALS)
					.then(Commands.literal("target")
						.then(Commands.argument("world", StringArgumentType.word()).suggests(ALL_DIMS)
							.executes(ctx -> portalTarget(ctx, false))
							.then(Commands.argument("pos", Vec3Argument.vec3()).executes(ctx -> portalTarget(ctx, true)))))
					.then(Commands.literal("color")
						.then(Commands.argument("color", StringArgumentType.word()).suggests(COLORS).executes(MvCommand::portalColor)))
					.then(Commands.literal("name")
						.then(Commands.argument("newname", StringArgumentType.word()).executes(MvCommand::portalRename)))
					.then(Commands.literal("area").executes(MvCommand::portalMove))
					.then(Commands.literal("access")
						.then(Commands.argument("mode", StringArgumentType.word()).suggests(ACCESS_MODES).executes(MvCommand::portalAccess)))))
			.then(Commands.literal("link")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(PORTALS)
					.then(Commands.argument("other", StringArgumentType.word()).suggests(PORTALS)
						.executes(ctx -> portalLink(ctx, false))
						.then(Commands.literal("oneway").executes(ctx -> portalLink(ctx, true))))))
			.then(Commands.literal("player")
				.then(Commands.argument("name", StringArgumentType.word()).suggests(PORTALS)
					.then(Commands.literal("add")
						.then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYER_NAMES).executes(ctx -> portalAllow(ctx, true))))
					.then(Commands.literal("remove")
						.then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYER_NAMES).executes(ctx -> portalAllow(ctx, false))))));
	}

	/** /mv config language|isolate */
	private static LiteralArgumentBuilder<CommandSourceStack> configNode() {
		return Commands.literal("config").requires(OP)
			.then(Commands.literal("language")
				.executes(MvCommand::languageShow)
				.then(Commands.argument("mode", StringArgumentType.word()).suggests((ctx, builder) -> SharedSuggestionProvider.suggest(List.of("auto", "de", "en"), builder))
					.executes(MvCommand::languageSet)))
			.then(Commands.literal("autounload")
				.executes(MvCommand::autoUnloadShow)
				.then(Commands.argument("minutes", IntegerArgumentType.integer(0, 10080)).executes(MvCommand::autoUnloadSet)))
			.then(Commands.literal("worldtitle")
				.executes(MvCommand::worldTitleShow)
				.then(Commands.argument("on", BoolArgumentType.bool()).executes(MvCommand::worldTitleSet)))
			.then(Commands.literal("autoload")
				.executes(MvCommand::autoLoadShow)
				.then(Commands.argument("on", BoolArgumentType.bool()).executes(MvCommand::autoLoadSet)))
			.then(Commands.literal("isolate")
				.executes(MvCommand::isolateShow)
				.then(Commands.argument("aspect", StringArgumentType.word()).suggests(ASPECTS)
					.then(Commands.argument("on", BoolArgumentType.bool()).executes(MvCommand::isolateSet))));
	}

	// --- Welten -------------------------------------------------------------------------------

	private static WorldType parseType(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		String id = StringArgumentType.getString(ctx, "type");
		WorldType type = WorldType.byId(id);
		if (type == null) {
			throw new SimpleCommandExceptionType(Lang.lit(ctx.getSource(), "Unbekannter Typ '" + id + "'. Erlaubt: normal, nether, end, flat, void")).create();
		}
		return type;
	}

	private static int create(CommandContext<CommandSourceStack> ctx, WorldType type, String seedText, String dims) {
		return createWorld(ctx, StringArgumentType.getString(ctx, "name"), type, seedText, dims, false);
	}

	private static int createWorld(CommandContext<CommandSourceStack> ctx, String name, WorldType type, String seedText, String dims, boolean temporary) {
		CommandSourceStack source = ctx.getSource();

		if (!NAME.matcher(name).matches()) {
			source.sendFailure(Lang.lit(source, "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		if (dims != null && !dims.equals("all") && !dims.equals("solo")) {
			source.sendFailure(Lang.lit(source, "Unbekannte Angabe '" + dims + "'. Erlaubt: all (mit Nether und End) oder solo (nur eine Dimension)."));
			return 0;
		}
		boolean withNetherEnd = dims != null ? dims.equals("all") : type == WorldType.NORMAL;
		long seed = parseSeed(seedText);
		WorldDefinition def = new WorldDefinition(name, type, seed, withNetherEnd, withNetherEnd).withTemporary(temporary);
		if (!WorldManager.isFree(def)) {
			source.sendFailure(Lang.lit(source, "Der Name '" + name + "' (oder " + name + "_nether / " + name + "_the_end) ist bereits vergeben."));
			return 0;
		}
		MinecraftServer server = source.getServer();
		String what = withNetherEnd ? type.id() + " mit Nether und End" : type.id();
		source.sendSuccess(() -> Lang.lit(source, "Erstelle Welt '" + name + "' (" + what + ", Seed " + seed + ") ..."), true);
		// Erst nach dem aktuellen Tick, damit die Level-Map nicht waehrend der Iteration veraendert wird.
		server.execute(() -> {
			try {
				ServerLevel created = WorldManager.create(server, def);
				source.sendSuccess(() -> Lang.lit(source, "Welt '" + name + "' erstellt" + (temporary ? " (temporaer: wird beim Beenden des Servers geloescht)" : "") + ". Mit /mv tp " + name + " betreten."), true);
				server.execute(() -> WorldManager.ensureSpawn(created));
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("World could not be created", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Erstellen: " + e));
			}
		});
		return 1;
	}

	private static long parseSeed(String text) {
		if (text == null || text.isBlank()) {
			return new Random().nextLong();
		}
		try {
			return Long.parseLong(text.trim());
		} catch (NumberFormatException e) {
			return text.trim().hashCode();
		}
	}

	private static int tp(CommandContext<CommandSourceStack> ctx, ServerPlayer player) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "world");
		boolean self = source.getEntity() != null && source.getEntity().getUUID().equals(player.getUUID());
		if (!mayTeleport(source, name) || !(self || OP.test(source))) {
			source.sendFailure(Lang.lit(source, "Dazu hast du keine Berechtigung."));
			return 0;
		}
		ServerLevel target = WorldManager.resolve(server, name);
		if (target == null && dev.multiverse.world.AutoWorlds.ensureLoaded(server, name)) {
			target = WorldManager.resolve(server, name);
		}
		if (target == null) {
			WorldDefinition unloaded = WorldManager.definition(name.replaceFirst("(_nether|_the_end)$", ""));
			source.sendFailure(Lang.lit(source, unloaded != null && unloaded.unloaded()
				? "Die Welt '" + unloaded.name() + "' ist entladen. Mit /mv world load " + unloaded.name() + " laden."
				: "Unbekannte Welt '" + name + "'. /mv world list zeigt alle Welten."));
			return 0;
		}
		SafeSpawn.teleport(player, target);
		return 1;
	}

	/** Eine Zeile mit allen wichtigen Daten einer Welt (fuer list und info). */
	private static String describe(WorldDefinition def) {
		String dims = String.join(", ", WorldManager.dimNames(def));
		return def.name() + " (" + def.type().id() + ", Seed " + def.seed() + ")  [Gruppe: " + Groups.groupOfWorld(def.name()) + "]"
			+ (def.difficulty() != null ? "  [Schwierigkeit: " + def.difficulty() + "]" : "")
			+ (def.spawn() != null ? "  [Spawn: " + def.spawn().x() + " " + def.spawn().y() + " " + def.spawn().z() + "]" : "")
			+ (def.accessMode().equals(WorldDefinition.ACCESS_DEFAULT) ? "" : "  [Zugang: " + def.accessMode() + "]")
			+ (def.protectionRadius() > 0 ? "  [Spawn-Schutz: " + def.protectionRadius() + "]" : "")
			+ (def.hardcore() ? "  [Hardcore]" : "") + (def.temporary() ? "  [TEMPORAER]" : "") + (def.unloaded() ? "  [ENTLADEN]" : "") + "  Dimensionen: " + dims;
	}

	private static int list(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		source.sendSuccess(() -> Lang.lit(source, "vanilla: overworld, nether, end  [Gruppe: " + Groups.groupOfWorld(WorldManager.VANILLA) + "]"), false);
		var defs = WorldManager.definitions();
		if (defs.isEmpty()) {
			source.sendSuccess(() -> Lang.lit(source, "Keine Multiverse-Welten. Erstellen mit /mv world create <name> [normal|nether|end|flat|void] [seed] [all|solo]"), false);
		}
		for (WorldDefinition def : defs) {
			source.sendSuccess(() -> Lang.lit(source, describe(def)), false);
		}
		return defs.size();
	}

	/** /mv world info [name]: Details einer Welt; ohne Namen die Welt, in der der Spieler steht. */
	private static int worldInfo(CommandContext<CommandSourceStack> ctx, boolean named) throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name;
		if (named) {
			name = StringArgumentType.getString(ctx, "world");
		} else {
			var dim = source.getPlayerOrException().level().dimension();
			source.sendSuccess(() -> Lang.lit(source, "Dimension: " + dim.identifier() + "  Welt: " + WorldManager.worldNameOf(dim) + "  Gruppe: " + Groups.groupOf(dim)), false);
			name = WorldManager.worldNameOf(dim);
		}
		if (name.equals(WorldManager.VANILLA)) {
			source.sendSuccess(() -> Lang.lit(source, "vanilla: overworld, nether, end  [Gruppe: " + Groups.groupOfWorld(WorldManager.VANILLA) + "]"), false);
			return 1;
		}
		WorldDefinition def = WorldManager.definition(name);
		if (def == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'."));
			return 0;
		}
		ServerLevel level = WorldManager.level(server, name);
		if (level != null) {
			WorldManager.ensureSpawn(level); // speichert den Spawn bei Bedarf
		}
		WorldDefinition fresh = WorldManager.definition(name);
		source.sendSuccess(() -> Lang.lit(source, describe(fresh)), false);
		var settings = dev.multiverse.world.WorldSettings.of(WorldManager.keyFor(name));
		if (level != null && settings != null) {
			boolean pvp = settings.rules().get(net.minecraft.world.level.gamerules.GameRules.PVP);
			var pos = SafeSpawn.find(level);
			source.sendSuccess(() -> Lang.lit(source, (pvp ? "PvP: an" : "PvP: aus") + "  Spawn-Punkt fuer Teleport/Respawn: "
				+ pos.getX() + " " + pos.getY() + " " + pos.getZ()), false);
		}
		return 1;
	}

	private static int version(CommandContext<CommandSourceStack> ctx) {
		String v = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer(MultiverseMod.MOD_ID)
			.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
		String mc = net.minecraft.SharedConstants.getCurrentVersion().name();
		ctx.getSource().sendSuccess(() -> Component.literal("Multiverse " + v + " (Minecraft " + mc + ")"), false);
		return 1;
	}

	/** /mv back: zurueck zur Position vor dem letzten Teleport (nochmal eingeben wechselt wieder hin und her). */
	private static int back(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		ServerPlayer player = source.getPlayerOrException();
		var spot = dev.multiverse.world.BackManager.last(player);
		if (spot == null) {
			source.sendFailure(Lang.lit(source, "Es gibt noch keinen Ort, zu dem du zurueck kannst."));
			return 0;
		}
		if (!mayTeleport(source, dev.multiverse.world.BackManager.permissionName(spot.dim()))) {
			source.sendFailure(Lang.lit(source, "Dazu hast du keine Berechtigung."));
			return 0;
		}
		if (!dev.multiverse.world.BackManager.back(player, spot)) {
			source.sendFailure(Lang.lit(source, "Der Ort existiert nicht mehr (die Welt ist nicht mehr vorhanden oder nicht ladbar)."));
			return 0;
		}
		return 1;
	}

	/** /mv menu: Fenster mit allen Welten, in die der Spieler darf (Klick = Teleport). */
	private static int menu(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		// Pro Welt eine Schaltflaeche (Overworld); Nether und End nur zusaetzlich fuer Ops.
		List<String> main = new ArrayList<>(List.of("overworld"));
		List<String> extra = new ArrayList<>(List.of("nether", "end"));
		for (WorldDefinition def : WorldManager.definitions()) {
			main.add(def.name());
			for (String dim : WorldManager.dimNames(def)) {
				if (!dim.equals(def.name())) {
					extra.add(dim);
				}
			}
		}
		List<String> allowed = main.stream().filter(n -> mayTeleport(source, n)).toList();
		List<String> allowedExtra = OP.test(source) ? extra : List.of();
		ServerPlayer player = source.getPlayer();
		try {
			var dialog = dev.multiverse.world.MenuDialog.build(allowed, allowedExtra, Lang.english(source));
			dev.multiverse.world.ImportDialog.validate(server, dialog);
			if (player == null) {
				source.sendSuccess(() -> Lang.lit(source, "Welten: " + String.join(", ", allowed)), false);
				return allowed.size();
			}
			player.openDialog(dialog);
			return allowed.size();
		} catch (Exception e) {
			MultiverseMod.LOGGER.error("Menu dialog could not be created", e);
			source.sendFailure(Lang.lit(source, "Dialog nicht verfuegbar: " + e + ". Nutze /mv tp <dimension>."));
			return 0;
		}
	}

	private static int worldReset(CommandContext<CommandSourceStack> ctx, String seedText) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "world");
		if (WorldManager.definition(name) == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'. /mv world list zeigt alle Welten."));
			return 0;
		}
		Long seed = null;
		if (seedText != null) {
			seed = seedText.equalsIgnoreCase("random") ? Long.valueOf(new Random().nextLong()) : Long.valueOf(parseSeed(seedText));
		}
		final Long newSeed = seed;
		String warning = "ACHTUNG: Welt '" + name + "' wird neu erzeugt" + (newSeed != null ? " (neuer Seed " + newSeed + ")" : " (gleicher Seed)")
			+ ". Gelaende, Bauwerke und Entities gehen UNWIDERRUFLICH verloren; Einstellungen, Portale, Gruppen und Spielerdaten bleiben.";
		askConfirmation(source, warning, () -> server.execute(() -> {
			try {
				WorldManager.reset(server, name, newSeed);
				source.sendSuccess(() -> Lang.lit(source, "Welt '" + name + "' wurde zurueckgesetzt."), true);
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("World could not be reset", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Zuruecksetzen: " + e));
			}
		}));
		return 1;
	}

	private static int tempLeave(CommandContext<CommandSourceStack> ctx, java.util.Collection<ServerPlayer> players) {
		CommandSourceStack source = ctx.getSource();
		int n = 0;
		for (ServerPlayer p : players) {
			if (dev.multiverse.world.TempWorlds.isTemporary(p.level().dimension())) {
				dev.multiverse.world.TempWorlds.sendHome(p);
				n++;
			}
		}
		int count = n;
		source.sendSuccess(() -> Lang.lit(source, count + " Spieler zurueck zum Herkunftsort geschickt."), true);
		return n;
	}

	private static int tempDelete(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "name");
		WorldDefinition def = WorldManager.definition(name);
		if (def == null || !def.temporary()) {
			source.sendFailure(Lang.lit(source, "Keine temporaere Welt '" + name + "'. Normale Welten loescht /mv world delete."));
			return 0;
		}
		server.execute(() -> {
			try {
				dev.multiverse.world.TempWorlds.remove(server, name);
				source.sendSuccess(() -> Lang.lit(source, "Temporaere Welt '" + name + "' geloescht. Spieler darin sind zu ihrem Herkunftsort zurueckgekehrt."), true);
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("Temporary world could not be removed", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Entfernen: " + e));
			}
		});
		return 1;
	}

	private static int delete(CommandContext<CommandSourceStack> ctx, boolean purge) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "name");
		if (WorldManager.definition(name) == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'."));
			return 0;
		}
		String warning = purge
			? "ACHTUNG: Welt '" + name + "' wird samt ALLEN Daten UNWIDERRUFLICH geloescht."
			: "Welt '" + name + "' wird entladen und aus der Liste entfernt (die Daten bleiben auf der Platte).";
		askConfirmation(source, warning, () -> server.execute(() -> {
			try {
				WorldManager.delete(server, name, purge);
				Groups.forget(server, name);
				source.sendSuccess(() -> Lang.lit(source, "Welt '" + name + "' entfernt" + (purge ? " (Daten geloescht)." : " (Daten bleiben auf der Platte).")), true);
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("World could not be removed", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Entfernen: " + e));
			}
		}));
		return 1;
	}

	/** /mv help [bereich]: ohne Bereich eine Uebersicht, mit Bereich die Befehle dazu. Nicht-Ops sehen nur, was sie benutzen duerfen. */
	private static int help(CommandContext<CommandSourceStack> ctx, String section) {
		CommandSourceStack source = ctx.getSource();
		if (!OP.test(source)) {
			source.sendSuccess(() -> Lang.lit(source, "Fuer dich verfuegbar: /mv menu (Weltenauswahl), /mv tp <dimension> und /mv back (nur Welten, fuer die du eine Berechtigung hast)."), false);
			return 1;
		}
		if (section == null) {
			source.sendSuccess(() -> Lang.lit(source, "Bereiche (anklicken oder /mv help <bereich>):"), false);
			HelpData.SECTIONS.forEach((id, sec) -> source.sendSuccess(() -> Component.literal("  /mv help " + id)
				.withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand("/mv help " + id)))
				.append(Lang.lit(source, "  -  " + sec.summary())), false));
			return HelpData.SECTIONS.size();
		}
		HelpData.Section sec = HelpData.SECTIONS.get(section);
		if (sec == null) {
			source.sendFailure(Lang.lit(source, "Unbekannter Hilfe-Bereich. Erlaubt: world, group, portal, config"));
			return 0;
		}
		source.sendSuccess(() -> Lang.lit(source, "Multiverse-Hilfe: " + section), false);
		for (HelpData.Entry e : sec.entries()) {
			source.sendSuccess(() -> Lang.lit(source, e.usage().isEmpty() ? e.description() : e.usage() + "  -  " + e.description()), false);
		}
		return sec.entries().size();
	}

	private static int autoUnloadShow(CommandContext<CommandSourceStack> ctx) {
		int m = dev.multiverse.world.AutoWorlds.unloadMinutes();
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), m <= 0
			? "Leere Welten werden nicht automatisch entladen. Aendern: /mv config autounload <minuten>"
			: "Leere Welten werden nach " + m + " Minute(n) automatisch entladen. Aendern: /mv config autounload <minuten> (0 = aus)"), false);
		return 1;
	}

	private static int autoUnloadSet(CommandContext<CommandSourceStack> ctx) {
		int m = IntegerArgumentType.getInteger(ctx, "minutes");
		dev.multiverse.world.AutoWorlds.setUnloadMinutes(ctx.getSource().getServer(), m);
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), m <= 0
			? "Automatisches Entladen ist aus."
			: "Leere Welten werden nach " + m + " Minute(n) automatisch entladen."), true);
		return 1;
	}

	private static int worldTitleShow(CommandContext<CommandSourceStack> ctx) {
		boolean on = dev.multiverse.world.AutoWorlds.worldTitle();
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), on
			? "Beim Wechsel in eine andere Welt erscheint ihr Name kurz ueber der Hotbar."
			: "Beim Weltwechsel wird kein Name angezeigt. Einschalten: /mv config worldtitle true"), false);
		return 1;
	}

	private static int worldTitleSet(CommandContext<CommandSourceStack> ctx) {
		dev.multiverse.world.AutoWorlds.setWorldTitle(ctx.getSource().getServer(), BoolArgumentType.getBool(ctx, "on"));
		return worldTitleShow(ctx);
	}

	private static int autoLoadShow(CommandContext<CommandSourceStack> ctx) {
		boolean on = dev.multiverse.world.AutoWorlds.autoLoad();
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), on
			? "Entladene Welten werden beim Betreten automatisch geladen."
			: "Entladene Welten muessen mit /mv world load geladen werden."), false);
		return 1;
	}

	private static int autoLoadSet(CommandContext<CommandSourceStack> ctx) {
		boolean on = BoolArgumentType.getBool(ctx, "on");
		dev.multiverse.world.AutoWorlds.setAutoLoad(ctx.getSource().getServer(), on);
		return autoLoadShow(ctx);
	}

	private static int languageShow(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		Lang.Mode mode = Lang.mode();
		source.sendSuccess(() -> Lang.lit(source, "Sprache der Meldungen: " + mode.name().toLowerCase(java.util.Locale.ROOT)
			+ (mode == Lang.Mode.AUTO ? " (auto: Spieler nach Client-Sprache, Konsole Deutsch)" : "")), false);
		return 1;
	}

	private static int languageSet(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		Lang.Mode mode = Lang.parse(StringArgumentType.getString(ctx, "mode"), null);
		if (mode == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Sprache. Erlaubt: auto, de, en"));
			return 0;
		}
		Lang.setMode(source.getServer(), mode);
		source.sendSuccess(() -> Lang.lit(source, "Sprache gesetzt auf " + mode.name().toLowerCase(java.util.Locale.ROOT)), true);
		return 1;
	}

	private static int confirm(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		Pending pending = PENDING.remove(senderKey(source));
		if (pending == null) {
			source.sendFailure(Lang.lit(source, "Es wartet nichts auf eine Bestaetigung."));
			return 0;
		}
		if (System.currentTimeMillis() > pending.expires()) {
			source.sendFailure(Lang.lit(source, "Die Bestaetigung ist abgelaufen. Gib den Befehl bitte erneut ein."));
			return 0;
		}
		pending.action().run();
		return 1;
	}

	// --- Import -------------------------------------------------------------------------------

	/** /mv world import ohne Angaben: Dialog-Fenster (Spieler) bzw. Liste der Spielstaende (Konsole). */
	private static int importDialog(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		List<String> sources = WorldImporter.candidates(server);
		try {
			var dialog = dev.multiverse.world.ImportDialog.build(server, sources, Lang.english(source));
			dev.multiverse.world.ImportDialog.validate(server, dialog);
			ServerPlayer player = source.getPlayer();
			if (player != null) {
				player.openDialog(dialog);
				return 1;
			}
		} catch (Exception e) {
			MultiverseMod.LOGGER.error("Import dialog could not be created", e);
			source.sendFailure(Lang.lit(source, "Dialog nicht verfuegbar: " + e + ". Nutze /mv world import <quelle> <name> [players]."));
			return 0;
		}
		source.sendSuccess(() -> Lang.lit(source, sources.isEmpty()
			? "Keine Spielstaende gefunden. Lege einen Ordner in '" + WorldImporter.IMPORT_DIR + "/' im Serververzeichnis."
			: "Spielstaende: " + String.join(", ", sources) + "  ->  /mv world import <quelle> <name> [players]"), false);
		return sources.size();
	}

	private static int importWorld(CommandContext<CommandSourceStack> ctx, String options) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "name");
		String input = StringArgumentType.getString(ctx, "source");

		boolean players = false;
		boolean hardcore = false;
		Long seedOverride = null;
		for (String token : options.trim().split("\\s+")) {
			if (token.isEmpty()) {
				continue;
			}
			if (token.equals("players")) {
				players = true;
			} else if (token.equals("noplayers")) {
				players = false;
			} else if (token.equals("hardcore")) {
				hardcore = true;
			} else if (token.equals("normalmode")) {
				hardcore = false;
			} else if (token.startsWith("seed=")) {
				try {
					seedOverride = Long.parseLong(token.substring(5));
				} catch (NumberFormatException e) {
					source.sendFailure(Lang.lit(source, "Ungueltiger Seed '" + token.substring(5) + "' (erwartet wird eine Zahl)."));
					return 0;
				}
			} else {
				source.sendFailure(Lang.lit(source, "Unbekannte Option '" + token + "'. Erlaubt: players, noplayers, hardcore, seed=<zahl>"));
				return 0;
			}
		}
		if (!NAME.matcher(name).matches()) {
			source.sendFailure(Lang.lit(source, "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}

		final boolean fPlayers = players;
		final boolean fHardcore = hardcore;
		final Long fSeed = seedOverride;
		if (WorldImporter.isRemote(input) || WorldImporter.isZip(input)) {
			source.sendSuccess(() -> Lang.lit(source, WorldImporter.isRemote(input)
				? "Lade '" + input + "' herunter und entpacke ... (im Hintergrund)"
				: "Entpacke '" + input + "' ... (im Hintergrund)"), true);
		}
		WorldImporter.prepare(server, input).whenComplete((prepared, error) -> server.execute(() -> {
			if (error != null) {
				Throwable cause = error;
				while ((cause instanceof java.util.concurrent.CompletionException || cause instanceof java.io.UncheckedIOException) && cause.getCause() != null) {
					cause = cause.getCause();
				}
				source.sendFailure(Lang.lit(source, cause.getMessage() != null ? cause.getMessage()
					: "Die Quelle konnte nicht geladen werden (" + cause.getClass().getSimpleName() + ")."));
				return;
			}
			startImport(source, input, name, fPlayers, fHardcore, fSeed, prepared);
		}));
		return 1;
	}

	private static void startImport(CommandSourceStack source, String input, String name, boolean players, boolean hardcore, Long seedOverride,
		WorldImporter.Prepared prepared) {
		MinecraftServer server = source.getServer();
		WorldImporter.Source src;
		try {
			src = WorldImporter.detect(prepared.root());
		} catch (java.io.IOException e) {
			WorldImporter.deleteTemp(prepared.tempDir());
			source.sendFailure(Lang.lit(source, e.getMessage()));
			return;
		}
		Long seed = seedOverride != null ? seedOverride : WorldImporter.readSeed(src);
		if (seed == null) {
			WorldImporter.deleteTemp(prepared.tempDir());
			source.sendFailure(Lang.lit(source, "Der Seed konnte nicht aus der Quelle gelesen werden. Gib ihn an: /mv world import " + input + " " + name + " seed=<zahl>"));
			return;
		}
		WorldDefinition def = new WorldDefinition(name, WorldType.NORMAL, seed, true, true).withHardcore(hardcore);
		if (!WorldManager.isFree(def) || WorldImporter.targetExists(server, name)) {
			WorldImporter.deleteTemp(prepared.tempDir());
			source.sendFailure(Lang.lit(source, "Der Name '" + name + "' ist schon vergeben oder es liegen noch Daten dafuer im Weltordner."));
			return;
		}

		String layout = src.legacy() ? " (altes Format, ungetestet)" : "";
		source.sendSuccess(() -> Lang.lit(source, "Importiere '" + input + "' als '" + name + "' (Seed " + seed + ")" + layout + " ... Das Kopieren laeuft im Hintergrund."), true);
		final boolean copyPlayers = players;
		java.util.UUID executor = source.getEntity() instanceof ServerPlayer sp ? sp.getUUID() : null;
		WorldImporter.copyAsync(server, src, name, copyPlayers, executor).whenComplete((report, error) -> server.execute(() -> {
			WorldImporter.deleteTemp(prepared.tempDir());
			if (error != null) {
				MultiverseMod.LOGGER.error("Import failed", error);
				WorldImporter.cleanup(server, name);
				source.sendFailure(Lang.lit(source, "Import fehlgeschlagen: " + (error.getCause() != null ? error.getCause().getMessage() : error.getMessage())));
				return;
			}
			try {
				ServerLevel imported = WorldManager.create(server, def);
				server.execute(() -> WorldManager.ensureSpawn(imported));
				source.sendSuccess(() -> Lang.lit(source, "Welt '" + name + "' importiert" + (copyPlayers ? " (inkl. Spielerdaten der Gruppe '" + name + "')" : "")
					+ ". Mit /mv tp " + name + " betreten. Spawn mit /setworldspawn setzen."), true);
				if (report != null) {
					if (report.files() == 0) {
						source.sendFailure(Lang.lit(source, "WARNUNG: In der Quelle wurden keine Spielerdaten gefunden (players/data, playerdata oder level.dat)."));
					} else {
						source.sendSuccess(() -> Lang.lit(source, "Spielerdaten uebernommen: " + report.files() + " Datei(en)"
							+ (report.fromLevelDat() ? " (aus level.dat, Einzelspieler-Stand)" : "") + "."), false);
					}
					if (report.mappedToExecutor()) {
						source.sendSuccess(() -> Lang.lit(source, "Die Spielerdaten gehoerten zu einer anderen UUID und wurden dir zugeordnet."), false);
					}
					if (report.executorMissing()) {
						source.sendFailure(Lang.lit(source, "WARNUNG: Fuer deine UUID gibt es keine Daten in der Quelle. Vorhanden: " + String.join(", ", report.uuids())));
					}
				}
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("World could not be loaded after the import", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Laden der importierten Welt: " + e));
			}
		}));
	}

	// --- Gruppen ------------------------------------------------------------------------------

	private static boolean knownWorld(String world) {
		return world.equals(WorldManager.VANILLA) || WorldManager.definition(world) != null;
	}

	private static String groupLine(String group, List<String> worlds) {
		var mode = Groups.gamemodeOf(group);
		var diff = Groups.difficultyOf(group);
		String extra = (mode != null ? " [" + mode.getName() + "]" : "") + (diff != null ? " [" + diff.getSerializedName() + "]" : "");
		return group + extra + ": " + String.join(", ", worlds);
	}

	private static int groupInfo(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String group = StringArgumentType.getString(ctx, "group");
		if (!Groups.groupNames().contains(group)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Gruppe '" + group + "'. /mv group list zeigt alle Gruppen."));
			return 0;
		}
		List<String> worlds = new ArrayList<>();
		Groups.overview().forEach((world, g) -> {
			if (g.equals(group)) {
				worlds.add(world);
			}
		});
		source.sendSuccess(() -> Lang.lit(source, groupLine(group, worlds)), false);
		return 1;
	}

	private static int groupList(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		var byGroup = new java.util.TreeMap<String, List<String>>();
		Groups.overview().forEach((world, group) -> byGroup.computeIfAbsent(group, g -> new ArrayList<>()).add(world));
		byGroup.forEach((group, worlds) -> source.sendSuccess(() -> Lang.lit(source, groupLine(group, worlds)), false));
		return byGroup.size();
	}

	private static int groupSet(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String world = StringArgumentType.getString(ctx, "world");
		String group = StringArgumentType.getString(ctx, "group");
		if (!knownWorld(world)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Welt '" + world + "'. Erlaubt: vanilla oder eine Multiverse-Welt (/mv world list)."));
			return 0;
		}
		if (!NAME.matcher(group).matches()) {
			source.sendFailure(Lang.lit(source, "Ungueltiger Gruppenname. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		Groups.assign(source.getServer(), world, group);
		source.sendSuccess(() -> Lang.lit(source, "Welt '" + world + "' ist jetzt in Gruppe '" + group + "'. Gilt ab dem naechsten Welt-Wechsel."), true);
		return 1;
	}

	private static int groupGamemode(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String group = StringArgumentType.getString(ctx, "group");
		String modeName = StringArgumentType.getString(ctx, "mode");
		if (!Groups.groupNames().contains(group)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Gruppe '" + group + "'. /mv group list zeigt alle Gruppen."));
			return 0;
		}
		net.minecraft.world.level.GameType mode = null;
		if (!modeName.equals("none")) {
			mode = net.minecraft.world.level.GameType.byName(modeName, null);
			if (mode == null) {
				source.sendFailure(Lang.lit(source, "Unbekannte Spielart. Erlaubt: survival, creative, adventure, spectator, none"));
				return 0;
			}
		}
		Groups.setGamemode(source.getServer(), group, mode);
		source.sendSuccess(() -> Lang.lit(source, modeName.equals("none")
			? "Gruppe '" + group + "' hat keine feste Spielart mehr."
			: "Gruppe '" + group + "': Spielart " + modeName + " wird beim Betreten gesetzt."), true);
		return 1;
	}

	private static net.minecraft.world.Difficulty parseDifficulty(CommandSourceStack source, String value) {
		if (value.equals("none")) {
			return null;
		}
		net.minecraft.world.Difficulty d = net.minecraft.world.Difficulty.byName(value);
		return d;
	}

	private static boolean validDifficulty(String value) {
		return value.equals("none") || net.minecraft.world.Difficulty.byName(value) != null;
	}

	private static int groupDifficulty(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String group = StringArgumentType.getString(ctx, "group");
		String value = StringArgumentType.getString(ctx, "value");
		if (!Groups.groupNames().contains(group)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Gruppe '" + group + "'. /mv group list zeigt alle Gruppen."));
			return 0;
		}
		if (!validDifficulty(value)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Schwierigkeit. Erlaubt: peaceful, easy, normal, hard, none"));
			return 0;
		}
		Groups.setDifficulty(source.getServer(), group, parseDifficulty(source, value));
		source.sendSuccess(() -> Lang.lit(source, value.equals("none")
			? "Gruppe '" + group + "' folgt wieder der Server-Schwierigkeit."
			: "Gruppe '" + group + "': Schwierigkeit " + value + " (gilt fuer ihre Multiverse-Welten, sofern eine Welt keine eigene hat)."), true);
		return 1;
	}

	private static int worldSpawnReset(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "world");
		WorldDefinition def = WorldManager.definition(name);
		if (def == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'."));
			return 0;
		}
		WorldManager.setSpawn(server, WorldManager.keyFor(name), null);
		ServerLevel overworld = WorldManager.level(server, name);
		var pos = overworld != null ? SafeSpawn.find(overworld) : null;
		source.sendSuccess(() -> Lang.lit(source, "Welt '" + name + "': Spawn zurueckgesetzt und neu gesucht" + (pos != null ? ": " + pos.getX() + " " + pos.getY() + " " + pos.getZ() : "") + "."), true);
		return 1;
	}

	private static int worldDifficulty(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String world = StringArgumentType.getString(ctx, "world");
		String value = StringArgumentType.getString(ctx, "value");
		if (WorldManager.definition(world) == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + world + "'. Fuer die Vanilla-Dimensionen gilt die Server-Schwierigkeit (/difficulty)."));
			return 0;
		}
		if (!validDifficulty(value)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Schwierigkeit. Erlaubt: peaceful, easy, normal, hard, none"));
			return 0;
		}
		WorldManager.setWorldDifficulty(source.getServer(), world, parseDifficulty(source, value));
		source.sendSuccess(() -> Lang.lit(source, value.equals("none")
			? "Welt '" + world + "' hat keine eigene Schwierigkeit mehr (Gruppe bzw. Server gelten)."
			: "Welt '" + world + "': Schwierigkeit " + value + " (ueberschreibt die Gruppe)."), true);
		return 1;
	}

	private static int groupRename(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String old = StringArgumentType.getString(ctx, "group");
		String neu = StringArgumentType.getString(ctx, "newname");
		if (!Groups.groupNames().contains(old)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Gruppe '" + old + "'. /mv group list zeigt alle Gruppen."));
			return 0;
		}
		if (!NAME.matcher(neu).matches()) {
			source.sendFailure(Lang.lit(source, "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		if (Groups.nameTaken(server, neu)) {
			source.sendFailure(Lang.lit(source, "Der Name '" + neu + "' ist schon als Gruppe oder Welt vergeben."));
			return 0;
		}
		try {
			Groups.renameGroup(server, old, neu);
		} catch (java.io.IOException e) {
			MultiverseMod.LOGGER.error("Group could not be renamed", e);
			source.sendFailure(Lang.lit(source, "Fehler beim Umbenennen: " + e));
			return 0;
		}
		source.sendSuccess(() -> Lang.lit(source, "Gruppe '" + old + "' heisst jetzt '" + neu + "'. Spielerdaten, Spielart und Schwierigkeit wurden uebernommen."), true);
		return 1;
	}

	private static int worldClone(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String old = StringArgumentType.getString(ctx, "world");
		String neu = StringArgumentType.getString(ctx, "newname");
		WorldDefinition from = WorldManager.definition(old);
		if (from == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + old + "'."));
			return 0;
		}
		if (!NAME.matcher(neu).matches()) {
			source.sendFailure(Lang.lit(source, "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		WorldDefinition copy = WorldManager.cloneDefinition(from, neu);
		if (!WorldManager.isFree(copy) || WorldImporter.targetExists(server, neu) || Groups.nameTaken(server, neu)) {
			source.sendFailure(Lang.lit(source, "Der Name '" + neu + "' ist schon vergeben."));
			return 0;
		}
		source.sendSuccess(() -> Lang.lit(source, "Klone Welt '" + old + "' nach '" + neu + "' ... Das Kopieren laeuft im Hintergrund."), true);
		WorldManager.flush(server, old);
		WorldManager.copyWorldFolders(server, from, copy).whenComplete((ok, error) -> server.execute(() -> {
			if (error != null) {
				MultiverseMod.LOGGER.error("Cloning failed", error);
				WorldImporter.cleanup(server, neu);
				source.sendFailure(Lang.lit(source, "Klonen fehlgeschlagen: " + (error.getCause() != null ? error.getCause().getMessage() : error.getMessage())));
				return;
			}
			try {
				WorldManager.create(server, copy);
				source.sendSuccess(() -> Lang.lit(source, "Welt '" + neu + "' ist eine Kopie von '" + old + "' (eigene Gruppe, ohne Portale und Spielerdaten). Mit /mv tp " + neu + " betreten."), true);
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("Copied world could not be loaded", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Laden der Kopie: " + e));
			}
		}));
		return 1;
	}

	private static int unload(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "world");
		WorldDefinition def = WorldManager.definition(name);
		if (def == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'."));
			return 0;
		}
		if (def.unloaded()) {
			source.sendFailure(Lang.lit(source, "Die Welt '" + name + "' ist bereits entladen."));
			return 0;
		}
		server.execute(() -> {
			try {
				WorldManager.unloadWorld(server, name);
				source.sendSuccess(() -> Lang.lit(source, "Welt '" + name + "' entladen. Spieler darin kamen in die Vanilla-Welt. Mit /mv world load " + name + " laden."), true);
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("World could not be unloaded", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Entladen: " + e.getMessage()));
			}
		});
		return 1;
	}

	private static int load(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "world");
		WorldDefinition def = WorldManager.definition(name);
		if (def == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'."));
			return 0;
		}
		if (!def.unloaded()) {
			source.sendFailure(Lang.lit(source, "Die Welt '" + name + "' ist bereits geladen."));
			return 0;
		}
		server.execute(() -> {
			try {
				WorldManager.loadWorld(server, name);
				source.sendSuccess(() -> Lang.lit(source, "Welt '" + name + "' geladen. Mit /mv tp " + name + " betreten."), true);
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("World could not be loaded", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Laden: " + e.getMessage()));
			}
		});
		return 1;
	}

	/** PvP ist in Minecraft 26.x eine Gamerule und damit pro Welt einstellbar. */
	private static WorldDefinition findWorldDef(CommandContext<CommandSourceStack> ctx) {
		String name = StringArgumentType.getString(ctx, "world");
		WorldDefinition def = WorldManager.definition(name);
		if (def == null) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekannte Multiverse-Welt '" + name + "'. /mv world list zeigt alle Welten."));
		}
		return def;
	}

	private static int worldAccess(CommandContext<CommandSourceStack> ctx) {
		WorldDefinition def = findWorldDef(ctx);
		if (def == null) {
			return 0;
		}
		String mode = StringArgumentType.getString(ctx, "mode");
		if (!WorldDefinition.ACCESS_MODES.contains(mode)) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekannte Zugangsstufe. Erlaubt: default, everyone, op, players"));
			return 0;
		}
		WorldManager.updateDefinition(ctx.getSource().getServer(), def.withAccess(mode));
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Welt '" + def.name() + "': Zugang " + mode
			+ ". (default = nur Ops oder Rechte-Knoten multiverse:tp bzw. multiverse:tp/<welt>, everyone = alle, op = nur Ops, players = Ops und die Liste.)"), true);
		return 1;
	}

	private static int worldAllow(CommandContext<CommandSourceStack> ctx, boolean allow) {
		WorldDefinition def = findWorldDef(ctx);
		if (def == null) {
			return 0;
		}
		String player = StringArgumentType.getString(ctx, "player");
		List<String> list = new ArrayList<>(def.allowedNames());
		list.removeIf(n -> n.equalsIgnoreCase(player));
		if (allow) {
			list.add(player);
		}
		WorldManager.updateDefinition(ctx.getSource().getServer(), def.withAllowed(list));
		boolean restricted = !def.accessMode().equals(WorldDefinition.ACCESS_PLAYERS);
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), player + (allow ? " darf Welt '" : " darf nicht mehr Welt '") + def.name() + "' betreten."
			+ (allow && restricted ? " Hinweis: Die Liste gilt nur bei Zugang 'players' (/mv world set " + def.name() + " access players)." : "")), true);
		return 1;
	}

	private static int worldProtectionShow(CommandContext<CommandSourceStack> ctx) {
		WorldDefinition def = findWorldDef(ctx);
		if (def == null) {
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), def.protectionRadius() > 0
			? "Spawn-Schutz von '" + def.name() + "': " + def.protectionRadius() + " Bloecke um den Welt-Spawn (nur Ops duerfen dort bauen)."
			: "Kein Spawn-Schutz in '" + def.name() + "'. Setzen: /mv world set " + def.name() + " spawnprotection <radius>"), false);
		return 1;
	}

	private static int worldProtection(CommandContext<CommandSourceStack> ctx, int radius) {
		WorldDefinition def = findWorldDef(ctx);
		if (def == null) {
			return 0;
		}
		WorldManager.updateDefinition(ctx.getSource().getServer(), def.withProtection(radius));
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), radius > 0
			? "Spawn-Schutz von '" + def.name() + "': " + radius + " Bloecke um den Welt-Spawn. Nur Ops duerfen dort bauen und abbauen."
			: "Spawn-Schutz von '" + def.name() + "' ist aus."), true);
		return 1;
	}

	/** Laedt die Welt bei Bedarf und gibt ihre Overworld zurueck (null mit Fehlermeldung, wenn es sie nicht gibt oder sie nicht ladbar ist). */
	private static ServerLevel borderWorld(CommandContext<CommandSourceStack> ctx, String name) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		WorldDefinition def = WorldManager.definition(name);
		if (def == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'. /mv world list zeigt alle Welten."));
			return null;
		}
		dev.multiverse.world.AutoWorlds.ensureLoaded(server, name);
		ServerLevel overworld = WorldManager.level(server, name);
		if (overworld == null) {
			source.sendFailure(Lang.lit(source, "Die Welt '" + name + "' ist entladen. Mit /mv world load " + name + " laden."));
		}
		return overworld;
	}

	private static int worldBorderShow(CommandContext<CommandSourceStack> ctx) {
		String name = StringArgumentType.getString(ctx, "world");
		ServerLevel overworld = borderWorld(ctx, name);
		if (overworld == null) {
			return 0;
		}
		var border = overworld.getWorldBorder();
		double size = border.getSize();
		CommandSourceStack source = ctx.getSource();
		source.sendSuccess(() -> Lang.lit(source, size >= 59999968.0
			? "Die Welt '" + name + "' hat keine Weltgrenze. Setzen: /mv world set " + name + " border <groesse>"
			: "Weltgrenze von '" + name + "': " + Math.round(size) + " Bloecke breit, Mitte bei " + Math.round(border.getCenterX()) + " " + Math.round(border.getCenterZ()) + "."), false);
		return 1;
	}

	/**
	 * Weltgrenze fuer alle Dimensionen einer Welt: Overworld und End bekommen die Groesse um den Spawn, der Nether ein Achtel
	 * (wie im Vanilla-Massstab). null = keine Grenze.
	 */
	private static int worldBorder(CommandContext<CommandSourceStack> ctx, Double size) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "world");
		ServerLevel overworld = borderWorld(ctx, name);
		if (overworld == null) {
			return 0;
		}
		WorldDefinition def = WorldManager.definition(name);
		var spawn = SafeSpawn.find(overworld);
		for (WorldManager.Role role : def.roles()) {
			ServerLevel level = WorldManager.level(server, WorldManager.dimName(def, role));
			if (level == null) {
				continue;
			}
			var border = level.getWorldBorder();
			if (size == null) {
				border.setCenter(0.0, 0.0);
				border.setSize(59999968.0);
			} else if (role == WorldManager.Role.NETHER) {
				border.setCenter(spawn.getX() / 8.0, spawn.getZ() / 8.0);
				border.setSize(Math.max(1.0, size / 8.0));
			} else {
				border.setCenter(spawn.getX() + 0.5, spawn.getZ() + 0.5);
				border.setSize(size);
			}
		}
		source.sendSuccess(() -> Lang.lit(source, size == null
			? "Weltgrenze von '" + name + "' entfernt (alle Dimensionen)."
			: "Weltgrenze von '" + name + "': " + Math.round(size) + " Bloecke breit um den Spawn (Nether: " + Math.round(Math.max(1.0, size / 8.0)) + ")."), true);
		return 1;
	}

	private static int worldPvp(CommandContext<CommandSourceStack> ctx, boolean set) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "world");
		WorldDefinition def = WorldManager.definition(name);
		if (def == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'. Fuer die Vanilla-Welt gilt /gamerule pvp."));
			return 0;
		}
		var settings = dev.multiverse.world.WorldSettings.of(WorldManager.keyFor(name));
		if (settings == null) {
			source.sendFailure(Lang.lit(source, "Die Welt '" + name + "' ist entladen. Mit /mv world load " + name + " laden."));
			return 0;
		}
		var rule = net.minecraft.world.level.gamerules.GameRules.PVP;
		if (!set) {
			boolean current = settings.rules().get(rule);
			source.sendSuccess(() -> Lang.lit(source, "PvP in '" + name + (current ? "' ist an." : "' ist aus.")), false);
			return 1;
		}
		boolean on = BoolArgumentType.getBool(ctx, "on");
		settings.rules().set(rule, on, server);
		source.sendSuccess(() -> Lang.lit(source, "PvP in '" + name + (on ? "' ist jetzt an." : "' ist jetzt aus.") + " (Gilt fuer die ganze Welt inklusive Nether und End.)"), true);
		return 1;
	}

	private static int worldHardcore(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String name = StringArgumentType.getString(ctx, "world");
		boolean on = BoolArgumentType.getBool(ctx, "on");
		WorldDefinition def = WorldManager.definition(name);
		if (def == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + name + "'. Fuer die Vanilla-Welt gilt die Server-Einstellung."));
			return 0;
		}
		if (def.hardcore() == on) {
			source.sendFailure(Lang.lit(source, "Welt '" + name + (on ? "' ist bereits Hardcore." : "' ist bereits kein Hardcore.")));
			return 0;
		}
		WorldManager.setHardcore(server, name, on);
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (WorldManager.worldNameOf(p.level().dimension()).equals(name)) {
				HardcoreManager.syncClient(p); // Herz-Anzeige sofort anpassen
			}
		}
		if (!on) {
			HardcoreManager.clearWorld(server, name);
			for (ServerPlayer p : server.getPlayerList().getPlayers()) {
				if (WorldManager.worldNameOf(p.level().dimension()).equals(name) && p.isSpectator()) {
					HardcoreManager.restoreMode(server, p);
				}
			}
		}
		source.sendSuccess(() -> Lang.lit(source, on
			? "Welt '" + name + "' ist jetzt Hardcore: Schwierigkeit hard, wer stirbt, kann dort nur noch zuschauen. (Die Herz-Anzeige passt sich sofort an, wenn der Spieler den Mod hat; sonst erst beim naechsten Anmelden.)"
			: "Welt '" + name + "' ist kein Hardcore mehr. Die Liste der Toten wurde geleert."), true);
		return 1;
	}

	private static int hardcoreDead(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String world = StringArgumentType.getString(ctx, "world");
		var dead = HardcoreManager.deadPlayers(world);
		source.sendSuccess(() -> Lang.lit(source, dead.isEmpty()
			? "In der Welt '" + world + "' ist niemand gestorben."
			: "In '" + world + "' gestorben: " + String.join(", ", dead.values())), false);
		return dead.size();
	}

	private static int hardcoreRevive(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String world = StringArgumentType.getString(ctx, "world");
		String name = StringArgumentType.getString(ctx, "player");
		var revived = HardcoreManager.revive(server, world, name);
		if (revived.isEmpty()) {
			source.sendFailure(Lang.lit(source, name + " steht nicht in der Todesliste von '" + world + "'."));
			return 0;
		}
		ServerPlayer online = server.getPlayerList().getPlayer(revived.get());
		if (online != null) {
			if (online.isSpectator()) {
				HardcoreManager.restoreMode(server, online);
			}
			online.sendSystemMessage(Lang.lit(online, "Du wurdest in der Hardcore-Welt '" + world + "' wiederbelebt."));
		}
		source.sendSuccess(() -> Lang.lit(source, name + " wurde in '" + world + "' wiederbelebt."), true);
		return 1;
	}

	private static int worldRename(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		MinecraftServer server = source.getServer();
		String old = StringArgumentType.getString(ctx, "world");
		String neu = StringArgumentType.getString(ctx, "newname");
		if (WorldManager.definition(old) == null) {
			source.sendFailure(Lang.lit(source, "Unbekannte Multiverse-Welt '" + old + "'. Die Vanilla-Welt laesst sich nicht umbenennen."));
			return 0;
		}
		if (!NAME.matcher(neu).matches()) {
			source.sendFailure(Lang.lit(source, "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		if (old.equals(neu)) {
			source.sendFailure(Lang.lit(source, "Der neue Name ist derselbe."));
			return 0;
		}
		source.sendSuccess(() -> Lang.lit(source, "Benenne Welt '" + old + "' in '" + neu + "' um. Spieler darin kehren gleich an dieselbe Stelle zurueck ..."), true);
		server.execute(() -> {
			try {
				WorldManager.rename(server, old, neu);
				source.sendSuccess(() -> Lang.lit(source, "Welt '" + old + "' heisst jetzt '" + neu + "'. Gruppe, Portale, Spawn und Spielerdaten wurden angepasst."), true);
			} catch (Exception e) {
				MultiverseMod.LOGGER.error("World could not be renamed", e);
				source.sendFailure(Lang.lit(source, "Fehler beim Umbenennen: " + e.getMessage()));
			}
		});
		return 1;
	}

	private static int groupReset(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String world = StringArgumentType.getString(ctx, "world");
		if (!knownWorld(world)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Welt '" + world + "'."));
			return 0;
		}
		Groups.assign(source.getServer(), world, world);
		source.sendSuccess(() -> Lang.lit(source, "Welt '" + world + "' hat wieder ihre eigene Gruppe."), true);
		return 1;
	}

	private static int isolateShow(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		source.sendSuccess(() -> Lang.lit(source, "Zwischen Gruppen getrennt (true) oder geteilt (false):"), false);
		for (Aspect a : Aspect.values()) {
			source.sendSuccess(() -> Lang.lit(source, "- " + a.id + ": " + Groups.isIsolated(a)), false);
		}
		return 1;
	}

	private static int isolateSet(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		Aspect aspect = Aspect.byId(StringArgumentType.getString(ctx, "aspect"));
		if (aspect == null) {
			source.sendFailure(Lang.lit(source, "Unbekannt. Erlaubt: " + String.join(", ", Arrays.stream(Aspect.values()).map(a -> a.id).toList())));
			return 0;
		}
		boolean on = BoolArgumentType.getBool(ctx, "on");
		Groups.setIsolated(source.getServer(), aspect, on);
		source.sendSuccess(() -> Lang.lit(source, aspect.id + (on ? " ist pro Gruppe getrennt." : " ist ueber alle Gruppen geteilt.")), true);
		return 1;
	}

	// --- Portale ------------------------------------------------------------------------------

	private static int portalWand(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		player.getInventory().add(PortalManager.wand());
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Multiverse-Wand erhalten: Linksklick auf einen Block = Position 1, Rechtsklick = Position 2."), false);
		return 1;
	}

	private static int portalPos(CommandContext<CommandSourceStack> ctx, int which) throws CommandSyntaxException {
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		PortalManager.setPos(player, which, player.blockPosition());
		return 1;
	}

	private static int portalCreate(CommandContext<CommandSourceStack> ctx, String color) throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		ServerPlayer player = source.getPlayerOrException();
		String name = StringArgumentType.getString(ctx, "name");
		String target = StringArgumentType.getString(ctx, "target");
		if (!NAME.matcher(name).matches()) {
			source.sendFailure(Lang.lit(source, "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		if (PortalManager.get(name) != null) {
			source.sendFailure(Lang.lit(source, "Ein Portal '" + name + "' existiert bereits."));
			return 0;
		}
		if (!PortalManager.isColor(color)) {
			source.sendFailure(Lang.lit(source, "Unbekannte Farbe. Erlaubt: " + String.join(", ", PortalManager.colorNames())));
			return 0;
		}
		if (!WorldManager.isKnown(source.getServer(), target)) {
			source.sendFailure(Lang.lit(source, "Unbekanntes Ziel '" + target + "'. /mv world list zeigt alle Welten."));
			return 0;
		}
		PortalManager.Selection sel = PortalManager.selection(player);
		if (sel == null || sel.pos1() == null || sel.pos2() == null || !sel.dim().equals(PortalManager.dimString(player.level()))) {
			source.sendFailure(Lang.lit(source, "Waehle zuerst zwei Positionen in dieser Dimension: /mv wand (Links-/Rechtsklick) oder /mv portal select pos1 und pos2."));
			return 0;
		}
		Portal portal = PortalManager.create(source.getServer(), name, sel, target, color);
		source.sendSuccess(() -> Lang.lit(source, "Portal '" + name + "' erstellt (" + portal.sizeX() + "x" + portal.sizeY() + "x" + portal.sizeZ() + ", " + color + ") -> " + target + "."), true);
		return 1;
	}

	private static int portalDelete(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		String name = StringArgumentType.getString(ctx, "name");
		if (PortalManager.get(name) == null) {
			source.sendFailure(Lang.lit(source, "Unbekanntes Portal '" + name + "'."));
			return 0;
		}
		PortalManager.delete(source.getServer(), name);
		source.sendSuccess(() -> Lang.lit(source, "Portal '" + name + "' entfernt."), true);
		return 1;
	}

	private static Portal findPortal(CommandContext<CommandSourceStack> ctx, String argument) {
		String name = StringArgumentType.getString(ctx, argument);
		Portal portal = PortalManager.get(name);
		if (portal == null) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekanntes Portal '" + name + "'. /mv portal list zeigt alle Portale."));
		}
		return portal;
	}

	private static int portalInfo(CommandContext<CommandSourceStack> ctx) {
		Portal p = findPortal(ctx, "name");
		if (p == null) {
			return 0;
		}
		CommandSourceStack source = ctx.getSource();
		var dest = PortalManager.destination(source.getServer(), p);
		List<String> lines = List.of(
			"Portal '" + p.name() + "' in " + p.dim() + ": (" + p.x1() + "," + p.y1() + "," + p.z1() + ")-(" + p.x2() + "," + p.y2() + "," + p.z2() + "), Farbe " + p.color() + "",
			"Ziel: " + dest.text() + (dest.level() == null ? "  [NICHT VERFUEGBAR]" : ""),
			"Zugang: " + p.accessMode() + (p.accessMode().equals(Portal.PLAYERS) ? " (erlaubt: " + (p.allowedNames().isEmpty() ? "niemand ausser Ops" : String.join(", ", p.allowedNames())) + ")" : "")
				+ "  Rechte-Knoten: " + PortalManager.permissionNode(p));
		lines.forEach(l -> source.sendSuccess(() -> Lang.lit(source, l), false));
		return 1;
	}

	private static int portalTp(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		Portal p = findPortal(ctx, "name");
		if (p == null) {
			return 0;
		}
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		dev.multiverse.world.AutoWorlds.ensureLoaded(ctx.getSource().getServer(), p.dim());
		ServerLevel level = WorldManager.resolve(ctx.getSource().getServer(), p.dim().replace("multiverse:", "").replace("minecraft:", ""));
		if (level == null) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Die Welt dieses Portals ist nicht geladen."));
			return 0;
		}
		PortalManager.disarm(player);
		PortalManager.teleportTo(player, new PortalManager.Destination(level, new net.minecraft.world.phys.Vec3(p.centerX(), p.y1(), p.centerZ()), p.name()));
		return 1;
	}

	private static int portalRename(CommandContext<CommandSourceStack> ctx) {
		Portal p = findPortal(ctx, "name");
		if (p == null) {
			return 0;
		}
		String newName = StringArgumentType.getString(ctx, "newname");
		if (!NAME.matcher(newName).matches()) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		if (PortalManager.get(newName) != null) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Ein Portal '" + newName + "' existiert bereits."));
			return 0;
		}
		PortalManager.update(ctx.getSource().getServer(), p.name(), p.withName(newName));
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Portal '" + p.name() + "' heisst jetzt '" + newName + "'. Verknuepfungen wurden angepasst."), true);
		return 1;
	}

	private static int portalColor(CommandContext<CommandSourceStack> ctx) {
		Portal p = findPortal(ctx, "name");
		if (p == null) {
			return 0;
		}
		String color = StringArgumentType.getString(ctx, "color");
		if (!PortalManager.isColor(color)) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekannte Farbe. Erlaubt: " + String.join(", ", PortalManager.colorNames())));
			return 0;
		}
		PortalManager.update(ctx.getSource().getServer(), p.name(), p.withColor(color));
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Portal '" + p.name() + "' ist jetzt " + color + "."), true);
		return 1;
	}

	private static int portalMove(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		Portal p = findPortal(ctx, "name");
		if (p == null) {
			return 0;
		}
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		PortalManager.Selection sel = PortalManager.selection(player);
		if (sel == null || sel.pos1() == null || sel.pos2() == null || !sel.dim().equals(PortalManager.dimString(player.level()))) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Waehle zuerst zwei Positionen in dieser Dimension: /mv wand oder /mv portal select pos1 und pos2."));
			return 0;
		}
		var a = sel.pos1();
		var b = sel.pos2();
		PortalManager.update(ctx.getSource().getServer(), p.name(), p.withRegion(sel.dim(),
			Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
			Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ())));
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Portal '" + p.name() + "' wurde an die neue Auswahl verschoben."), true);
		return 1;
	}

	private static int portalTarget(CommandContext<CommandSourceStack> ctx, boolean withPos) {
		Portal p = findPortal(ctx, "name");
		if (p == null) {
			return 0;
		}
		String world = StringArgumentType.getString(ctx, "world");
		if (!WorldManager.isKnown(ctx.getSource().getServer(), world)) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekanntes Ziel '" + world + "'. /mv world list zeigt alle Welten."));
			return 0;
		}
		String target = world;
		if (withPos) {
			var pos = Vec3Argument.getVec3(ctx, "pos");
			target = String.format(java.util.Locale.ROOT, "%s@%.2f,%.2f,%.2f", world, pos.x, pos.y, pos.z);
		}
		Portal updated = p.withTarget(target);
		PortalManager.update(ctx.getSource().getServer(), p.name(), updated);
		var dest = PortalManager.destination(ctx.getSource().getServer(), updated);
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Portal '" + p.name() + "' fuehrt jetzt nach: " + dest.text() + "."), true);
		return 1;
	}

	private static int portalLink(CommandContext<CommandSourceStack> ctx, boolean oneWay) {
		Portal a = findPortal(ctx, "name");
		Portal b = findPortal(ctx, "other");
		if (a == null || b == null) {
			return 0;
		}
		if (a.name().equals(b.name())) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Ein Portal kann nicht mit sich selbst verknuepft werden."));
			return 0;
		}
		MinecraftServer server = ctx.getSource().getServer();
		PortalManager.update(server, a.name(), a.withTarget("portal:" + b.name()));
		if (!oneWay) {
			PortalManager.update(server, b.name(), PortalManager.get(b.name()).withTarget("portal:" + a.name()));
		}
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), oneWay
			? "Portal '" + a.name() + "' fuehrt zu Portal '" + b.name() + "' (nur Hinweg)."
			: "Portale '" + a.name() + "' und '" + b.name() + "' sind jetzt in beide Richtungen verknuepft."), true);
		return 1;
	}

	private static int portalAccess(CommandContext<CommandSourceStack> ctx) {
		Portal p = findPortal(ctx, "name");
		if (p == null) {
			return 0;
		}
		String mode = StringArgumentType.getString(ctx, "mode");
		if (!List.of(Portal.EVERYONE, Portal.OP, Portal.PLAYERS).contains(mode)) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekannte Zugangsstufe. Erlaubt: everyone, op, players"));
			return 0;
		}
		PortalManager.update(ctx.getSource().getServer(), p.name(), p.withAccess(mode));
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Portal '" + p.name() + "': Zugang " + mode
			+ ". Mit einem Rechte-Plugin kannst du es ueber den Knoten " + PortalManager.permissionNode(p) + " steuern."), true);
		return 1;
	}

	private static int portalAllow(CommandContext<CommandSourceStack> ctx, boolean allow) {
		Portal p = findPortal(ctx, "name");
		if (p == null) {
			return 0;
		}
		String player = StringArgumentType.getString(ctx, "player");
		List<String> list = new ArrayList<>(p.allowedNames());
		list.removeIf(n -> n.equalsIgnoreCase(player));
		if (allow) {
			list.add(player);
		}
		PortalManager.update(ctx.getSource().getServer(), p.name(), p.withAllowed(list));
		boolean restricted = !p.accessMode().equals(Portal.PLAYERS);
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), player + (allow ? " darf Portal '" : " darf nicht mehr Portal '") + p.name() + "' benutzen."
			+ (allow && restricted ? " Hinweis: Die Liste gilt nur bei Zugang 'players' (/mv portal set " + p.name() + " access players)." : "")), true);
		return 1;
	}

	private static int portalList(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		var portals = PortalManager.portals();
		if (portals.isEmpty()) {
			source.sendSuccess(() -> Lang.lit(source, "Keine Portale. Erstellen mit /mv wand und /mv portal create <name> <ziel> [farbe]"), false);
		}
		for (Portal p : portals) {
			source.sendSuccess(() -> Lang.lit(source, p.name() + ": " + p.dim() + " (" + p.x1() + "," + p.y1() + "," + p.z1() + ")-(" + p.x2() + "," + p.y2() + "," + p.z2() + ") -> " + p.target() + " [" + p.color() + "]"), false);
		}
		return portals.size();
	}

	// --- Reisepunkte --------------------------------------------------------------------------

	private static TravelPoint findTravel(CommandContext<CommandSourceStack> ctx, String argument) {
		String name = StringArgumentType.getString(ctx, argument);
		TravelPoint point = TravelManager.get(name);
		if (point == null) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekannter Reisepunkt '" + name + "'. /mv travel list zeigt alle Reisepunkte."));
		}
		return point;
	}

	private static String worldTarget(CommandContext<CommandSourceStack> ctx, boolean withPos) {
		String world = StringArgumentType.getString(ctx, "world");
		if (!WorldManager.isKnown(ctx.getSource().getServer(), world)) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekanntes Ziel '" + world + "'. /mv world list zeigt alle Welten."));
			return null;
		}
		if (!withPos) {
			return world;
		}
		var pos = Vec3Argument.getVec3(ctx, "pos");
		return String.format(java.util.Locale.ROOT, "%s@%.2f,%.2f,%.2f", world, pos.x, pos.y, pos.z);
	}

	private static int travelCreate(CommandContext<CommandSourceStack> ctx, boolean withPos) throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		ServerPlayer player = source.getPlayerOrException();
		String name = StringArgumentType.getString(ctx, "name");
		if (!NAME.matcher(name).matches()) {
			source.sendFailure(Lang.lit(source, "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		if (TravelManager.get(name) != null) {
			source.sendFailure(Lang.lit(source, "Ein Reisepunkt '" + name + "' existiert bereits."));
			return 0;
		}
		String target = worldTarget(ctx, withPos);
		if (target == null) {
			return 0;
		}
		TravelManager.Selection sel = TravelManager.selection(player);
		if (sel == null || !sel.dim().equals(PortalManager.dimString(player.level()))) {
			source.sendFailure(Lang.lit(source, "Waehle zuerst mit der Wand (/mv wand) ein Schild, einen Knopf, einen Hebel oder einen Rahmen in dieser Dimension."));
			return 0;
		}
		if (sel.entity() != null) {
			if (!(player.level().getEntity(sel.entity()) instanceof net.minecraft.world.entity.decoration.ItemFrame)) {
				source.sendFailure(Lang.lit(source, "Der ausgewaehlte Rahmen wurde nicht gefunden. Waehle ihn erneut mit der Wand."));
				return 0;
			}
		} else if (!TravelManager.isTriggerBlock(player.level().getBlockState(sel.pos()))) {
			source.sendFailure(Lang.lit(source, "Der ausgewaehlte Block ist kein Schild, Knopf oder Hebel."));
			return 0;
		}
		TravelPoint point = TravelManager.create(source.getServer(), name, sel, player.level(), target);
		var dest = PortalManager.destinationFor(source.getServer(), target);
		source.sendSuccess(() -> Lang.lit(source, "Reisepunkt '" + name + "' erstellt " + (point.isFrame() ? "[Rahmen]" : "[Block]") + " -> " + dest.text() + "."), true);
		return 1;
	}

	private static int travelDelete(CommandContext<CommandSourceStack> ctx) {
		TravelPoint p = findTravel(ctx, "name");
		if (p == null) {
			return 0;
		}
		TravelManager.delete(ctx.getSource().getServer(), p.name());
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Reisepunkt '" + p.name() + "' entfernt."), true);
		return 1;
	}

	private static int travelList(CommandContext<CommandSourceStack> ctx) {
		CommandSourceStack source = ctx.getSource();
		var points = TravelManager.points();
		if (points.isEmpty()) {
			source.sendSuccess(() -> Lang.lit(source, "Keine Reisepunkte. Erstellen mit /mv wand, Schild/Knopf/Hebel/Rahmen anklicken, dann /mv travel create <name> <ziel>"), false);
		}
		for (TravelPoint p : points) {
			String problem = TravelManager.problem(source.getServer(), p);
			source.sendSuccess(() -> Lang.lit(source, p.name() + ": " + p.dim() + " (" + p.x() + "," + p.y() + "," + p.z() + ") " + (p.isFrame() ? "[Rahmen]" : "[Block]")
				+ " -> " + p.target() + (problem == null ? "" : "  [DEFEKT: " + problem + "]")), false);
		}
		return points.size();
	}

	private static int travelInfo(CommandContext<CommandSourceStack> ctx) {
		TravelPoint p = findTravel(ctx, "name");
		if (p == null) {
			return 0;
		}
		CommandSourceStack source = ctx.getSource();
		var dest = PortalManager.destinationFor(source.getServer(), p.target());
		String problem = TravelManager.problem(source.getServer(), p);
		List<String> lines = List.of(
			"Reisepunkt '" + p.name() + "' in " + p.dim() + ": (" + p.x() + "," + p.y() + "," + p.z() + ") " + (p.isFrame() ? "[Rahmen]" : "[Block]")
				+ (problem == null ? "" : "  [DEFEKT: " + problem + "]"),
			"Ziel: " + dest.text() + (dest.level() == null ? "  [NICHT VERFUEGBAR]" : ""),
			"Zugang: " + p.accessMode() + (p.accessMode().equals(Portal.PLAYERS) ? " (erlaubt: " + (p.allowedNames().isEmpty() ? "niemand ausser Ops" : String.join(", ", p.allowedNames())) + ")" : "")
				+ "  Rechte-Knoten: " + TravelManager.permissionNode(p));
		lines.forEach(l -> source.sendSuccess(() -> Lang.lit(source, l), false));
		return 1;
	}

	private static int travelTp(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
		TravelPoint p = findTravel(ctx, "name");
		if (p == null) {
			return 0;
		}
		ServerPlayer player = ctx.getSource().getPlayerOrException();
		var dest = PortalManager.destinationForTravel(ctx.getSource().getServer(), "travel:" + p.name());
		if (dest.level() == null) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Die Welt dieses Reisepunkts ist nicht geladen."));
			return 0;
		}
		PortalManager.disarm(player);
		PortalManager.teleportTo(player, dest);
		return 1;
	}

	private static int travelTarget(CommandContext<CommandSourceStack> ctx, boolean withPos) {
		TravelPoint p = findTravel(ctx, "name");
		if (p == null) {
			return 0;
		}
		String target = worldTarget(ctx, withPos);
		if (target == null) {
			return 0;
		}
		TravelManager.update(ctx.getSource().getServer(), p.name(), p.withTarget(target));
		var dest = PortalManager.destinationFor(ctx.getSource().getServer(), target);
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Reisepunkt '" + p.name() + "' fuehrt jetzt nach: " + dest.text() + "."), true);
		return 1;
	}

	private static int travelLink(CommandContext<CommandSourceStack> ctx, String prefix, String argument) {
		TravelPoint p = findTravel(ctx, "name");
		if (p == null) {
			return 0;
		}
		String other = StringArgumentType.getString(ctx, argument);
		boolean portal = prefix.equals("portal:");
		if (portal ? PortalManager.get(other) == null : TravelManager.get(other) == null) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), portal ? "Unbekanntes Portal '" + other + "'. /mv portal list zeigt alle Portale."
				: "Unbekannter Reisepunkt '" + other + "'. /mv travel list zeigt alle Reisepunkte."));
			return 0;
		}
		if (!portal && other.equals(p.name())) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Ein Reisepunkt kann nicht auf sich selbst zeigen."));
			return 0;
		}
		TravelManager.update(ctx.getSource().getServer(), p.name(), p.withTarget(prefix + other));
		var dest = PortalManager.destinationFor(ctx.getSource().getServer(), prefix + other);
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Reisepunkt '" + p.name() + "' fuehrt jetzt nach: " + dest.text() + "."), true);
		return 1;
	}

	private static int travelRename(CommandContext<CommandSourceStack> ctx) {
		TravelPoint p = findTravel(ctx, "name");
		if (p == null) {
			return 0;
		}
		String newName = StringArgumentType.getString(ctx, "newname");
		if (!NAME.matcher(newName).matches()) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Ungueltiger Name. Erlaubt: a-z, 0-9, _ . - (max. 32 Zeichen)."));
			return 0;
		}
		if (!newName.equals(p.name()) && TravelManager.get(newName) != null) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Ein Reisepunkt '" + newName + "' existiert bereits."));
			return 0;
		}
		TravelManager.update(ctx.getSource().getServer(), p.name(), p.withName(newName));
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Reisepunkt '" + p.name() + "' heisst jetzt '" + newName + "'."), true);
		return 1;
	}

	private static int travelAccess(CommandContext<CommandSourceStack> ctx) {
		TravelPoint p = findTravel(ctx, "name");
		if (p == null) {
			return 0;
		}
		String mode = StringArgumentType.getString(ctx, "mode");
		if (!List.of(Portal.EVERYONE, Portal.OP, Portal.PLAYERS).contains(mode)) {
			ctx.getSource().sendFailure(Lang.lit(ctx.getSource(), "Unbekannte Zugangsstufe. Erlaubt: everyone, op, players"));
			return 0;
		}
		TravelManager.update(ctx.getSource().getServer(), p.name(), p.withAccess(mode));
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), "Reisepunkt '" + p.name() + "': Zugang " + mode
			+ ". Mit einem Rechte-Plugin kannst du es ueber den Knoten " + TravelManager.permissionNode(p) + " steuern."), true);
		return 1;
	}

	private static int travelAllow(CommandContext<CommandSourceStack> ctx, boolean allow) {
		TravelPoint p = findTravel(ctx, "name");
		if (p == null) {
			return 0;
		}
		String player = StringArgumentType.getString(ctx, "player");
		List<String> list = new ArrayList<>(p.allowedNames());
		list.removeIf(n -> n.equalsIgnoreCase(player));
		if (allow) {
			list.add(player);
		}
		TravelManager.update(ctx.getSource().getServer(), p.name(), p.withAllowed(list));
		boolean restricted = !p.accessMode().equals(Portal.PLAYERS);
		ctx.getSource().sendSuccess(() -> Lang.lit(ctx.getSource(), player + (allow ? " darf Reisepunkt '" : " darf nicht mehr Reisepunkt '") + p.name() + "' benutzen."
			+ (allow && restricted ? " Hinweis: Die Liste gilt nur bei Zugang 'players' (/mv travel set " + p.name() + " access players)." : "")), true);
		return 1;
	}
}

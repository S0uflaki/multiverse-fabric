package dev.multiverse.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.multiverse.MultiverseMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.server.permissions.Permissions;
import org.jspecify.annotations.Nullable;

/**
 * Reisepunkte: Schilder, Knoepfe, Hebel und Item-Rahmen (z. B. mit Karte), die beim Benutzen zum Ziel teleportieren.
 * Angelegt wird mit der Multiverse-Wand und /mv travel create. Rechtsklick mit Schleichen verhaelt sich wie Vanilla
 * (Schild bearbeiten, Hebel schalten), damit Ops gebundene Bloecke weiter bearbeiten koennen.
 */
public final class TravelManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Map<String, TravelPoint> POINTS = new LinkedHashMap<>();
	private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

	/** Haelt Hebel nach der Benutzung kurz an und schaltet sie dann wieder aus. */
	private static final List<LeverReset> RESETS = new ArrayList<>();

	private record LeverReset(String dim, BlockPos pos, long due) {}

	/** Verzoegerte Block-Neusendung (nach der Abbau-Vorhersage des Clients). */
	private static final List<Resync> RESYNCS = new ArrayList<>();

	private record Resync(UUID player, String dim, BlockPos pos, long due) {}

	private TravelManager() {}

	public static void tick(MinecraftServer server) {
		long now = server.getTickCount();
		if (!RESYNCS.isEmpty()) {
			for (Resync r : List.copyOf(RESYNCS)) {
				if (r.due() > now) {
					continue;
				}
				RESYNCS.remove(r);
				ServerPlayer player = server.getPlayerList().getPlayer(r.player());
				ServerLevel level = PortalManager.levelOf(server, r.dim());
				if (player != null && level != null && level.hasChunkAt(r.pos())) {
					sendBlock(player, level, r.pos());
				}
			}
		}
		if (RESETS.isEmpty()) {
			return;
		}
		for (LeverReset reset : List.copyOf(RESETS)) {
			if (reset.due() > now) {
				continue;
			}
			RESETS.remove(reset);
			ServerLevel level = PortalManager.levelOf(server, reset.dim());
			if (level != null) { // laedt den Chunk bei Bedarf, auch wenn der Spieler inzwischen weggereist ist
				BlockState state = level.getBlockState(reset.pos());
				if (state.getBlock() instanceof LeverBlock lever && state.getValue(LeverBlock.POWERED)) {
					lever.pull(state, level, reset.pos(), null);
				}
			}
		}
	}

	/** Letzte Wand-Auswahl eines Spielers: ein Block oder ein Rahmen. */
	public record Selection(String dim, @Nullable BlockPos pos, @Nullable UUID entity) {}

	public static Collection<TravelPoint> points() {
		return List.copyOf(POINTS.values());
	}

	public static @Nullable TravelPoint get(String name) {
		return POINTS.get(name);
	}

	public static Identifier permissionNode(TravelPoint point) {
		return Identifier.fromNamespaceAndPath(WorldManager.NAMESPACE, "travel/" + point.name());
	}

	// --- Auswahl ------------------------------------------------------------------------------

	public static void selectBlock(ServerPlayer player, BlockPos pos) {
		SELECTIONS.put(player.getUUID(), new Selection(PortalManager.dimString(player.level()), pos.immutable(), null));
	}

	public static void selectEntity(ServerPlayer player, Entity entity) {
		SELECTIONS.put(player.getUUID(), new Selection(PortalManager.dimString(player.level()), null, entity.getUUID()));
		player.sendSystemMessage(Lang.lit(player, "Rahmen ausgewaehlt. Weiter mit /mv travel create <name> <ziel>"));
	}

	public static @Nullable Selection selection(ServerPlayer player) {
		return SELECTIONS.get(player.getUUID());
	}

	/**
	 * Schickt dem Spieler den Block samt Block-Entity-Daten (z. B. Schildtext) erneut, nachdem eine Aktion abgebrochen wurde.
	 * Im Kreativmodus nimmt der Client den Block schon als abgebaut an: Daten, die vorher ankommen, verwirft er. Darum wird
	 * zusaetzlich zeitversetzt noch zweimal gesendet.
	 */
	public static void resync(ServerPlayer player, Level level, BlockPos pos) {
		sendBlock(player, level, pos);
		MinecraftServer server = player.level().getServer();
		String dim = PortalManager.dimString((ServerLevel) level);
		long now = server.getTickCount();
		RESYNCS.add(new Resync(player.getUUID(), dim, pos.immutable(), now + 3));
		RESYNCS.add(new Resync(player.getUUID(), dim, pos.immutable(), now + 10));
	}

	private static void sendBlock(ServerPlayer player, Level level, BlockPos pos) {
		player.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(level, pos));
		net.minecraft.world.level.block.entity.BlockEntity be = level.getBlockEntity(pos);
		if (be != null) {
			var packet = be.getUpdatePacket();
			if (packet != null) {
				player.connection.send(packet);
			}
		}
	}

	/** Ist der Block ein Schild, Knopf oder Hebel? */
	public static boolean isTriggerBlock(BlockState state) {
		return state.is(BlockTags.ALL_SIGNS) || state.is(BlockTags.BUTTONS) || state.getBlock() instanceof LeverBlock;
	}

	// --- Verwaltung ---------------------------------------------------------------------------

	public static TravelPoint create(MinecraftServer server, String name, Selection sel, ServerLevel level, String target) {
		TravelPoint point;
		if (sel.entity() != null) {
			Entity entity = level.getEntity(sel.entity());
			BlockPos at = entity != null ? entity.blockPosition() : BlockPos.ZERO;
			point = new TravelPoint(name, sel.dim(), at.getX(), at.getY(), at.getZ(), TravelPoint.FRAME, sel.entity().toString(), target, Portal.EVERYONE, List.of());
		} else {
			point = new TravelPoint(name, sel.dim(), sel.pos().getX(), sel.pos().getY(), sel.pos().getZ(), TravelPoint.BLOCK, null, target, Portal.EVERYONE, List.of());
		}
		POINTS.put(name, point);
		save(server);
		return point;
	}

	public static void update(MinecraftServer server, String oldName, TravelPoint point) {
		if (!oldName.equals(point.name())) {
			POINTS.remove(oldName);
			for (TravelPoint other : List.copyOf(POINTS.values())) {
				if (other.target().equals("travel:" + oldName)) {
					POINTS.put(other.name(), other.withTarget("travel:" + point.name()));
				}
			}
			PortalManager.retargetTravel(server, oldName, point.name());
		}
		POINTS.put(point.name(), point);
		save(server);
	}

	public static void delete(MinecraftServer server, String name) {
		if (POINTS.remove(name) != null) {
			save(server);
		}
	}

	/** Anpassung nach dem Umbenennen einer Welt: Lage der Punkte und Ziele, die auf die Welt zeigen. */
	public static void renameWorld(MinecraftServer server, Map<String, String> dimMap) {
		for (TravelPoint point : List.copyOf(POINTS.values())) {
			TravelPoint updated = point;
			String dimName = dimMap.get(point.dim());
			if (dimName != null) {
				updated = new TravelPoint(point.name(), dimName, point.x(), point.y(), point.z(), point.kind(), point.entity(), point.target(), point.access(), point.allowed());
			}
			String target = updated.target();
			if (!target.startsWith("portal:") && !target.startsWith("travel:")) {
				int at = target.indexOf('@');
				String dim = at < 0 ? target : target.substring(0, at);
				String rest = at < 0 ? "" : target.substring(at);
				String mapped = dimMap.get(WorldManager.NAMESPACE + ":" + dim);
				if (mapped != null) {
					updated = updated.withTarget(mapped.substring(mapped.indexOf(':') + 1) + rest);
				}
			}
			if (updated != point) {
				POINTS.put(point.name(), updated);
			}
		}
		save(server);
	}

	/** Portal wurde umbenannt: Ziele "portal:alt" anpassen. */
	public static void portalRenamed(MinecraftServer server, String oldName, String newName) {
		boolean changed = false;
		for (TravelPoint point : List.copyOf(POINTS.values())) {
			if (point.target().equals("portal:" + oldName)) {
				POINTS.put(point.name(), point.withTarget("portal:" + newName));
				changed = true;
			}
		}
		if (changed) {
			save(server);
		}
	}

	/** Zustand eines Punktes: null = in Ordnung, sonst ein deutscher Hinweis. */
	public static @Nullable String problem(MinecraftServer server, TravelPoint point) {
		ServerLevel level = PortalManager.levelOf(server, point.dim());
		if (level == null) {
			return "Welt nicht geladen";
		}
		if (point.isFrame()) {
			Entity entity = level.getEntity(UUID.fromString(point.entity()));
			return entity instanceof ItemFrame ? null : "Rahmen nicht gefunden (Chunk nicht geladen oder Rahmen entfernt)";
		}
		BlockPos pos = new BlockPos(point.x(), point.y(), point.z());
		if (!level.hasChunkAt(pos)) {
			return "Chunk nicht geladen";
		}
		return isTriggerBlock(level.getBlockState(pos)) ? null : "Block fehlt (kein Schild, Knopf oder Hebel mehr)";
	}

	// --- Persistenz ---------------------------------------------------------------------------

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("travel.json");
	}

	public static void load(MinecraftServer server) {
		POINTS.clear();
		Path f = file(server);
		if (!Files.exists(f)) {
			return;
		}
		try {
			List<TravelPoint> list = GSON.fromJson(Files.readString(f), new TypeToken<List<TravelPoint>>() {}.getType());
			if (list != null) {
				list.forEach(p -> POINTS.put(p.name(), p));
			}
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("travel.json could not be read", e);
		}
	}

	public static void clear() {
		POINTS.clear();
		SELECTIONS.clear();
		RESETS.clear();
		RESYNCS.clear();
	}

	private static void save(MinecraftServer server) {
		Path f = file(server);
		try {
			Files.createDirectories(f.getParent());
			Files.writeString(f, GSON.toJson(new ArrayList<>(POINTS.values())));
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("travel.json could not be saved", e);
		}
	}

	// --- Benutzen -----------------------------------------------------------------------------

	private static @Nullable TravelPoint pointAt(Level level, BlockPos pos) {
		String dim = PortalManager.dimString((ServerLevel) level);
		for (TravelPoint p : POINTS.values()) {
			if (!p.isFrame() && p.dim().equals(dim) && p.x() == pos.getX() && p.y() == pos.getY() && p.z() == pos.getZ()) {
				return p;
			}
		}
		return null;
	}

	private static @Nullable TravelPoint pointOf(Entity entity) {
		String id = entity.getUUID().toString();
		for (TravelPoint p : POINTS.values()) {
			if (p.isFrame() && id.equals(p.entity())) {
				return p;
			}
		}
		return null;
	}

	private static boolean isOp(Player player) {
		return player instanceof ServerPlayer sp && sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	/** Rechtsklick auf einen Block. Schild: Vanilla-Bearbeiten wird ersetzt; Knopf/Hebel schalten wie gewohnt, der Spieler reist danach. */
	public static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, net.minecraft.world.phys.BlockHitResult hit) {
		if (!(player instanceof ServerPlayer sp) || hand != InteractionHand.MAIN_HAND || sp.isShiftKeyDown() || POINTS.isEmpty()) {
			return InteractionResult.PASS;
		}
		TravelPoint point = pointAt(level, hit.getBlockPos());
		if (point == null) {
			return InteractionResult.PASS;
		}
		boolean sign = level.getBlockState(hit.getBlockPos()).is(BlockTags.ALL_SIGNS);
		if (level.getBlockState(hit.getBlockPos()).getBlock() instanceof LeverBlock) {
			RESETS.add(new LeverReset(point.dim(), hit.getBlockPos().immutable(), level.getServer().getTickCount() + 20));
		}
		travel(sp, point);
		return sign ? InteractionResult.SUCCESS : InteractionResult.PASS;
	}

	/** Rechtsklick auf einen Rahmen. */
	public static InteractionResult onUseEntity(Player player, Level level, InteractionHand hand, Entity entity) {
		if (!(player instanceof ServerPlayer sp) || hand != InteractionHand.MAIN_HAND || POINTS.isEmpty()) {
			return InteractionResult.PASS;
		}
		TravelPoint point = pointOf(entity);
		if (point == null || sp.isShiftKeyDown()) {
			return InteractionResult.PASS;
		}
		travel(sp, point);
		return InteractionResult.SUCCESS;
	}

	/** Gebundene Rahmen koennen Spieler ohne Op-Recht nicht beschaedigen. */
	public static InteractionResult onAttackEntity(Player player, Entity entity) {
		if (!POINTS.isEmpty() && pointOf(entity) != null && !isOp(player)) {
			return InteractionResult.FAIL;
		}
		return InteractionResult.PASS;
	}

	/** Gebundene Schilder, Knoepfe und Hebel koennen Spieler ohne Op-Recht nicht abbauen. */
	public static boolean allowBreak(Level level, Player player, BlockPos pos) {
		if (POINTS.isEmpty() || !(level instanceof ServerLevel) || isOp(player)) {
			return true;
		}
		if (pointAt(level, pos) != null) {
			player.sendSystemMessage(Lang.lit((ServerPlayer) player, "Dieser Reisepunkt ist geschuetzt."));
			resync((ServerPlayer) player, level, pos);
			return false;
		}
		return true;
	}

	/** Teleport erst am Ende des Ticks, damit die laufende Interaktion (z. B. Hebel) sauber zu Ende geht. */
	private static void travel(ServerPlayer player, TravelPoint point) {
		MinecraftServer server = player.level().getServer();
		if (!PortalManager.canUse(player, permissionNode(point), point.accessMode(), point.allowedNames())) {
			player.sendSystemMessage(Lang.lit(player, "Du darfst diesen Reisepunkt nicht benutzen."));
			return;
		}
		PortalManager.Destination dest = PortalManager.destinationForTravel(server, point.target());
		if (dest.level() == null) {
			player.sendSystemMessage(Lang.lit(player, "Das Ziel dieses Reisepunkts ist nicht verfuegbar: " + dest.text() + "."));
			return;
		}
		server.execute(() -> {
			PortalManager.disarm(player);
			PortalManager.teleportTo(player, dest);
			PortalManager.playTravelSound(server, player);
		});
	}
}

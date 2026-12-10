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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Eigene Portale, die nur serverseitig funktionieren: Der Bereich wird mit Partikeln und dem farbigen Portalblock
 * (benoetigt den Mod auch am Client) dargestellt; wer ihn betritt, wird in die Zielwelt teleportiert. Vanilla-Clients genuegen.
 */
public final class PortalManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Map<String, Portal> PORTALS = new LinkedHashMap<>();
	/** Auswahl je Spieler (Wand oder /mv portal select pos1/pos2). */
	private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();
	/** Spieler, die ein Portal betreten haben und erst nach dem Verlassen erneut teleportiert werden. */
	private static final Set<UUID> DISARMED = new HashSet<>();

	private PortalManager() {}

	public record Selection(String dim, @Nullable BlockPos pos1, @Nullable BlockPos pos2) {}

	/** Farbname -> RGB (Faerbung der Portal-Textur auf dem Client). */
	private static final Map<String, Integer> COLORS = new LinkedHashMap<>();

	static {
		COLORS.put("white", 0xFFFFFF);
		COLORS.put("orange", 0xFF8000);
		COLORS.put("magenta", 0xFF00FF);
		COLORS.put("light_blue", 0x40A0FF);
		COLORS.put("yellow", 0xFFFF00);
		COLORS.put("lime", 0x80FF00);
		COLORS.put("pink", 0xFF80C0);
		COLORS.put("gray", 0x808080);
		COLORS.put("light_gray", 0xC0C0C0);
		COLORS.put("cyan", 0x00E5E5);
		COLORS.put("purple", 0xA020F0);
		COLORS.put("blue", 0x2040FF);
		COLORS.put("brown", 0x8B5A2B);
		COLORS.put("green", 0x20B020);
		COLORS.put("red", 0xFF2020);
		COLORS.put("black", 0x202020);
	}

	public static Set<String> colorNames() {
		return COLORS.keySet();
	}

	public static int rgb(String name) {
		return COLORS.getOrDefault(name, 0x00E5E5);
	}

	public static boolean isColor(String name) {
		return COLORS.containsKey(name);
	}

	public static Collection<Portal> portals() {
		return List.copyOf(PORTALS.values());
	}

	public static @Nullable Portal get(String name) {
		return PORTALS.get(name);
	}

	// --- Auswahl ------------------------------------------------------------------------------

	public static ItemStack wand() {
		ItemStack stack = new ItemStack(Items.WOODEN_AXE);
		CompoundTag tag = new CompoundTag();
		tag.putBoolean("mv_wand", true);
		stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("Multiverse-Wand"));
		return stack;
	}

	public static boolean isWand(ItemStack stack) {
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		return data != null && data.copyTag().contains("mv_wand");
	}

	public static void setPos(ServerPlayer player, int which, BlockPos pos) {
		TravelManager.selectBlock(player, pos);
		String dim = dimString(player.level());
		Selection old = SELECTIONS.get(player.getUUID());
		BlockPos p1 = old != null && old.dim().equals(dim) ? old.pos1() : null;
		BlockPos p2 = old != null && old.dim().equals(dim) ? old.pos2() : null;
		if (which == 1) {
			p1 = pos.immutable();
		} else {
			p2 = pos.immutable();
		}
		SELECTIONS.put(player.getUUID(), new Selection(dim, p1, p2));
		player.sendSystemMessage(Lang.lit(player, "Position " + which + ": " + pos.getX() + " " + pos.getY() + " " + pos.getZ()));
	}

	public static @Nullable Selection selection(ServerPlayer player) {
		return SELECTIONS.get(player.getUUID());
	}

	// --- Verwaltung ---------------------------------------------------------------------------

	public static Portal create(MinecraftServer server, String name, Selection sel, String target, String color) {
		BlockPos a = sel.pos1();
		BlockPos b = sel.pos2();
		Portal portal = new Portal(name, sel.dim(),
			Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
			Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()),
			target, color, Portal.EVERYONE, List.of());
		PORTALS.put(name, portal);
		save(server);
		placeBlocks(server, portal);
		return portal;
	}

	/** Ersetzt ein Portal (auch mit neuem Namen); die Anzeige wird neu aufgebaut. */
	public static void update(MinecraftServer server, String oldName, Portal portal) {
		Portal old = PORTALS.get(oldName);
		if (old != null) {
			clearBlocks(server, old);
		}
		if (!oldName.equals(portal.name())) {
			PORTALS.remove(oldName);
			TravelManager.portalRenamed(server, oldName, portal.name());
			for (Portal other : List.copyOf(PORTALS.values())) {
				if (other.target().equals("portal:" + oldName)) {
					PORTALS.put(other.name(), other.withTarget("portal:" + portal.name()));
				}
			}
		}
		PORTALS.put(portal.name(), portal);
		save(server);
		placeBlocks(server, portal);
	}

	/** Entfernt die Portalbloecke aller Portale einer Welt (vor dem Umbenennen, solange ihre Chunks geladen sind). */
	public static void clearBlocksIn(MinecraftServer server, java.util.Collection<String> dims) {
		for (Portal portal : PORTALS.values()) {
			if (dims.contains(portal.dim())) {
				clearBlocks(server, portal);
			}
		}
	}

	/** Passt Portale an, wenn eine Welt umbenannt wurde: ihre Lage und Ziele, die auf diese Welt zeigen. */
	public static void renameWorld(MinecraftServer server, java.util.Map<String, String> dimMap) {
		for (Portal portal : List.copyOf(PORTALS.values())) {
			Portal updated = portal;
			String dimName = dimMap.get(portal.dim());
			if (dimName != null) {
				updated = updated.withRegion(dimName, portal.x1(), portal.y1(), portal.z1(), portal.x2(), portal.y2(), portal.z2());
			}
			String target = portal.target();
			if (!target.startsWith("portal:")) {
				int at = target.indexOf('@');
				String dim = at < 0 ? target : target.substring(0, at);
				String rest = at < 0 ? "" : target.substring(at);
				String mapped = dimMap.get(WorldManager.NAMESPACE + ":" + dim);
				if (mapped != null) {
					updated = updated.withTarget(mapped.substring(mapped.indexOf(':') + 1) + rest);
				}
			}
			if (updated != portal) {
				PORTALS.put(portal.name(), updated);
			}
		}
		save(server);
	}

	public static void delete(MinecraftServer server, String name) {
		Portal portal = PORTALS.remove(name);
		if (portal != null) {
			clearBlocks(server, portal);
			save(server);
		}
	}

	public static String dimString(ServerLevel level) {
		return level.dimension().identifier().toString();
	}

	static @Nullable ServerLevel levelOf(MinecraftServer server, String dim) {
		int i = dim.indexOf(':');
		Identifier id = i < 0 ? Identifier.withDefaultNamespace(dim) : Identifier.fromNamespaceAndPath(dim.substring(0, i), dim.substring(i + 1));
		return server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
	}

	// --- Persistenz ---------------------------------------------------------------------------

	private static Path file(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("portals.json");
	}

	public static void load(MinecraftServer server) {
		PORTALS.clear();
		DISARMED.clear();
		Path f = file(server);
		if (!Files.exists(f)) {
			return;
		}
		try {
			List<Portal> list = GSON.fromJson(Files.readString(f), new TypeToken<List<Portal>>() {}.getType());
			if (list != null) {
				list.forEach(p -> PORTALS.put(p.name(), p));
			}
		} catch (IOException | RuntimeException e) {
			MultiverseMod.LOGGER.error("portals.json could not be read", e);
		}
	}

	public static void clear() {
		PORTALS.clear();
		DISARMED.clear();
		SELECTIONS.clear();
	}

	private static void save(MinecraftServer server) {
		Path f = file(server);
		try {
			Files.createDirectories(f.getParent());
			Files.writeString(f, GSON.toJson(new ArrayList<>(PORTALS.values())));
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("portals.json could not be saved", e);
		}
	}

	// --- Laufzeit -----------------------------------------------------------------------------

	public static void tick(MinecraftServer server) {
		if (PORTALS.isEmpty()) {
			return;
		}
		teleportPlayers(server);
		long t = server.getTickCount();
		if (PortalBlock.INSTANCE == null) {
			if (t % 4 == 0) {
				particles(server);
			}
		} else if (t % 20 == 0) {
			ensureBlocks(server);
		}
	}

	private static final java.util.Random RANDOM = new java.util.Random();

	/**
	 * Darstellung ohne Client-Mod (portalBlock aus): farbige Partikel im Portalbereich, dort wo Spieler in der Naehe sind
	 * (Fenster um den Spieler, damit auch grosse Portale dicht wirken).
	 */
	private static void particles(MinecraftServer server) {
		final double reach = 14.0;
		for (Portal portal : PORTALS.values()) {
			ServerLevel level = levelOf(server, portal.dim());
			if (level == null) {
				continue;
			}
			net.minecraft.core.particles.DustParticleOptions dust = new net.minecraft.core.particles.DustParticleOptions(rgb(portal.color()), 1.2F);
			for (ServerPlayer player : level.players()) {
				double[] lo = {portal.x1(), portal.y1(), portal.z1()};
				double[] hi = {portal.x2() + 1.0, portal.y2() + 1.0, portal.z2() + 1.0};
				double[] pp = {player.getX(), player.getY() + 1.0, player.getZ()};
				double volume = 1.0;
				boolean far = false;
				for (int i = 0; i < 3; i++) {
					double l = Math.max(lo[i], pp[i] - reach);
					double h = Math.min(hi[i], pp[i] + reach);
					if (l > h) {
						far = true;
						break;
					}
					lo[i] = l;
					hi[i] = h;
					volume *= Math.max(h - l, 1.0);
				}
				if (far) {
					continue;
				}
				int count = (int) Math.min(160, Math.max(12, volume * 2.5));
				for (int i = 0; i < count; i++) {
					level.sendParticles(dust, lo[0] + RANDOM.nextDouble() * (hi[0] - lo[0]), lo[1] + RANDOM.nextDouble() * (hi[1] - lo[1]),
						lo[2] + RANDOM.nextDouble() * (hi[2] - lo[2]), 1, 0.0, 0.0, 0.0, 0.0);
				}
			}
		}
	}

	public static Identifier permissionNode(Portal portal) {
		return Identifier.fromNamespaceAndPath(WorldManager.NAMESPACE, "portal/" + portal.name());
	}

	/** Darf der Spieler das Portal benutzen? Ein Rechte-Plugin (z. B. LuckPerms) hat Vorrang vor der eingestellten Zugangsstufe. */
	public static boolean canUse(ServerPlayer player, Portal portal) {
		return canUse(player, permissionNode(portal), portal.accessMode(), portal.allowedNames());
	}

	public static boolean canUse(ServerPlayer player, Identifier node, String accessMode, List<String> allowed) {
		TriState explicit = player.checkPermission(node);
		if (explicit == TriState.TRUE) {
			return true;
		}
		if (explicit == TriState.FALSE) {
			return false;
		}
		boolean op = player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
		return switch (accessMode) {
			case Portal.OP -> op;
			case Portal.PLAYERS -> op || allowed.stream().anyMatch(n -> n.equalsIgnoreCase(player.getGameProfile().name()));
			default -> true;
		};
	}

	/** Ziel eines Portals: Zielwelt und Position (null = Spawn-Punkt der Welt). */
	public record Destination(@Nullable ServerLevel level, @Nullable Vec3 pos, String text) {}

	public static Destination destination(MinecraftServer server, Portal portal) {
		return destinationFor(server, portal.target());
	}

	/** Ziel zum Reisen: entladene Zielwelten werden bei Bedarf geladen. */
	public static Destination destinationForTravel(MinecraftServer server, String target) {
		return destinationFor(server, target, true);
	}

	/** Ziel aus einem Zieltext: Welt, Welt@x,y,z, portal:name oder travel:name. */
	public static Destination destinationFor(MinecraftServer server, String target) {
		return destinationFor(server, target, false);
	}

	/** Wie {@link #destinationFor(MinecraftServer, String)}; mit loadForTeleport wird eine entladene Zielwelt automatisch geladen. */
	public static Destination destinationFor(MinecraftServer server, String target, boolean loadForTeleport) {
		if (target.startsWith("travel:")) {
			TravelPoint point = TravelManager.get(target.substring(7));
			if (point == null) {
				return new Destination(null, null, "Reisepunkt '" + target.substring(7) + "' existiert nicht mehr");
			}
			if (loadForTeleport) {
				AutoWorlds.ensureLoaded(server, point.dim());
			}
			return new Destination(levelOf(server, point.dim()), new Vec3(point.x() + 0.5, point.y(), point.z() + 0.5), "Reisepunkt '" + point.name() + "' (" + point.dim() + ")");
		}
		if (target.startsWith("portal:")) {
			Portal other = PORTALS.get(target.substring(7));
			if (other == null) {
				return new Destination(null, null, "Portal '" + target.substring(7) + "' existiert nicht mehr");
			}
			if (loadForTeleport) {
				AutoWorlds.ensureLoaded(server, other.dim());
			}
			ServerLevel level = levelOf(server, other.dim());
			return new Destination(level, new Vec3(other.centerX(), other.y1(), other.centerZ()), "Portal '" + other.name() + "' (" + other.dim() + ")");
		}
		int at = target.indexOf('@');
		String dim = at < 0 ? target : target.substring(0, at);
		ServerLevel level = WorldManager.resolve(server, dim);
		if (level == null && loadForTeleport && AutoWorlds.ensureLoaded(server, dim)) {
			level = WorldManager.resolve(server, dim);
		}
		if (level == null) {
			WorldManager.DimRef ref = WorldManager.ref(net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,
				Identifier.fromNamespaceAndPath(WorldManager.NAMESPACE, dim)));
			if (ref != null && ref.def().unloaded()) {
				return new Destination(null, null, "Welt '" + ref.def().name() + "' ist entladen (/mv world load " + ref.def().name() + ")");
			}
			return new Destination(null, null, "Welt '" + dim + "' existiert nicht (mehr)");
		}
		if (at < 0) {
			return new Destination(level, null, dim + " (Spawn)");
		}
		String[] c = target.substring(at + 1).split(",");
		try {
			Vec3 pos = new Vec3(Double.parseDouble(c[0]), Double.parseDouble(c[1]), Double.parseDouble(c[2]));
			return new Destination(level, pos, dim + " bei " + c[0] + " " + c[1] + " " + c[2]);
		} catch (RuntimeException e) {
			return new Destination(null, null, "Ungueltige Zielkoordinaten '" + target + "'");
		}
	}

	/** Spieler gilt als "schon im Portal": kein sofortiger Teleport, bis er es verlassen hat. */
	public static void disarm(ServerPlayer player) {
		DISARMED.add(player.getUUID());
		player.setPortalCooldown(); // Minecraft-Portalmechanik: erst nach dem Verlassen des Portals wieder aktiv
	}

	public static void teleportTo(ServerPlayer player, Destination dest) {
		BackManager.record(player);
		TempWorlds.beforeTeleport(player, dest.level());
		if (dest.pos() == null) {
			SafeSpawn.teleport(player, dest.level());
		} else {
			player.teleport(new TeleportTransition(dest.level(), dest.pos(), Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
		}
	}

	/** Das Portal, dessen Bereich die Position enthaelt (oder null). */
	public static @Nullable Portal portalAt(ServerLevel level, BlockPos pos) {
		String dim = dimString(level);
		for (Portal portal : PORTALS.values()) {
			if (portal.dim().equals(dim) && pos.getX() >= portal.x1() && pos.getX() <= portal.x2() && pos.getY() >= portal.y1() && pos.getY() <= portal.y2()
				&& pos.getZ() >= portal.z1() && pos.getZ() <= portal.z2()) {
				return portal;
			}
		}
		return null;
	}

	/**
	 * Ziel fuer den Teleport durch Minecraft (Portal-Block): prueft Zugang und Ziel und merkt Herkunft (/mv back, temporaere Welten).
	 * Gibt null zurueck (mit Hinweis an den Spieler), wenn der Spieler nicht durch darf oder das Ziel fehlt.
	 */
	public static @Nullable TeleportTransition transitionFor(ServerPlayer player, Portal portal) {
		MinecraftServer server = player.level().getServer();
		if (!canUse(player, portal)) {
			player.sendSystemMessage(Lang.lit(player, "Du darfst dieses Portal nicht benutzen."));
			return null;
		}
		Destination dest = destinationForTravel(server, portal.target());
		if (dest.level() == null) {
			player.sendSystemMessage(Lang.lit(player, "Das Ziel dieses Portals ist nicht verfuegbar: " + dest.text() + "."));
			return null;
		}
		BackManager.record(player);
		TempWorlds.beforeTeleport(player, dest.level());
		Vec3 pos = dest.pos() != null ? dest.pos() : Vec3.atBottomCenterOf(SafeSpawn.find(dest.level()));
		return new TeleportTransition(dest.level(), pos, Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.PLAY_PORTAL_SOUND);
	}

	/** Steht der Spieler in einem Portal-Block? Dann uebernimmt Minecraft (mit Schwindel-Effekt) den Teleport. */
	private static boolean handledByBlocks(ServerLevel level, Portal portal, net.minecraft.world.phys.AABB playerBox) {
		if (PortalBlock.INSTANCE == null) {
			return false;
		}
		net.minecraft.world.phys.AABB inter = playerBox.intersect(portal.box());
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = (int) Math.floor(inter.minX); x <= (int) Math.floor(inter.maxX - 1.0E-6); x++) {
			for (int y = (int) Math.floor(inter.minY); y <= (int) Math.floor(inter.maxY - 1.0E-6); y++) {
				for (int z = (int) Math.floor(inter.minZ); z <= (int) Math.floor(inter.maxZ - 1.0E-6); z++) {
					if (level.getBlockState(pos.set(x, y, z)).getBlock() == PortalBlock.INSTANCE) {
						return true;
					}
				}
			}
		}
		return false;
	}

	private static void teleportPlayers(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			String dim = dimString(player.level());
			Portal inside = null;
			for (Portal portal : PORTALS.values()) {
				if (portal.dim().equals(dim) && portal.box().intersects(player.getBoundingBox())
					&& !handledByBlocks((ServerLevel) player.level(), portal, player.getBoundingBox())) {
					inside = portal;
					break;
				}
			}
			if (inside == null) {
				DISARMED.remove(player.getUUID());
				continue;
			}
			if (!DISARMED.add(player.getUUID())) {
				continue; // schon betreten, erst nach dem Verlassen wieder aktiv
			}
			if (!canUse(player, inside)) {
				player.sendSystemMessage(Lang.lit(player, "Du darfst dieses Portal nicht benutzen."));
				continue;
			}
			Destination dest = destinationForTravel(server, inside.target());
			if (dest.level() == null) {
				player.sendSystemMessage(Lang.lit(player, "Das Ziel dieses Portals ist nicht verfuegbar: " + dest.text() + "."));
				continue;
			}
			teleportTo(player, dest);
			runCommand(server, "execute as " + player.getUUID() + " at @s run playsound minecraft:block.portal.travel master @s ~ ~ ~ 0.4 1.2");
		}
	}

	private static boolean playerNear(ServerLevel level, Portal portal, double distance) {
		for (ServerPlayer p : level.players()) {
			double dx = p.getX() - portal.centerX();
			double dy = p.getY() - portal.centerY();
			double dz = p.getZ() - portal.centerZ();
			if (dx * dx + dy * dy + dz * dz <= distance * distance) {
				return true;
			}
		}
		return false;
	}

	// --- Instandhaltung ------------------------------------------------------------------------

	// --- Portalbloecke ------------------------------------------------------------------------

	/** Fuellt den Portal-Bereich mit dem Portalblock (nur Luft und ersetzbare Bloecke; nur in geladenen Chunks). */
	public static void placeBlocks(MinecraftServer server, Portal portal) {
		if (PortalBlock.INSTANCE == null) {
			return;
		}
		ServerLevel level = levelOf(server, portal.dim());
		if (level == null) {
			return;
		}
		int[] size = {portal.sizeX(), portal.sizeY(), portal.sizeZ()};
		net.minecraft.core.Direction.Axis axis = size[0] < size[2] ? net.minecraft.core.Direction.Axis.Z : net.minecraft.core.Direction.Axis.X;
		BlockState wanted = PortalBlock.state(axis, portal.color());
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = portal.x1(); x <= portal.x2(); x++) {
			for (int y = portal.y1(); y <= portal.y2(); y++) {
				for (int z = portal.z1(); z <= portal.z2(); z++) {
					pos.set(x, y, z);
					if (!level.hasChunkAt(pos) || y < level.getMinY() || y >= level.getMaxY()) {
						continue;
					}
					BlockState current = level.getBlockState(pos);
					if (current != wanted && (current.isAir() || current.canBeReplaced() || current.getBlock() == PortalBlock.INSTANCE)) {
						level.setBlock(pos, wanted, 2 | 16); // ohne Nachbar-Updates
					}
				}
			}
		}
	}

	/** Entfernt die Portalbloecke eines Portals (laedt dazu die betroffenen Chunks). */
	public static void clearBlocks(MinecraftServer server, Portal portal) {
		if (PortalBlock.INSTANCE == null) {
			return;
		}
		ServerLevel level = levelOf(server, portal.dim());
		if (level == null) {
			return;
		}
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = portal.x1(); x <= portal.x2(); x++) {
			for (int y = portal.y1(); y <= portal.y2(); y++) {
				for (int z = portal.z1(); z <= portal.z2(); z++) {
					pos.set(x, y, z);
					if (y >= level.getMinY() && y < level.getMaxY() && level.getBlockState(pos).getBlock() == PortalBlock.INSTANCE) {
						level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2 | 16);
					}
				}
			}
		}
	}

	/** Haelt die Portalbloecke instand: fehlende Bloecke (z. B. im Kreativmodus abgebaut) werden bei Spielern in der Naehe ersetzt. */
	private static void ensureBlocks(MinecraftServer server) {
		for (Portal portal : PORTALS.values()) {
			ServerLevel level = levelOf(server, portal.dim());
			if (level != null && playerNear(level, portal, 48)) {
				placeBlocks(server, portal);
			}
		}
	}

	/** Reste der frueheren Glas-/Display-Darstellung (Entities mit der Markierung mvp_...) werden beim Laden entfernt. */
	public static void onEntityLoad(Entity entity, ServerLevel level) {
		if (entity instanceof net.minecraft.world.entity.Display.BlockDisplay) {
			for (String t : entity.entityTags()) {
				if (t.startsWith("mvp_")) {
					level.getServer().execute(entity::discard);
					return;
				}
			}
			if (entity.entityTags().isEmpty() && ((net.minecraft.world.entity.Display.BlockDisplay) entity).getBlockState().isAir()) {
				level.getServer().execute(entity::discard);
			}
		}
	}

	public static void playTravelSound(MinecraftServer server, ServerPlayer player) {
		runCommand(server, "execute as " + player.getUUID() + " at @s run playsound minecraft:block.portal.travel master @s ~ ~ ~ 0.4 1.2");
	}

	/** Reisepunkte, die auf ein umbenanntes Portal zeigen. */
	static void retargetTravel(MinecraftServer server, String oldName, String newName) {
		TravelManager.portalRenamed(server, oldName, newName);
	}

	private static void runCommand(MinecraftServer server, String command) {
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
	}
}

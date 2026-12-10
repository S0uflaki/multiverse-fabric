package dev.multiverse.world;

import dev.multiverse.MultiverseMod;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.multiverse.mixin.ServerStatsCounterInvoker;
import dev.multiverse.mixin.StatsCounterAccessor;
import java.io.IOException;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stat;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.world.ItemStackWithSlot;

/**
 * Speichert und wechselt Spielerzustand pro Gruppe. Je Spieler und Gruppe liegt eine Datei in
 * {@code <welt>/multiverse/players/<gruppe>/<uuid>.dat}; die aktuell geladene Gruppe steht in
 * {@code <welt>/multiverse/players/active/<uuid>.txt}.
 */
public final class PlayerStates {
	private PlayerStates() {}

	public static Path root(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("multiverse").resolve("players");
	}

	/** Loescht die gespeicherten Spielerdaten einer Gruppe (Zustaende, Fortschritte, Statistiken). */
	public static void deleteGroupData(MinecraftServer server, String group) {
		Path dir = root(server).resolve(group);
		if (!Files.isDirectory(dir) || group.equals("active")) {
			return;
		}
		try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
			for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
				Files.deleteIfExists(p);
			}
		} catch (IOException e) {
			MultiverseMod.LOGGER.warn("Player data of group {} could not be deleted", group, e);
		}
	}

	/** Gruppen, in denen irgendein Spieler (auch offline) zuletzt war. */
	public static java.util.Set<String> knownActiveGroups(MinecraftServer server) {
		java.util.Set<String> groups = new java.util.HashSet<>();
		Path dir = root(server).resolve("active");
		if (!Files.isDirectory(dir)) {
			return groups;
		}
		try (java.util.stream.Stream<Path> files = Files.list(dir)) {
			for (Path f : files.filter(x -> x.getFileName().toString().endsWith(".txt")).toList()) {
				try {
					groups.add(Files.readString(f).trim());
				} catch (IOException ignored) {
					// Datei nicht lesbar
				}
			}
		} catch (IOException ignored) {
			// kein Verzeichnis
		}
		return groups;
	}

	private static Path activeFile(MinecraftServer server, ServerPlayer p) {
		return root(server).resolve("active").resolve(p.getUUID() + ".txt");
	}

	private static Path stateFile(MinecraftServer server, String group, ServerPlayer p) {
		return root(server).resolve(group).resolve(p.getUUID() + ".dat");
	}

	/**
	 * Stellt sicher, dass der Spielerzustand zur Gruppe seiner aktuellen Dimension gehoert.
	 *
	 * @param fallbackGroup Gruppe, der der Zustand zugerechnet wird, wenn noch nichts gespeichert ist
	 */
	public static void ensureGroup(ServerPlayer player, String fallbackGroup) {
		MinecraftServer server = player.level().getServer();
		String current = Groups.groupOf(player.level().dimension());
		String active = readActive(server, player);
		if (active == null) {
			active = fallbackGroup;
		}
		if (active.equals(current)) {
			writeActive(server, player, current);
			ensureHomeSpawn(player, current);
			return;
		}
		Set<Aspect> aspects = Groups.isolated();
		if (!aspects.isEmpty()) {
			save(server, active, player, aspects);
			if (!load(server, current, player, aspects)) {
				fresh(player, aspects);
			}
		}
		applyGroupGamemode(server, player, active, current, aspects);
		writeActive(server, player, current);
		ensureHomeSpawn(player, current);
		MultiverseMod.LOGGER.debug("{}: Zustand {} -> {}", player.getName().getString(), active, current);
	}

	/**
	 * Feste Spielart der Zielgruppe einmalig beim Wechsel setzen. Hat die Zielgruppe keine, die alte aber schon, bekommt der
	 * Spieler den Server-Standard zurueck (ausser die Spielart wird ohnehin pro Gruppe gespeichert).
	 */
	private static void applyGroupGamemode(MinecraftServer server, ServerPlayer player, String oldGroup, String newGroup, Set<Aspect> aspects) {
		GameType fixed = Groups.gamemodeOf(newGroup);
		if (fixed != null) {
			player.setGameMode(fixed);
		} else if (Groups.gamemodeOf(oldGroup) != null && !aspects.contains(Aspect.GAMEMODE)) {
			player.setGameMode(server.getDefaultGameType());
		}
	}

	private static String readActive(MinecraftServer server, ServerPlayer player) {
		try {
			Path f = activeFile(server, player);
			return Files.exists(f) ? Files.readString(f).trim() : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static void writeActive(MinecraftServer server, ServerPlayer player, String group) {
		try {
			Path f = activeFile(server, player);
			Files.createDirectories(f.getParent());
			Files.writeString(f, group);
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("Active group could not be saved", e);
		}
	}

	// --- Snapshot -----------------------------------------------------------------------------

	private static void save(MinecraftServer server, String group, ServerPlayer p, Set<Aspect> aspects) {
		TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, p.registryAccess());
		if (aspects.contains(Aspect.INVENTORY)) {
			Inventory inv = p.getInventory();
			var list = out.list("Inventory", ItemStackWithSlot.CODEC);
			for (int i = 0; i < inv.getContainerSize(); i++) {
				if (!inv.getItem(i).isEmpty()) {
					list.add(new ItemStackWithSlot(i, inv.getItem(i)));
				}
			}
			out.putInt("SelectedItemSlot", inv.getSelectedSlot());
		}
		if (aspects.contains(Aspect.ENDERCHEST)) {
			p.getEnderChestInventory().storeAsSlots(out.list("EnderItems", ItemStackWithSlot.CODEC));
		}
		if (aspects.contains(Aspect.XP)) {
			out.putInt("XpLevel", p.experienceLevel);
			out.putInt("XpTotal", p.totalExperience);
			out.putFloat("XpP", p.experienceProgress);
		}
		if (aspects.contains(Aspect.HEALTH)) {
			out.putFloat("Health", p.getHealth());
			p.getFoodData().addAdditionalSaveData(out);
			out.store("active_effects", MobEffectInstance.CODEC.listOf(), List.copyOf(p.getActiveEffects()));
		}
		if (aspects.contains(Aspect.GAMEMODE)) {
			out.store("gm", GameType.LEGACY_ID_CODEC, p.gameMode());
		}
		if (aspects.contains(Aspect.SPAWN)) {
			out.storeNullable("respawn", ServerPlayer.RespawnConfig.CODEC, p.getRespawnConfig());
		}
		if (aspects.contains(Aspect.RECIPES)) {
			out.store("recipeBook", ServerRecipeBook.Packed.CODEC, p.getRecipeBook().pack());
		}
		if (aspects.contains(Aspect.ADVANCEMENTS)) {
			saveAdvancements(server, group, p);
		}
		if (aspects.contains(Aspect.STATS)) {
			saveStats(server, group, p);
		}
		try {
			Path f = stateFile(server, group, p);
			Files.createDirectories(f.getParent());
			CompoundTag result = out.buildResult();
			if (aspects.contains(Aspect.MODDATA)) {
				result.put(EXTRAS_KEY, extrasOf(capture(p)));
			}
			NbtIo.writeCompressed(result, f);
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("Player state could not be saved", e);
		}
	}

	private static boolean load(MinecraftServer server, String group, ServerPlayer p, Set<Aspect> aspects) {
		if (aspects.contains(Aspect.ADVANCEMENTS)) {
			loadAdvancements(server, group, p);
		}
		if (aspects.contains(Aspect.STATS)) {
			loadStats(server, group, p);
		}
		Path f = stateFile(server, group, p);
		if (!Files.exists(f)) {
			return false;
		}
		CompoundTag tag;
		try {
			tag = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("Player state could not be read", e);
			return false;
		}
		int dataVersion = net.minecraft.nbt.NbtUtils.getDataVersion(tag, -1);
		if (dataVersion >= 0) {
			tag = net.minecraft.util.datafix.DataFixTypes.PLAYER.updateToCurrentVersion(server.getFixerUpper(), tag, dataVersion);
		}
		ValueInput in = TagValueInput.create(ProblemReporter.DISCARDING, p.registryAccess(), tag);
		if (aspects.contains(Aspect.INVENTORY)) {
			Inventory inv = p.getInventory();
			inv.clearContent();
			for (ItemStackWithSlot s : in.listOrEmpty("Inventory", ItemStackWithSlot.CODEC)) {
				if (s.isValidInContainer(inv.getContainerSize())) {
					inv.setItem(s.slot(), s.stack());
				}
			}
			inv.setSelectedSlot(in.getIntOr("SelectedItemSlot", 0));
			// Spielerdateien von Minecraft (Import) legen Ruestung und Zweithand im Feld "equipment" ab, nicht in der Inventarliste.
			Optional<net.minecraft.world.entity.EntityEquipment> worn = in.read("equipment", net.minecraft.world.entity.EntityEquipment.CODEC);
			if (worn.isPresent()) {
				for (var entry : Inventory.EQUIPMENT_SLOT_MAPPING.int2ObjectEntrySet()) {
					net.minecraft.world.item.ItemStack stack = worn.get().get(entry.getValue());
					if (!stack.isEmpty()) {
						inv.setItem(entry.getIntKey(), stack.copy());
					}
				}
			}
		}
		if (aspects.contains(Aspect.ENDERCHEST)) {
			p.getEnderChestInventory().fromSlots(in.listOrEmpty("EnderItems", ItemStackWithSlot.CODEC));
		}
		if (aspects.contains(Aspect.XP)) {
			setXp(p, in.getIntOr("XpLevel", 0), in.getIntOr("XpTotal", 0), in.getFloatOr("XpP", 0.0F));
		}
		if (aspects.contains(Aspect.HEALTH)) {
			p.removeAllEffects();
			in.read("active_effects", MobEffectInstance.CODEC.listOf()).orElse(List.of()).forEach(e -> p.addEffect(new MobEffectInstance(e)));
			p.getFoodData().readAdditionalSaveData(in);
			p.setHealth(in.getFloatOr("Health", p.getMaxHealth()));
		}
		if (aspects.contains(Aspect.GAMEMODE)) {
			Optional<GameType> gm = in.read("gm", GameType.LEGACY_ID_CODEC);
			gm.ifPresent(p::setGameMode);
		}
		if (aspects.contains(Aspect.SPAWN)) {
			p.setRespawnPosition(in.read("respawn", ServerPlayer.RespawnConfig.CODEC).orElse(null), false);
		}
		if (aspects.contains(Aspect.RECIPES)) {
			Optional<ServerRecipeBook.Packed> packed = in.read("recipeBook", ServerRecipeBook.Packed.CODEC);
			if (packed.isPresent()) {
				replaceRecipes(p, packed.get());
			} else {
				replaceRecipes(p, null);
			}
		}
		if (aspects.contains(Aspect.MODDATA) && tag.contains(EXTRAS_KEY)) {
			applyExtras(p, tag.getCompoundOrEmpty(EXTRAS_KEY));
		}
		return true;
	}

	// --- Daten anderer Mods ---------------------------------------------------------------------

	private static final String EXTRAS_KEY = "mv_extras";
	private static final String ATTACHMENTS_KEY = "fabric:attachments";

	/** Entfernt ein persistentes Fabric-Attachment (anhand seiner Kennung) vom Spieler; Fehler werden ignoriert. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	private static void removeAttachment(ServerPlayer p, String id) {
		try {
			net.minecraft.resources.Identifier identifier = net.minecraft.resources.Identifier.tryParse(id);
			if (identifier == null) {
				return;
			}
			Object type = Class.forName("net.fabricmc.fabric.impl.attachment.AttachmentRegistryImpl").getMethod("get", net.minecraft.resources.Identifier.class)
				.invoke(null, identifier);
			if (type instanceof net.fabricmc.fabric.api.attachment.v1.AttachmentType attachmentType) {
				p.removeAttached(attachmentType);
			}
		} catch (ReflectiveOperationException | RuntimeException e) {
			MultiverseMod.LOGGER.warn("Attachment {} could not be removed", id, e);
		}
	}

	/**
	 * Alle Schluessel, die Minecraft selbst im Spieler-NBT speichert (ohne die Mod-Daten). Alles andere am Spieler gehoert
	 * einer anderen Mod (zusaetzliche Slots, Rucksaecke, Origins, Fabric-Attachments ...) und wird pro Gruppe getrennt.
	 */
	private static final Set<String> VANILLA_KEYS = Set.of(
		"Air", "CustomName", "CustomNameVisible", "Fire", "Glowing", "HasVisualFire", "Invulnerable", "Motion", "NoGravity", "OnGround",
		"PortalCooldown", "Pos", "Rotation", "Silent", "Tags", "TicksFrozen", "UUID", "data", "fall_distance", "id", "invulnerable_time",
		"AbsorptionAmount", "Brain", "DeathTime", "FallFlying", "Health", "HurtTime", "active_effects", "attributes",
		"current_explosion_impact_pos", "current_impulse_context_reset_grace_time", "equipment", "last_hurt_by_player_memory_time",
		"locator_bar_icon", "sleeping_pos", "ticks_since_last_hurt_by_mob",
		"EnderItems", "Inventory", "LastDeathLocation", "Score", "SelectedItemSlot", "SleepTimer", "Variant", "XpLevel", "XpP", "XpSeed",
		"XpTotal", "abilities",
		"Attach", "Dimension", "Entity", "RootVehicle", "ShoulderEntityLeft", "ShoulderEntityRight", "ender_pearl_dimension", "ender_pearls",
		"entered_nether_pos", "last_explosion_impact_pos", "playerGameType", "post_effects", "previousPlayerGameType", "raid_omen_position",
		"recipeBook", "respawn", "seenCredits", "spawn_extra_particles_on_fall", "warden_spawn_tracker",
		"foodLevel", "foodTickTimer", "foodSaturationLevel", "foodExhaustionLevel", "DataVersion", EXTRAS_KEY);

	/** Der komplette Spielerzustand als NBT (wie beim Speichern der Spielerdatei). */
	private static CompoundTag capture(ServerPlayer p) {
		TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, p.registryAccess());
		p.saveWithoutId(out);
		return out.buildResult();
	}

	private static CompoundTag extrasOf(CompoundTag full) {
		CompoundTag extras = new CompoundTag();
		for (String key : full.keySet()) {
			if (!VANILLA_KEYS.contains(key)) {
				extras.put(key, full.get(key).copy());
			}
		}
		return extras;
	}

	/**
	 * Ersetzt die Mod-Daten des Spielers durch die uebergebenen (leer = zuruecksetzen). Wenn sich dadurch nichts aendert (reiner
	 * Vanilla-Server), passiert nichts. Sonst wird der Spieler mit dem zusammengesetzten Zustand neu eingelesen; Vanilla-Felder
	 * und Position stammen dabei aus dem aktuellen Zustand und bleiben unveraendert.
	 */
	private static void applyExtras(ServerPlayer p, CompoundTag extras) {
		// Fabric-Attachments werden beim Einlesen nur gesetzt, nie entfernt: nicht mehr vorhandene vorher loeschen.
		CompoundTag before = capture(p);
		CompoundTag target = extras.getCompoundOrEmpty(ATTACHMENTS_KEY);
		for (String key : List.copyOf(before.getCompoundOrEmpty(ATTACHMENTS_KEY).keySet())) {
			if (!target.contains(key)) {
				removeAttachment(p, key);
			}
		}
		CompoundTag current = capture(p);
		CompoundTag merged = current.copy();
		for (String key : List.copyOf(merged.keySet())) {
			if (!VANILLA_KEYS.contains(key)) {
				merged.remove(key);
			}
		}
		for (String key : extras.keySet()) {
			merged.put(key, extras.get(key).copy());
		}
		if (merged.equals(current)) {
			return;
		}
		try {
			p.load(TagValueInput.create(ProblemReporter.DISCARDING, p.registryAccess(), merged));
		} catch (RuntimeException e) {
			MultiverseMod.LOGGER.error("Mod data of {} could not be switched", p.getName().getString(), e);
		}
	}

	// --- Fortschritte, Statistiken, Rezepte, Spawn --------------------------------------------

	private static Path groupDir(MinecraftServer server, String group, String sub) {
		return root(server).resolve(group).resolve(sub);
	}

	private static void saveAdvancements(MinecraftServer server, String group, ServerPlayer p) {
		try {
			PlayerAdvancements adv = server.getPlayerList().getPlayerAdvancements(p);
			adv.save();
			Path src = server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(p.getUUID() + ".json");
			if (Files.exists(src)) {
				Path dst = groupDir(server, group, "advancements").resolve(p.getUUID() + ".json");
				Files.createDirectories(dst.getParent());
				Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("Advancements could not be saved", e);
		}
	}

	private static void loadAdvancements(MinecraftServer server, String group, ServerPlayer p) {
		try {
			Path target = server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(p.getUUID() + ".json");
			Path stored = groupDir(server, group, "advancements").resolve(p.getUUID() + ".json");
			if (Files.exists(stored)) {
				Files.createDirectories(target.getParent());
				Files.copy(stored, target, StandardCopyOption.REPLACE_EXISTING);
			} else {
				Files.deleteIfExists(target);
			}
			PlayerAdvancements adv = server.getPlayerList().getPlayerAdvancements(p);
			adv.reload(server.getAdvancements());
			adv.flushDirty(p, false);
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("Advancements could not be loaded", e);
		}
	}

	private static void saveStats(MinecraftServer server, String group, ServerPlayer p) {
		try {
			ServerStatsCounter stats = server.getPlayerList().getPlayerStats(p);
			JsonElement json = ((ServerStatsCounterInvoker) stats).multiverse$toJson();
			Path dst = groupDir(server, group, "stats").resolve(p.getUUID() + ".json");
			Files.createDirectories(dst.getParent());
			Files.writeString(dst, json.toString());
		} catch (IOException e) {
			MultiverseMod.LOGGER.error("Statistics could not be saved", e);
		}
	}

	private static void loadStats(MinecraftServer server, String group, ServerPlayer p) {
		ServerStatsCounter stats = server.getPlayerList().getPlayerStats(p);
		var map = ((StatsCounterAccessor) stats).multiverse$getStats();
		Set<Stat<?>> old = new HashSet<>(map.keySet());
		map.clear();
		Path stored = groupDir(server, group, "stats").resolve(p.getUUID() + ".json");
		if (Files.exists(stored)) {
			try {
				stats.parse(server.getFixerUpper(), JsonParser.parseString(Files.readString(stored)));
			} catch (IOException | RuntimeException e) {
				MultiverseMod.LOGGER.error("Statistics could not be read", e);
			}
		}
		// Werte, die es in der neuen Gruppe nicht gibt, auf 0 setzen, damit auch der Client sie zuruecksetzt.
		for (Stat<?> stat : old) {
			if (!map.containsKey(stat)) {
				stats.setValue(p, stat, 0);
			}
		}
		stats.markAllDirty();
		stats.sendStats(p);
	}

	private static void replaceRecipes(ServerPlayer p, ServerRecipeBook.Packed packed) {
		ServerRecipeBook book = p.getRecipeBook();
		book.copyOverData(new ServerRecipeBook((id, out) -> {}));
		if (packed != null) {
			book.loadUntrusted(packed, id -> p.level().getServer().getRecipeManager().byKey(id).isPresent());
		}
		book.sendInitialRecipeBook(p);
	}

	/**
	 * In allen Gruppen ausser "vanilla" respawnt man ohne Bett in der Overworld der Welt, in der man die Gruppe betreten hat
	 * (statt im Vanilla-Spawn).
	 */
	private static void ensureHomeSpawn(ServerPlayer p, String group) {
		if (!Groups.isIsolated(Aspect.SPAWN) || group.equals(WorldManager.VANILLA) || p.getRespawnConfig() != null) {
			return;
		}
		ServerLevel level = p.level();
		ServerLevel home = WorldManager.sibling(level, WorldManager.Role.OVERWORLD);
		if (home == null) {
			home = level;
		}
		BlockPos pos = SafeSpawn.find(home);
		p.setRespawnPosition(new ServerPlayer.RespawnConfig(LevelData.RespawnData.of(home.dimension(), pos, 0.0F, 0.0F), true), false);
	}

	/** Leerer Startzustand fuer eine Gruppe, in der der Spieler noch nie war. */
	private static void fresh(ServerPlayer p, Set<Aspect> aspects) {
		if (aspects.contains(Aspect.INVENTORY)) {
			p.getInventory().clearContent();
			p.getInventory().setSelectedSlot(0);
		}
		if (aspects.contains(Aspect.ENDERCHEST)) {
			p.getEnderChestInventory().clearContent();
		}
		if (aspects.contains(Aspect.XP)) {
			setXp(p, 0, 0, 0.0F);
		}
		if (aspects.contains(Aspect.HEALTH)) {
			p.removeAllEffects();
			FoodData food = p.getFoodData();
			food.setFoodLevel(20);
			food.setSaturation(5.0F);
			p.setHealth(p.getMaxHealth());
		}
		if (aspects.contains(Aspect.GAMEMODE)) {
			p.setGameMode(p.level().getServer().getDefaultGameType());
		}
		if (aspects.contains(Aspect.SPAWN)) {
			p.setRespawnPosition(null, false);
		}
		if (aspects.contains(Aspect.RECIPES)) {
			replaceRecipes(p, null);
		}
		if (aspects.contains(Aspect.MODDATA)) {
			applyExtras(p, new CompoundTag());
		}
	}

	private static void setXp(ServerPlayer p, int level, int total, float progress) {
		p.experienceLevel = level;
		p.totalExperience = total;
		p.experienceProgress = progress;
		p.connection.send(new ClientboundSetExperiencePacket(progress, total, level));
	}

	public enum Aspect {
		INVENTORY("inventory"), ENDERCHEST("enderchest"), XP("xp"), HEALTH("health"), GAMEMODE("gamemode"),
		ADVANCEMENTS("advancements"), RECIPES("recipes"), STATS("stats"), SPAWN("spawn"),
		/** Daten anderer Mods am Spieler (zusaetzliche Slots, Rucksaecke, Faehigkeiten ...): alles im Spieler-NBT ausser den Vanilla-Feldern. */
		MODDATA("moddata");

		public final String id;

		Aspect(String id) {
			this.id = id;
		}

		public static Aspect byId(String id) {
			for (Aspect a : values()) {
				if (a.id.equals(id)) {
					return a;
				}
			}
			return null;
		}

		public static Set<Aspect> defaults() {
			return EnumSet.of(INVENTORY, ENDERCHEST, XP, HEALTH, ADVANCEMENTS, RECIPES, STATS, SPAWN, MODDATA);
		}
	}
}

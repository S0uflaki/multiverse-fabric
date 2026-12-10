package dev.multiverse.world;

import java.util.ArrayList;
import java.util.List;

/**
 * Persistierte Beschreibung einer Multiverse-Welt. Eine Welt ist ein Set aus bis zu drei Dimensionen
 * (Overworld, optional Nether und End), die dieselbe Seed teilen und per Portal verbunden sind.
 * Aeltere Eintraege ohne die Felder {@code nether}/{@code end} sind Einzel-Dimensionen.
 */
public record WorldDefinition(String name, WorldType type, long seed, boolean nether, boolean end, String difficulty, SpawnPoint spawn,
	boolean hardcore, boolean unloaded, boolean temporary, String access, List<String> allowed, Integer protection) {
	public WorldDefinition(String name, WorldType type, long seed, boolean nether, boolean end) {
		this(name, type, seed, nether, end, null, null, false, false, false, null, null, null);
	}

	public WorldDefinition withName(String n) {
		return new WorldDefinition(n, type, seed, nether, end, difficulty, spawn, hardcore, unloaded, temporary, access, allowed, protection);
	}

	public WorldDefinition withDifficulty(String d) {
		return new WorldDefinition(name, type, seed, nether, end, d, spawn, hardcore, unloaded, temporary, access, allowed, protection);
	}

	public WorldDefinition withSpawn(SpawnPoint sp) {
		return new WorldDefinition(name, type, seed, nether, end, difficulty, sp, hardcore, unloaded, temporary, access, allowed, protection);
	}

	public WorldDefinition withHardcore(boolean h) {
		return new WorldDefinition(name, type, seed, nether, end, difficulty, spawn, h, unloaded, temporary, access, allowed, protection);
	}

	public WorldDefinition withUnloaded(boolean u) {
		return new WorldDefinition(name, type, seed, nether, end, difficulty, spawn, hardcore, u, temporary, access, allowed, protection);
	}

	public WorldDefinition withSeed(long newSeed) {
		return new WorldDefinition(name, type, newSeed, nether, end, difficulty, spawn, hardcore, unloaded, temporary, access, allowed, protection);
	}

	public WorldDefinition withTemporary(boolean t) {
		return new WorldDefinition(name, type, seed, nether, end, difficulty, spawn, hardcore, unloaded, t, access, allowed, protection);
	}

	public static final String ACCESS_DEFAULT = "default";
	public static final String ACCESS_EVERYONE = "everyone";
	public static final String ACCESS_OP = "op";
	public static final String ACCESS_PLAYERS = "players";
	public static final List<String> ACCESS_MODES = List.of(ACCESS_DEFAULT, ACCESS_EVERYONE, ACCESS_OP, ACCESS_PLAYERS);

	/** Wer die Welt per /mv tp, Menue und /mv back betreten darf: default (Op oder Rechte-Knoten), everyone, op oder players. */
	public String accessMode() {
		return access == null || !ACCESS_MODES.contains(access) ? ACCESS_DEFAULT : access;
	}

	public List<String> allowedNames() {
		return allowed == null ? List.of() : allowed;
	}

	/** Radius (in Bloecken) um den Welt-Spawn, in dem nur Ops bauen duerfen; 0 = aus. */
	public int protectionRadius() {
		return protection == null ? 0 : Math.max(0, protection);
	}

	public WorldDefinition withAccess(String a) {
		return new WorldDefinition(name, type, seed, nether, end, difficulty, spawn, hardcore, unloaded, temporary, a, allowed, protection);
	}

	public WorldDefinition withAllowed(List<String> list) {
		return new WorldDefinition(name, type, seed, nether, end, difficulty, spawn, hardcore, unloaded, temporary, access, list, protection);
	}

	public WorldDefinition withProtection(int radius) {
		return new WorldDefinition(name, type, seed, nether, end, difficulty, spawn, hardcore, unloaded, temporary, access, allowed, radius);
	}

	public List<WorldManager.Role> roles() {
		List<WorldManager.Role> roles = new ArrayList<>(3);
		roles.add(WorldManager.Role.OVERWORLD);
		if (nether) {
			roles.add(WorldManager.Role.NETHER);
		}
		if (end) {
			roles.add(WorldManager.Role.END);
		}
		return roles;
	}
}

package dev.multiverse.world;

import net.minecraft.world.phys.AABB;

/** Ein vom Spieler festgelegtes Portal: ein Quader (Bloecke, inklusive) in einer Dimension, das in eine Zielwelt fuehrt. */
public record Portal(String name, String dim, int x1, int y1, int z1, int x2, int y2, int z2, String target, String color,
	String access, java.util.List<String> allowed) {
	public static final String EVERYONE = "everyone";
	public static final String OP = "op";
	public static final String PLAYERS = "players";
	/** Zugang: everyone (Standard), op oder players (nur Op und Spieler aus der Erlaubt-Liste). */
	public String accessMode() {
		return access == null ? EVERYONE : access;
	}

	public java.util.List<String> allowedNames() {
		return allowed == null ? java.util.List.of() : allowed;
	}

	public Portal withName(String n) {
		return new Portal(n, dim, x1, y1, z1, x2, y2, z2, target, color, access, allowed);
	}

	public Portal withTarget(String t) {
		return new Portal(name, dim, x1, y1, z1, x2, y2, z2, t, color, access, allowed);
	}

	public Portal withColor(String c) {
		return new Portal(name, dim, x1, y1, z1, x2, y2, z2, target, c, access, allowed);
	}

	public Portal withRegion(String d, int ax, int ay, int az, int bx, int by, int bz) {
		return new Portal(name, d, ax, ay, az, bx, by, bz, target, color, access, allowed);
	}

	public Portal withAccess(String a) {
		return new Portal(name, dim, x1, y1, z1, x2, y2, z2, target, color, a, allowed);
	}

	public Portal withAllowed(java.util.List<String> list) {
		return new Portal(name, dim, x1, y1, z1, x2, y2, z2, target, color, access, list);
	}

	public AABB box() {
		return new AABB(x1, y1, z1, x2 + 1.0, y2 + 1.0, z2 + 1.0);
	}

	public double centerX() {
		return (x1 + x2 + 1) / 2.0;
	}

	public double centerY() {
		return (y1 + y2 + 1) / 2.0;
	}

	public double centerZ() {
		return (z1 + z2 + 1) / 2.0;
	}

	public int sizeX() {
		return x2 - x1 + 1;
	}

	public int sizeY() {
		return y2 - y1 + 1;
	}

	public int sizeZ() {
		return z2 - z1 + 1;
	}
}

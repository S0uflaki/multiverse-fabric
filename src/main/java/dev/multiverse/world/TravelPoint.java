package dev.multiverse.world;

import java.util.List;

/**
 * Ein Reisepunkt: ein Schild, Knopf, Hebel (kind "block", Lage x/y/z) oder ein Item-Rahmen (kind "frame", Entity-UUID),
 * dessen Benutzung den Spieler zum Ziel teleportiert. Das Ziel hat dieselbe Form wie bei Portalen.
 */
public record TravelPoint(String name, String dim, int x, int y, int z, String kind, String entity, String target,
	String access, List<String> allowed) {
	public static final String BLOCK = "block";
	public static final String FRAME = "frame";

	public String accessMode() {
		return access == null ? Portal.EVERYONE : access;
	}

	public List<String> allowedNames() {
		return allowed == null ? List.of() : allowed;
	}

	public boolean isFrame() {
		return FRAME.equals(kind);
	}

	public TravelPoint withName(String n) {
		return new TravelPoint(n, dim, x, y, z, kind, entity, target, access, allowed);
	}

	public TravelPoint withTarget(String t) {
		return new TravelPoint(name, dim, x, y, z, kind, entity, t, access, allowed);
	}

	public TravelPoint withAccess(String a) {
		return new TravelPoint(name, dim, x, y, z, kind, entity, target, a, allowed);
	}

	public TravelPoint withAllowed(List<String> list) {
		return new TravelPoint(name, dim, x, y, z, kind, entity, target, access, list);
	}
}

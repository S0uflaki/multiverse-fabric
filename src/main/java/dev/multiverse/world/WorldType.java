package dev.multiverse.world;

import java.util.Locale;
import org.jspecify.annotations.Nullable;

public enum WorldType {
	NORMAL, NETHER, END, FLAT, VOID;

	public String id() {
		return name().toLowerCase(Locale.ROOT);
	}

	public static @Nullable WorldType byId(String id) {
		for (WorldType type : values()) {
			if (type.id().equals(id.toLowerCase(Locale.ROOT))) {
				return type;
			}
		}
		return null;
	}
}

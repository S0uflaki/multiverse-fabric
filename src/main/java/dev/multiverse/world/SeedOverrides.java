package dev.multiverse.world;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

public final class SeedOverrides {
	private static final Map<ResourceKey<Level>, Long> SEEDS = new ConcurrentHashMap<>();

	private SeedOverrides() {}

	public static void put(ResourceKey<Level> key, long seed) {
		SEEDS.put(key, seed);
	}

	public static @Nullable Long get(ResourceKey<Level> key) {
		return SEEDS.get(key);
	}

	public static void remove(ResourceKey<Level> key) {
		SEEDS.remove(key);
	}
}

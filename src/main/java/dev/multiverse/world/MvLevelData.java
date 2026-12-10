package dev.multiverse.world;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WorldData;

/** Level-Daten einer Multiverse-Dimension: wie Vanilla (geteilt mit der Overworld), aber mit eigener Schwierigkeit pro Welt/Gruppe. */
public final class MvLevelData extends DerivedLevelData {
	private final ResourceKey<Level> dimension;

	public MvLevelData(WorldData worldData, ServerLevelData wrapped, ResourceKey<Level> dimension) {
		super(worldData, wrapped);
		this.dimension = dimension;
	}

	/** Hardcore gilt pro Welt (nicht global wie in Vanilla). */
	@Override
	public boolean isHardcore() {
		return WorldManager.isHardcore(dimension) || super.isHardcore();
	}

	@Override
	public Difficulty getDifficulty() {
		Difficulty server = super.getDifficulty();
		if (WorldManager.isHardcore(dimension)) {
			return Difficulty.HARD;
		}
		if (isHardcore()) {
			return server;
		}
		Difficulty own = WorldManager.difficultyOverride(dimension);
		return own != null ? own : server;
	}
}

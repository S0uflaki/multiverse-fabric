package dev.multiverse.mixin;

import java.util.Map;
import java.util.concurrent.Executor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Zugriff auf die internen Felder, die zum Hinzufuegen/Entfernen von Welten zur Laufzeit noetig sind. */
@Mixin(MinecraftServer.class)
public interface MinecraftServerAccessor {
	@Accessor("levels")
	Map<ResourceKey<Level>, ServerLevel> multiverse$getLevels();

	@Accessor("executor")
	Executor multiverse$getExecutor();

	@Accessor("storageSource")
	LevelStorageSource.LevelStorageAccess multiverse$getStorageSource();
}

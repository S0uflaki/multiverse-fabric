package dev.multiverse.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientLevel.ClientLevelData.class)
public interface ClientLevelDataAccessor {
	@Mutable
	@Accessor("hardcore")
	void multiverse$setHardcore(boolean hardcore);
}

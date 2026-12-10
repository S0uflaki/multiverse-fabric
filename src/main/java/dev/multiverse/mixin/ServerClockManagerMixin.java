package dev.multiverse.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.multiverse.world.WorldSettings;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerClockManager.class)
public abstract class ServerClockManagerMixin {
	/** Zeit-Aenderungen gehen nur an Spieler, deren Dimension diese Uhr benutzt (nicht an alle). */
	@WrapOperation(
		method = "modifyClock",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;broadcastAll(Lnet/minecraft/network/protocol/Packet;)V")
	)
	private void multiverse$broadcast(PlayerList list, Packet<?> packet, Operation<Void> original) {
		if (!WorldSettings.broadcastClock((ServerClockManager) (Object) this, packet)) {
			original.call(list, packet);
		}
	}

	/** Die Uhr einer Multiverse-Welt folgt der Gamerule advance_time dieser Welt. */
	@WrapOperation(
		method = "tick",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;getGlobalGameRules()Lnet/minecraft/world/level/gamerules/GameRules;")
	)
	private GameRules multiverse$rules(MinecraftServer server, Operation<GameRules> original) {
		WorldSettings.Settings s = WorldSettings.ofManager((ServerClockManager) (Object) this);
		return s != null ? s.rules() : original.call(server);
	}
}

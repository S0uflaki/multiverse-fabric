package dev.multiverse.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.multiverse.world.SeedOverrides;
import dev.multiverse.world.WorldManager;
import dev.multiverse.world.WorldSettings;
import net.minecraft.world.level.storage.LevelData;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.saveddata.WeatherData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.WorldOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Erlaubt pro Welt einen eigenen Seed (Welten-Generierung, Strukturen, Drachenkampf). */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
	@Inject(method = "getSeed", at = @At("HEAD"), cancellable = true)
	private void multiverse$seed(CallbackInfoReturnable<Long> cir) {
		Long seed = SeedOverrides.get(((ServerLevel) (Object) this).dimension());
		if (seed != null) {
			cir.setReturnValue(seed);
		}
	}

	@Redirect(
		method = "<init>",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/WorldOptions;seed()J")
	)
	private long multiverse$ctorSeed(WorldOptions options) {
		Long seed = SeedOverrides.get(((ServerLevel) (Object) this).dimension());
		return seed != null ? seed : options.seed();
	}

	// --- Eigene Einstellungen pro Multiverse-Welt ---------------------------------------------

	@Inject(method = "getGameRules", at = @At("HEAD"), cancellable = true)
	private void multiverse$gameRules(CallbackInfoReturnable<GameRules> cir) {
		WorldSettings.Settings s = WorldSettings.of(((ServerLevel) (Object) this).dimension());
		if (s != null) {
			cir.setReturnValue(s.rules());
		}
	}

	@Inject(method = "clockManager", at = @At("HEAD"), cancellable = true)
	private void multiverse$clock(CallbackInfoReturnable<ServerClockManager> cir) {
		WorldSettings.Settings s = WorldSettings.of(((ServerLevel) (Object) this).dimension());
		if (s != null) {
			cir.setReturnValue(s.clocks());
		}
	}

	@Inject(method = "getWeatherData", at = @At("HEAD"), cancellable = true)
	private void multiverse$weather(CallbackInfoReturnable<WeatherData> cir) {
		ServerLevel self = (ServerLevel) (Object) this;
		if (WorldManager.ref(self.dimension()) != null) {
			cir.setReturnValue(self.getDataStorage().computeIfAbsent(WeatherData.TYPE));
		}
	}

	/** Schlafen setzt die Uhr der eigenen Welt weiter, nicht die globale. */
	@WrapOperation(
		method = "tick",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;clockManager()Lnet/minecraft/world/clock/ServerClockManager;")
	)
	private ServerClockManager multiverse$sleepClock(MinecraftServer server, Operation<ServerClockManager> original) {
		return ((ServerLevel) (Object) this).clockManager();
	}

	/** Wetter-Meldungen einer Multiverse-Welt gehen nur an die Spieler dieser Dimension. */
	@WrapOperation(
		method = "advanceWeatherCycle",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;broadcastAll(Lnet/minecraft/network/protocol/Packet;)V")
	)
	private void multiverse$weatherBroadcast(PlayerList list, Packet<?> packet, Operation<Void> original) {
		ServerLevel self = (ServerLevel) (Object) this;
		if (WorldManager.ref(self.dimension()) != null) {
			list.broadcastAll(packet, self.dimension());
		} else {
			original.call(list, packet);
		}
	}

	/** Eigener Welt-Spawn pro Multiverse-Welt statt des globalen Vanilla-Spawns. */
	@Inject(method = "getRespawnData", at = @At("HEAD"), cancellable = true)
	private void multiverse$getSpawn(CallbackInfoReturnable<LevelData.RespawnData> cir) {
		LevelData.RespawnData data = WorldManager.spawnOf(((ServerLevel) (Object) this).dimension());
		if (data != null) {
			cir.setReturnValue(data);
		}
	}

	@Inject(method = "setRespawnData", at = @At("HEAD"), cancellable = true)
	private void multiverse$setSpawn(LevelData.RespawnData data, CallbackInfo ci) {
		ServerLevel self = (ServerLevel) (Object) this;
		if (WorldManager.ref(self.dimension()) != null) {
			WorldManager.setSpawn(self.getServer(), self.dimension(), data);
			ci.cancel();
		}
	}
}

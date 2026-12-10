package dev.multiverse.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.multiverse.world.WorldManager;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.WeatherCommand;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.WeatherData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** /weather wirkt auf die Welt, in der der Befehl ausgefuehrt wird. */
@Mixin(WeatherCommand.class)
public abstract class WeatherCommandMixin {
	@WrapOperation(
		method = {"setClear", "setRain", "setThunder"},
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;setWeatherParameters(IIZZ)V")
	)
	private static void multiverse$weather(
		MinecraftServer server, int clearTime, int rainTime, boolean raining, boolean thundering, Operation<Void> original,
		@Local(argsOnly = true) CommandSourceStack source
	) {
		ServerLevel level = source.getLevel();
		if (WorldManager.ref(level.dimension()) == null) {
			original.call(server, clearTime, rainTime, raining, thundering);
			return;
		}
		WeatherData data = level.getWeatherData();
		data.setClearWeatherTime(clearTime);
		data.setRainTime(rainTime);
		data.setThunderTime(rainTime);
		data.setRaining(raining);
		data.setThundering(thundering);
	}
}

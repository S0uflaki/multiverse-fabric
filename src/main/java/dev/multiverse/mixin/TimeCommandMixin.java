package dev.multiverse.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.commands.TimeCommand;
import net.minecraft.world.clock.ServerClockManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** /time wirkt auf die Uhr der Welt, in der der Befehl ausgefuehrt wird (z. B. per /execute in ...). */
@Mixin(TimeCommand.class)
public abstract class TimeCommandMixin {
	@WrapOperation(
		method = {"suggestTimeMarkers", "queryTime", "queryTimelineTicks", "queryTimelineRepetitions", "setTotalTicks", "addTime", "setTimeToTimeMarker", "setPaused", "setRate"},
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;clockManager()Lnet/minecraft/world/clock/ServerClockManager;")
	)
	private static ServerClockManager multiverse$clock(MinecraftServer server, Operation<ServerClockManager> original, @Local(argsOnly = true) CommandSourceStack source) {
		return source.getLevel().clockManager();
	}
}

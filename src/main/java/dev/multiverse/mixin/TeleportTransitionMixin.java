package dev.multiverse.mixin;

import dev.multiverse.world.Groups;
import dev.multiverse.world.SafeSpawn;
import dev.multiverse.world.WorldManager;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ohne (gueltigen) Spawnpunkt landet man nach dem Tod in einer Multiverse-Welt in der Overworld dieser Welt
 * statt im Vanilla-Spawn.
 */
@Mixin(TeleportTransition.class)
public abstract class TeleportTransitionMixin {
	@Inject(method = "createDefault", at = @At("HEAD"), cancellable = true)
	private static void multiverse$default(ServerPlayer player, TeleportTransition.PostTeleportTransition post, CallbackInfoReturnable<TeleportTransition> cir) {
		TeleportTransition t = multiverse$home(player, post, false);
		if (t != null) {
			cir.setReturnValue(t);
		}
	}

	@Inject(method = "missingRespawnBlock", at = @At("HEAD"), cancellable = true)
	private static void multiverse$missing(ServerPlayer player, TeleportTransition.PostTeleportTransition post, CallbackInfoReturnable<TeleportTransition> cir) {
		TeleportTransition t = multiverse$home(player, post, true);
		if (t != null) {
			cir.setReturnValue(t);
		}
	}

	private static TeleportTransition multiverse$home(ServerPlayer player, TeleportTransition.PostTeleportTransition post, boolean missingBlock) {
		ServerLevel level = player.level();
		if (WorldManager.ref(level.dimension()) == null || Groups.groupOf(level.dimension()).equals(WorldManager.VANILLA)) {
			return null; // Vanilla-Verhalten
		}
		ServerLevel home = WorldManager.sibling(level, WorldManager.Role.OVERWORLD);
		if (home == null) {
			home = level;
		}
		BlockPos pos = SafeSpawn.find(home);
		return new TeleportTransition(home, Vec3.atBottomCenterOf(pos), Vec3.ZERO, 0.0F, 0.0F, missingBlock, false, Set.of(), post);
	}
}

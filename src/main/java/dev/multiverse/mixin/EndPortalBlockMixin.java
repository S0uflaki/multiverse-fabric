package dev.multiverse.mixin;

import dev.multiverse.world.SafeSpawn;
import dev.multiverse.world.WorldManager;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.levelgen.feature.EndPlatformFeature;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** End-Portale fuehren innerhalb einer Multiverse-Welt in deren eigenes End; zurueck geht es in deren Overworld. */
@Mixin(EndPortalBlock.class)
public abstract class EndPortalBlockMixin {
	@Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
	private void multiverse$destination(ServerLevel current, Entity entity, BlockPos entryPos, CallbackInfoReturnable<TeleportTransition> cir) {
		WorldManager.DimRef ref = WorldManager.ref(current.dimension());
		if (ref == null) {
			return;
		}
		boolean fromEnd = ref.role() == WorldManager.Role.END;
		ServerLevel target = WorldManager.sibling(current, fromEnd ? WorldManager.Role.OVERWORLD : WorldManager.Role.END);
		if (target == null) {
			cir.setReturnValue(null);
			return;
		}
		TeleportTransition.PostTeleportTransition post = TeleportTransition.PLAY_PORTAL_SOUND.then(TeleportTransition.PLACE_PORTAL_TICKET);
		if (!fromEnd) {
			Vec3 spawnPos = Vec3.atBottomCenterOf(ServerLevel.END_SPAWN_POINT);
			EndPlatformFeature.createEndPlatform(target, BlockPos.containing(spawnPos).below(), true);
			if (entity instanceof ServerPlayer) {
				spawnPos = spawnPos.subtract(0.0, 1.0, 0.0);
			}
			cir.setReturnValue(new TeleportTransition(
				target, spawnPos, Vec3.ZERO, Direction.WEST.toYRot(), 0.0F, Relative.union(Relative.DELTA, Set.of(Relative.X_ROT)), post
			));
		} else {
			Vec3 pos = Vec3.atBottomCenterOf(SafeSpawn.find(target));
			cir.setReturnValue(new TeleportTransition(
				target, pos, Vec3.ZERO, 0.0F, 0.0F, Relative.union(Relative.DELTA, Relative.ROTATION), post
			));
		}
	}
}

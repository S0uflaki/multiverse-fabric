package dev.multiverse.mixin;

import dev.multiverse.world.WorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.portal.TeleportTransition;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Nether-Portale fuehren innerhalb einer Multiverse-Welt in deren eigenen Nether (und zurueck). */
@Mixin(NetherPortalBlock.class)
public abstract class NetherPortalBlockMixin {
	@Shadow
	protected abstract @Nullable TeleportTransition getExitPortal(
		ServerLevel newLevel, Entity entity, BlockPos portalEntryPos, BlockPos approximateExitPos, boolean toNether, WorldBorder worldBorder
	);

	@Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
	private void multiverse$destination(ServerLevel current, Entity entity, BlockPos entryPos, CallbackInfoReturnable<TeleportTransition> cir) {
		WorldManager.DimRef ref = WorldManager.ref(current.dimension());
		if (ref == null) {
			return; // Vanilla-Dimension: normales Verhalten
		}
		WorldManager.Role wanted = ref.role() == WorldManager.Role.NETHER ? WorldManager.Role.OVERWORLD : WorldManager.Role.NETHER;
		ServerLevel target = ref.role() == WorldManager.Role.END ? null : WorldManager.sibling(current, wanted);
		if (target == null) {
			cir.setReturnValue(null);
			return;
		}
		boolean toNether = wanted == WorldManager.Role.NETHER;
		WorldBorder border = target.getWorldBorder();
		double scale = DimensionType.getTeleportationScale(current.dimensionType(), target.dimensionType());
		BlockPos approx = border.clampToBounds(entity.getX() * scale, entity.getY(), entity.getZ() * scale);
		cir.setReturnValue(this.getExitPortal(target, entity, entryPos, approx, toNether, border));
	}
}

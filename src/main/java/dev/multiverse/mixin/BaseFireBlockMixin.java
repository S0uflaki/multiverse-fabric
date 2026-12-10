package dev.multiverse.mixin;

import dev.multiverse.world.WorldManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Nether-Portale lassen sich auch in Multiverse-Overworlds und -Nethern anzuenden. */
@Mixin(BaseFireBlock.class)
public abstract class BaseFireBlockMixin {
	@Inject(method = "inPortalDimension", at = @At("HEAD"), cancellable = true)
	private static void multiverse$portalDimension(Level level, CallbackInfoReturnable<Boolean> cir) {
		WorldManager.DimRef ref = WorldManager.ref(level.dimension());
		if (ref != null) {
			cir.setReturnValue(ref.role() != WorldManager.Role.END);
		}
	}
}

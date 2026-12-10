package dev.multiverse.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.multiverse.world.PortalBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Der Portal-Overlay (der Schwindel-Effekt beim Durchgehen) nimmt die Textur des Nether-Portals. Steht der Spieler in einem
 * Multiverse-Portal, wird stattdessen dessen farbige Textur genommen.
 */
@Mixin(Hud.class)
public abstract class HudMixin {
	@WrapOperation(method = "extractPortalOverlay",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;defaultBlockState()Lnet/minecraft/world/level/block/state/BlockState;"),
		require = 0)
	private BlockState multiverse$portalState(Block block, Operation<BlockState> original) {
		BlockState vanilla = original.call(block);
		// Nach dem Teleport zeigt der Eintrittsort in die neue Welt; die Farbe wird gemerkt, solange der Effekt ausklingt.
		long now = System.currentTimeMillis();
		if (now - multiverse$lastTime > 1000L) {
			multiverse$last = null;
		}
		multiverse$lastTime = now;
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		if (player != null && mc.level != null && player.portalProcess != null && PortalBlock.INSTANCE != null) {
			BlockState state = mc.level.getBlockState(player.portalProcess.getEntryPosition());
			if (state.getBlock() == PortalBlock.INSTANCE) {
				multiverse$last = state;
				return state;
			}
			if (state.is(net.minecraft.world.level.block.Blocks.NETHER_PORTAL)) {
				multiverse$last = null; // ein echtes Nether-Portal: Vanilla-Optik
				return vanilla;
			}
		}
		return multiverse$last != null ? multiverse$last : vanilla;
	}

	private static BlockState multiverse$last;
	private static long multiverse$lastTime;
}

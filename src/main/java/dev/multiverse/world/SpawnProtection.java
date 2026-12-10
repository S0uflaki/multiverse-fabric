package dev.multiverse.world;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Spawn-Schutz pro Welt (/mv world set <welt> spawnprotection <radius>): Im Radius um den Welt-Spawn duerfen nur Ops Bloecke
 * setzen und abbauen. Wirkt auf Bloecke, nicht auf Explosionen, Fluessigkeiten oder Kolben.
 */
public final class SpawnProtection {
	private SpawnProtection() {}

	/** Ist die Position fuer diesen Spieler gesperrt? */
	public static boolean blocked(Player player, Level level, BlockPos pos) {
		if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer sp)) {
			return false;
		}
		WorldManager.DimRef ref = WorldManager.ref(serverLevel.dimension());
		if (ref == null || ref.role() == WorldManager.Role.NETHER) {
			return false;
		}
		WorldDefinition def = ref.def();
		int radius = def.protectionRadius();
		SpawnPoint spawn = def.spawn();
		if (radius <= 0 || spawn == null || sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
			return false;
		}
		return Math.max(Math.abs(pos.getX() - spawn.x()), Math.abs(pos.getZ() - spawn.z())) <= radius;
	}

	private static void deny(ServerPlayer player, Level level, BlockPos... positions) {
		player.connection.send(new ClientboundSetActionBarTextPacket(Lang.lit(player, "Dieser Bereich ist geschuetzt.")));
		for (BlockPos pos : positions) {
			TravelManager.resync(player, level, pos);
		}
	}

	/** Linksklick auf einen Block (Abbau beginnen). */
	public static InteractionResult onAttack(Player player, Level level, InteractionHand hand, BlockPos pos, net.minecraft.core.Direction direction) {
		if (blocked(player, level, pos)) {
			deny((ServerPlayer) player, level, pos);
			return InteractionResult.FAIL;
		}
		return InteractionResult.PASS;
	}

	/** Rechtsklick: Bloecke platzieren, Eimer leeren, Feuer legen. */
	public static InteractionResult onUse(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		var item = player.getItemInHand(hand).getItem();
		if (!(item instanceof BlockItem || item instanceof BucketItem || item instanceof FlintAndSteelItem)) {
			return InteractionResult.PASS;
		}
		BlockPos target = hit.getBlockPos().relative(hit.getDirection());
		if (blocked(player, level, target) || blocked(player, level, hit.getBlockPos())) {
			deny((ServerPlayer) player, level, target, hit.getBlockPos());
			return InteractionResult.FAIL;
		}
		return InteractionResult.PASS;
	}

	/** Abbau (serverseitig, auch fuer Befehle und Mods). */
	public static boolean allowBreak(Level level, Player player, BlockPos pos) {
		if (blocked(player, level, pos)) {
			deny((ServerPlayer) player, level, pos);
			return false;
		}
		return true;
	}
}

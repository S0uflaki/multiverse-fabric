package dev.multiverse.world;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/** Findet einen sicheren Spawnpunkt in einer Welt und teleportiert Spieler dorthin. */
public final class SafeSpawn {
	private SafeSpawn() {}

	public static void teleport(ServerPlayer player, ServerLevel level) {
		BackManager.record(player);
		TempWorlds.beforeTeleport(player, level);
		BlockPos pos = find(level);
		player.teleport(new TeleportTransition(level, Vec3.atBottomCenterOf(pos), Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
	}

	/**
	 * Spawnpunkt einer Dimension. Hat eine Multiverse-Welt noch keinen Welt-Spawn, wird der gefundene Punkt gespeichert, damit er
	 * danach stabil bleibt (und z. B. der Kompass richtig zeigt).
	 */
	public static BlockPos find(ServerLevel level) {
		// Die Vanilla-Overworld hat ihren eigenen Spawn.
		if (level.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
			return level.getRespawnData().pos();
		}

		// Eigener Welt-Spawn (/setworldspawn) dieser Welt, sofern er in dieser Dimension liegt und frei ist.
		var custom = WorldManager.spawnOf(level.dimension());
		if (custom != null && custom.dimension() == level.dimension()) {
			BlockPos pos = custom.pos();
			level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
			if (!level.getBlockState(pos).isSolid() && !level.getBlockState(pos.above()).isSolid()) {
				return pos;
			}
		}

		BlockPos auto = switch (WorldManager.effectiveType(level)) {
			case END -> platform(level, new BlockPos(100, 49, 0), 2);
			case VOID -> platform(level, new BlockPos(0, 64, 0), 1);
			case NETHER -> findNether(level);
			default -> findSurface(level);
		};

		WorldManager.DimRef ref = WorldManager.ref(level.dimension());
		if (ref != null && ref.role() == WorldManager.Role.OVERWORLD && ref.def().spawn() == null) {
			WorldManager.setSpawn(level.getServer(), level.dimension(),
				net.minecraft.world.level.storage.LevelData.RespawnData.of(level.dimension(), auto, 0.0F, 0.0F));
		}
		return auto;
	}

	private static BlockPos findSurface(ServerLevel level) {
		for (int radius = 0; radius <= 96; radius += 8) {
			for (int dx = -radius; dx <= radius; dx += 8) {
				for (int dz = -radius; dz <= radius; dz += 8) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
						continue;
					}
					level.getChunk(dx >> 4, dz >> 4);
					int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, dx, dz);
					if (y <= level.getMinY()) {
						continue;
					}
					BlockPos pos = new BlockPos(dx, y, dz);
					if (level.getBlockState(pos.below()).getFluidState().isEmpty()) {
						return pos;
					}
				}
			}
		}
		return platform(level, new BlockPos(0, 64, 0), 1);
	}

	private static BlockPos findNether(ServerLevel level) {
		for (int radius = 0; radius <= 64; radius += 8) {
			for (int dx = -radius; dx <= radius; dx += 8) {
				for (int dz = -radius; dz <= radius; dz += 8) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
						continue;
					}
					level.getChunk(dx >> 4, dz >> 4);
					for (int y = 120; y > 32; y--) {
						BlockPos floor = new BlockPos(dx, y - 1, dz);
						BlockState below = level.getBlockState(floor);
						if (below.isSolid() && !below.is(Blocks.BEDROCK)
							&& level.getBlockState(floor.above()).isAir()
							&& level.getBlockState(floor.above(2)).isAir()) {
							return floor.above();
						}
					}
				}
			}
		}
		return platform(level, new BlockPos(0, 70, 0), 2);
	}

	/** Baut bei Bedarf eine Steinplattform und gibt die Standposition darueber zurueck. */
	private static BlockPos platform(ServerLevel level, BlockPos standAt, int radius) {
		BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
		level.getChunk(standAt.getX() >> 4, standAt.getZ() >> 4);
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				p.set(standAt.getX() + dx, standAt.getY() - 1, standAt.getZ() + dz);
				if (!level.getBlockState(p).isSolid()) {
					level.setBlockAndUpdate(p, Blocks.OBSIDIAN.defaultBlockState());
				}
				for (int dy = 0; dy < 3; dy++) {
					p.set(standAt.getX() + dx, standAt.getY() + dy, standAt.getZ() + dz);
					if (!level.getBlockState(p).isAir()) {
						level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
					}
				}
			}
		}
		return standAt;
	}
}

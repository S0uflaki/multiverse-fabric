package dev.multiverse.world;

import dev.multiverse.MultiverseMod;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Der Portalblock fuer eigene Portale: wie das Nether-Portal (duenne, durchscheinende, animierte Flaeche ohne Kollision),
 * aber in 16 Farben. Die Texturen sind eigene, animierte Grafiken (siehe assets/multiverse). Teleportiert wird weiterhin
 * ueber den Portal-Bereich, der Block ist nur die Darstellung. Mod muss auf Server UND Client installiert sein.
 */
public class PortalBlock extends Block implements net.minecraft.world.level.block.Portal {
	public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
	public static final EnumProperty<PortalColor> COLOR = EnumProperty.create("color", PortalColor.class);
	private static final Map<Direction.Axis, VoxelShape> SHAPES = Shapes.rotateHorizontalAxis(Block.column(4.0, 16.0, 0.0, 16.0));

	public static Block INSTANCE;

	public enum PortalColor implements StringRepresentable {
		WHITE, ORANGE, MAGENTA, LIGHT_BLUE, YELLOW, LIME, PINK, GRAY, LIGHT_GRAY, CYAN, PURPLE, BLUE, BROWN, GREEN, RED, BLACK;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}

		public static PortalColor of(String name) {
			for (PortalColor c : values()) {
				if (c.getSerializedName().equals(name)) {
					return c;
				}
			}
			return CYAN;
		}
	}

	public PortalBlock(BlockBehaviour.Properties properties) {
		super(properties);
		this.registerDefaultState(this.stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(COLOR, PortalColor.CYAN));
	}

	public static void register() {
		Identifier id = Identifier.fromNamespaceAndPath(MultiverseMod.MOD_ID, "portal");
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
		INSTANCE = Registry.register(BuiltInRegistries.BLOCK, key, new PortalBlock(BlockBehaviour.Properties.of()
			.setId(key).noCollision().noOcclusion().strength(-1.0F, 3600000.0F).lightLevel(s -> 11)
			.pushReaction(PushReaction.IMMOVEABLE).noLootTable().sound(SoundType.GLASS)));
	}

	public static BlockState state(Direction.Axis axis, String color) {
		return INSTANCE.defaultBlockState().setValue(AXIS, axis).setValue(COLOR, PortalColor.of(color));
	}

	// --- Portal-Verhalten wie beim Nether-Portal (Wartezeit, Schwindel-Effekt, Teleport durch Minecraft) ---------

	@Override
	protected void entityInside(BlockState state, Level level, BlockPos pos, net.minecraft.world.entity.Entity entity,
		net.minecraft.world.entity.InsideBlockEffectApplier effectApplier, boolean isPrecise) {
		if (entity instanceof net.minecraft.world.entity.player.Player && entity.canUsePortal(false)) {
			entity.setAsInsidePortal(this, pos);
		}
	}

	@Override
	public int getPortalTransitionTime(net.minecraft.server.level.ServerLevel level, net.minecraft.world.entity.Entity entity) {
		return entity instanceof net.minecraft.world.entity.player.Player player
			? Math.max(0, level.getGameRules().get(player.getAbilities().invulnerable
				? net.minecraft.world.level.gamerules.GameRules.PLAYERS_NETHER_PORTAL_CREATIVE_DELAY
				: net.minecraft.world.level.gamerules.GameRules.PLAYERS_NETHER_PORTAL_DEFAULT_DELAY))
			: 0;
	}

	@Override
	public net.minecraft.world.level.portal.@org.jspecify.annotations.Nullable TeleportTransition getPortalDestination(
		net.minecraft.server.level.ServerLevel currentLevel, net.minecraft.world.entity.Entity entity, BlockPos portalEntryPos) {
		if (!(entity instanceof net.minecraft.server.level.ServerPlayer player)) {
			return null;
		}
		Portal portal = PortalManager.portalAt(currentLevel, portalEntryPos);
		return portal == null ? null : PortalManager.transitionFor(player, portal);
	}

	@Override
	public net.minecraft.world.level.block.Portal.Transition getLocalTransition() {
		return net.minecraft.world.level.block.Portal.Transition.CONFUSION;
	}

	@Override
	protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPES.get(state.getValue(AXIS));
	}

	/** Wie beim Nether-Portal: Portal-Partikel und gelegentlich das Umgebungsgeraeusch (laeuft nur auf dem Client). */
	@Override
	public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
		if (random.nextInt(100) == 0) {
			level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, SoundEvents.PORTAL_AMBIENT, SoundSource.BLOCKS,
				0.5F, random.nextFloat() * 0.4F + 0.8F, false);
		}
		for (int i = 0; i < 4; i++) {
			double x = pos.getX() + random.nextDouble();
			double y = pos.getY() + random.nextDouble();
			double z = pos.getZ() + random.nextDouble();
			double xa = (random.nextFloat() - 0.5) * 0.5;
			double ya = (random.nextFloat() - 0.5) * 0.5;
			double za = (random.nextFloat() - 0.5) * 0.5;
			int flip = random.nextInt(2) * 2 - 1;
			if (!level.getBlockState(pos.west()).is(this) && !level.getBlockState(pos.east()).is(this)) {
				x = pos.getX() + 0.5 + 0.25 * flip;
				xa = random.nextFloat() * 2.0F * flip;
			} else {
				z = pos.getZ() + 0.5 + 0.25 * flip;
				za = random.nextFloat() * 2.0F * flip;
			}
			if (level.isClientSide()) {
				dev.multiverse.client.PortalParticles.spawn(random, x, y, z, xa, ya, za, PortalManager.rgb(state.getValue(COLOR).getSerializedName()));
			}
		}
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(AXIS, COLOR);
	}
}

package dev.multiverse;

import dev.multiverse.command.MvCommand;
import dev.multiverse.world.Groups;
import dev.multiverse.world.Lang;
import dev.multiverse.world.HardcoreManager;
import dev.multiverse.world.PlayerStates;
import dev.multiverse.world.PortalManager;
import dev.multiverse.world.WorldImporter;
import dev.multiverse.world.WorldManager;
import dev.multiverse.world.WorldSettings;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MultiverseMod implements ModInitializer {
	public static final String MOD_ID = "multiverse";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		MultiverseConfig.load();
		if (MultiverseConfig.portalBlock()) {
			dev.multiverse.world.PortalBlock.register();
		} else {
			LOGGER.info("portalBlock is off: portals are shown with particles and the mod is optional on clients.");
		}
		net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.clientboundPlay().register(dev.multiverse.net.HardcorePayload.TYPE, dev.multiverse.net.HardcorePayload.CODEC);
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> MvCommand.register(dispatcher));

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			dev.multiverse.world.DataSafety.check(server);
			Lang.load(server);
			Groups.load(server);
			WorldManager.loadAll(server);
			dev.multiverse.world.TempWorlds.load(server);
			dev.multiverse.world.AutoWorlds.load(server);
			dev.multiverse.world.BackManager.load(server);
			PortalManager.load(server);
			dev.multiverse.world.TravelManager.load(server);
			HardcoreManager.load(server);
			WorldImporter.ensureImportDir(server);
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			WorldManager.clear();
			Groups.clear();
			dev.multiverse.world.TempWorlds.clear();
			dev.multiverse.world.BackManager.clear();
			dev.multiverse.world.AutoWorlds.clear();
			PortalManager.clear();
			dev.multiverse.world.TravelManager.clear();
			HardcoreManager.clear();
		});

		// Eigene Portale: Tick, Aufraeumen alter Display-Entities, Auswahl mit der Multiverse-Wand.
		ServerTickEvents.END_SERVER_TICK.register(PortalManager::tick);
		ServerTickEvents.END_SERVER_TICK.register(dev.multiverse.world.TravelManager::tick);
		ServerTickEvents.END_SERVER_TICK.register(dev.multiverse.world.AutoWorlds::tick);
		ServerTickEvents.END_SERVER_TICK.register(WorldSettings::tick);
		ServerEntityEvents.ENTITY_LOAD.register(PortalManager::onEntityLoad);
		// Die Wand wirkt auf Server UND Client (der Mod liegt auf beiden): so beginnt der Client keinen Abbau und
		// oeffnet keine Schild-Bearbeitung, und der Schildtext bleibt sichtbar.
		AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
			// Auf dem Client PASS: Der Linksklick muss den Server erreichen (sonst wird Position 1 nie gesetzt).
			// Der Server bricht den Abbau ab und schickt Block samt Schildtext erneut.
			if (player instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND && PortalManager.isWand(sp.getMainHandItem())) {
				PortalManager.setPos(sp, 1, pos);
				dev.multiverse.world.TravelManager.resync(sp, level, pos);
				return InteractionResult.FAIL;
			}
			return InteractionResult.PASS;
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (hand == InteractionHand.MAIN_HAND && PortalManager.isWand(player.getMainHandItem())) {
				if (player instanceof ServerPlayer sp) {
					PortalManager.setPos(sp, 2, hit.getBlockPos());
				}
				return InteractionResult.SUCCESS;
			}
			return InteractionResult.PASS;
		});

		// Reisepunkte (Schild, Knopf, Hebel, Rahmen): Benutzen und Schutz vor Abbau. Die Wand-Auswahl steht oben und hat Vorrang.
		AttackBlockCallback.EVENT.register(dev.multiverse.world.SpawnProtection::onAttack);
		UseBlockCallback.EVENT.register(dev.multiverse.world.SpawnProtection::onUse);
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> dev.multiverse.world.SpawnProtection.allowBreak(level, player, pos));
		UseBlockCallback.EVENT.register(dev.multiverse.world.TravelManager::onUseBlock);
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (hand == InteractionHand.MAIN_HAND && PortalManager.isWand(player.getMainHandItem())
				&& entity instanceof net.minecraft.world.entity.decoration.ItemFrame) {
				if (player instanceof ServerPlayer sp) {
					dev.multiverse.world.TravelManager.selectEntity(sp, entity);
				}
				return InteractionResult.SUCCESS;
			}
			return dev.multiverse.world.TravelManager.onUseEntity(player, level, hand, entity);
		});
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (hand == InteractionHand.MAIN_HAND && PortalManager.isWand(player.getMainHandItem())
				&& entity instanceof net.minecraft.world.entity.decoration.ItemFrame) {
				if (player instanceof ServerPlayer sp) {
					dev.multiverse.world.TravelManager.selectEntity(sp, entity);
				}
				return InteractionResult.FAIL;
			}
			return dev.multiverse.world.TravelManager.onAttackEntity(player, entity);
		});
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
			dev.multiverse.world.TravelManager.allowBreak(level, player, pos));

		// Spielerzustand (Inventar usw.) folgt der Gruppe der aktuellen Welt.
		ServerPlayerEvents.JOIN.register(player -> {
			PlayerStates.ensureGroup(player, Groups.groupOf(player.level().dimension()));
			WorldManager.ensureSpawn(player.level());
			dev.multiverse.world.TempWorlds.onJoin(player);
		});
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
			dev.multiverse.world.TempWorlds.afterChange(player, destination);
			dev.multiverse.world.AutoWorlds.announceWorld(player, origin, destination);
			PlayerStates.ensureGroup(player, Groups.groupOf(origin.dimension()));
			WorldManager.ensureSpawn(destination);
		});
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
			PlayerStates.ensureGroup(newPlayer, Groups.groupOf(oldPlayer.level().dimension())));

		// Hardcore pro Welt (nach der Gruppen-Logik registriert, damit der Zuschauermodus nicht ueberschrieben wird).
		ServerLivingEntityEvents.AFTER_DEATH.register(HardcoreManager::onDeath);
		ServerPlayerEvents.JOIN.register(HardcoreManager::enforce);
		ServerPlayerEvents.JOIN.register(HardcoreManager::syncClient);
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
			HardcoreManager.enforce(newPlayer);
			HardcoreManager.syncClient(newPlayer);
		});
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> {
			HardcoreManager.onLeave(player, origin, destination);
			HardcoreManager.enforce(player);
			HardcoreManager.syncClient(player);
		});

		LOGGER.info("Multiverse loaded.");
	}
}

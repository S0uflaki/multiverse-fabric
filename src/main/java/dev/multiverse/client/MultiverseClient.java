package dev.multiverse.client;

import dev.multiverse.mixin.client.ClientLevelDataAccessor;
import dev.multiverse.net.HardcorePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.multiplayer.ClientLevel;

/** Client-Teil: uebernimmt das Hardcore-Flag der aktuellen Welt vom Server (fuer die Herz-Anzeige). */
public class MultiverseClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(HardcorePayload.TYPE, (payload, context) -> {
			ClientLevel level = context.client().level;
			if (level != null && level.getLevelData() instanceof ClientLevel.ClientLevelData data) {
				((ClientLevelDataAccessor) data).multiverse$setHardcore(payload.hardcore());
			}
		});
	}
}

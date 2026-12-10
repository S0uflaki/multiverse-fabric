package dev.multiverse.net;

import dev.multiverse.MultiverseMod;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Teilt dem Client mit, ob die Welt, in der der Spieler jetzt ist, Hardcore ist. Der Client kennt das Hardcore-Flag sonst nur
 * vom Anmelden und zeigt die Hardcore-Herzen erst nach dem naechsten Login; mit dieser Nachricht aendert sich die Anzeige
 * schon beim Welt-Wechsel. Wird nur an Clients gesendet, die den Mod haben.
 */
public record HardcorePayload(boolean hardcore) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<HardcorePayload> TYPE =
		new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(MultiverseMod.MOD_ID, "hardcore"));
	public static final StreamCodec<RegistryFriendlyByteBuf, HardcorePayload> CODEC =
		StreamCodec.composite(ByteBufCodecs.BOOL, HardcorePayload::hardcore, HardcorePayload::new);

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}

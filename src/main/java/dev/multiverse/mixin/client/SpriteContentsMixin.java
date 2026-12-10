package dev.multiverse.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.multiverse.world.PortalManager;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.metadata.MetadataSectionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Faerbt die zur Laufzeit aus dem Spiel geladene Nether-Portal-Textur ein: Die Sprites {@code multiverse:block/portal_<farbe>}
 * sind (ueber assets/minecraft/atlases/blocks.json) Kopien der Vanilla-Textur im Speicher. Die Textur selbst ist nicht im Mod enthalten.
 */
@Mixin(SpriteContents.class)
public abstract class SpriteContentsMixin {
	@Shadow
	@org.spongepowered.asm.mixin.Final
	private Identifier name;
	@Shadow
	@org.spongepowered.asm.mixin.Final
	private NativeImage originalImage;

	@Inject(method = "<init>(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/resources/metadata/animation/FrameSize;Lcom/mojang/blaze3d/platform/NativeImage;Ljava/util/Optional;Ljava/util/List;Ljava/util/Optional;)V",
		at = @At("TAIL"), require = 0)
	private void multiverse$tint(Identifier id, FrameSize size, NativeImage image, Optional<AnimationMetadataSection> animation,
		List<MetadataSectionType.WithValue<?>> extra, Optional<TextureMetadataSection> texture, CallbackInfo ci) {
		String path = id.getPath();
		if (!id.getNamespace().equals("multiverse") || !path.startsWith("block/portal_")) {
			return;
		}
		int rgb = PortalManager.rgb(path.substring("block/portal_".length()));
		float r = (rgb >> 16 & 255), g = (rgb >> 8 & 255), b = (rgb & 255);
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getPixel(x, y);
				int a = argb >>> 24;
				float lum = 0.299F * (argb >> 16 & 255) + 0.587F * (argb >> 8 & 255) + 0.114F * (argb & 255);
				float v = Math.max(0F, Math.min(1F, (lum - 34F) / 100F)); // Vanilla-Textur: Helligkeit ca. 34 bis 133
				float k = 0.4F + 0.9F * v;
				float hl = Math.max(0F, v - 0.6F) * 1.2F;
				int nr = Math.min(255, (int) (r * k + (255F - r * k) * hl));
				int ng = Math.min(255, (int) (g * k + (255F - g * k) * hl));
				int nb = Math.min(255, (int) (b * k + (255F - b * k) * hl));
				image.setPixel(x, y, a << 24 | nr << 16 | ng << 8 | nb);
			}
		}
	}
}

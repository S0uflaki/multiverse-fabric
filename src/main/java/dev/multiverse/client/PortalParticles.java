package dev.multiverse.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;

/** Client-Hilfe: Portal-Partikel wie beim Nether-Portal, aber in der Farbe des Portals (nur auf dem Client aufrufen). */
public final class PortalParticles {
	private PortalParticles() {}

	public static void spawn(RandomSource random, double x, double y, double z, double xa, double ya, double za, int rgb) {
		Particle particle = Minecraft.getInstance().particleEngine.createParticle(ParticleTypes.PORTAL, x, y, z, xa, ya, za);
		if (particle instanceof net.minecraft.client.particle.SingleQuadParticle p) {
			float f = 0.55F + random.nextFloat() * 0.45F; // Helligkeitsschwankung wie beim Original
			p.setColor((rgb >> 16 & 255) / 255F * f, (rgb >> 8 & 255) / 255F * f, (rgb & 255) / 255F * f);
		}
	}
}

package dev.multiverse.world;

/** Eigener Welt-Spawn einer Multiverse-Welt (gesetzt mit /setworldspawn in einer ihrer Dimensionen). */
public record SpawnPoint(String dim, int x, int y, int z, float yaw, float pitch) {}

package com.coppergolemsrevamped.highlight;

import java.util.List;

import net.minecraft.server.level.ServerPlayer;

/**
 * Data source for the "Show: Categories / Sorting status" modes (registered by the sorter, see
 * {@link Highlights#registerSource}). Called every 10 ticks per player whose Show setting is not Off. Return what is
 * worth showing near the player (the source decides what is inside an area, e.g. the chests of a storage hall); the
 * service drops everything farther than the player's range and applies the through-walls setting. The source reads
 * {@link HighlightSettings#show()} and {@link HighlightSettings#category()} itself.
 */
@FunctionalInterface
public interface PlanHighlightSource {
	List<Highlight> collect(ServerPlayer player, HighlightSettings settings);
}

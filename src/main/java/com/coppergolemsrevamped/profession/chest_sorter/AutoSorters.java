package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.profession.cleaner.CleanerLogic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Server-side registry of the Auto-sort Chest Sorters: golem UUID to (dimension, area box, input chest), refreshed by
 * {@code GolemTicker:tick} every tick for a Chest Sorter, before its early returns (frozen, following, walking, error cooldown),
 * so a paused golem keeps its hall. An entry not refreshed for {@link #EXPIRY} ticks is dead
 * (golem removed, unloaded, profession changed, Auto sort off). Why: assignments have no range limit, so a golem can be
 * anywhere relative to its hall and a spatial entity scan around the player or the hall would miss it; callers look the
 * golem up by UUID only for halls near them. See superdoc/features/storage-plan.md.
 */
public final class AutoSorters {
	public static final int EXPIRY = 100;

	public record Entry(UUID golem, ResourceKey<Level> dimension, AABB box, @Nullable BlockPos input, long tick) {}

	private static final Map<UUID, Entry> ENTRIES = new HashMap<>();

	private AutoSorters() {}

	/** Registers or drops the golem's entry according to its current data. */
	public static void refresh(ServerLevel level, CopperGolem golem, GolemData data) {
		AABB box = data.autoSort ? CleanerLogic.box(data) : null;
		if (box == null) {
			ENTRIES.remove(golem.getUUID());
			return;
		}
		ENTRIES.put(golem.getUUID(), new Entry(golem.getUUID(), level.dimension(), box,
			data.assignments.get(ChestSorterProfession.INPUT), level.getGameTime()));
	}

	public static void remove(CopperGolem golem) {
		ENTRIES.remove(golem.getUUID());
	}

	public static void clear() {
		ENTRIES.clear();
	}

	/** Live entries of {@code level} whose area box intersects {@code region}, except {@code except} (may be null). */
	public static List<Entry> near(ServerLevel level, AABB region, @Nullable UUID except) {
		long now = level.getGameTime();
		ENTRIES.values().removeIf(e -> e.dimension() == level.dimension() && (now - e.tick() > EXPIRY || now < e.tick()));
		List<Entry> out = new ArrayList<>();
		for (Entry e : ENTRIES.values()) {
			if (e.dimension() != level.dimension() || e.golem().equals(except) || !e.box().intersects(region)) continue;
			out.add(e);
		}
		return out;
	}
}

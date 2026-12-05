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

	/** The hall's identity: dimension, input chest and both area corners (the plan anchor). Same key = same hall team, see sorter-teams.md. */
	public record Key(ResourceKey<Level> dimension, long input, long a, long b) {}

	/** {@code team} is null without an input chest. */
	public record Entry(UUID golem, ResourceKey<Level> dimension, AABB box, @Nullable BlockPos input, long tick, @Nullable Key team) {}

	private static final Map<UUID, Entry> ENTRIES = new HashMap<>();

	private AutoSorters() {}

	/** Registers or drops the golem's entry according to its current data. */
	public static void refresh(ServerLevel level, CopperGolem golem, GolemData data) {
		AABB box = data.autoSort ? CleanerLogic.box(data) : null;
		if (box == null) {
			ENTRIES.remove(golem.getUUID());
			SorterTeam.onRefresh(level, golem, data, null);
			return;
		}
		Key key = keyOf(level, data);
		ENTRIES.put(golem.getUUID(), new Entry(golem.getUUID(), level.dimension(), box,
			data.assignments.get(ChestSorterProfession.INPUT), level.getGameTime(), key));
		SorterTeam.onRefresh(level, golem, data, key);
	}

	/** The hall team key of a golem's data, null without Auto sort, input chest or area. */
	public static @Nullable Key keyOf(ServerLevel level, GolemData data) {
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		BlockPos a = data.assignments.get("area_a");
		BlockPos b = data.assignments.get("area_b");
		if (!data.autoSort || in == null || a == null || b == null) return null;
		return new Key(level.dimension(), in.asLong(), a.asLong(), b.asLong());
	}

	private static void purge(ServerLevel level) {
		long now = level.getGameTime();
		ENTRIES.values().removeIf(e -> e.dimension() == level.dimension() && (now - e.tick() > EXPIRY || now < e.tick()));
	}

	/** Live members of a hall team (all registered golems with this key), smallest UUID first: the first is the leader. */
	public static List<Entry> members(ServerLevel level, @Nullable Key key) {
		List<Entry> out = new ArrayList<>();
		if (key == null) return out;
		purge(level);
		for (Entry e : ENTRIES.values()) if (key.equals(e.team())) out.add(e);
		out.sort((x, y) -> x.golem().compareTo(y.golem()));
		return out;
	}

	/** {@link #near} with each team collapsed to its leader: one entry per hall (highlights, hall browser). */
	public static List<Entry> halls(ServerLevel level, AABB region, @Nullable UUID except) {
		List<Entry> all = near(level, region, except);
		Map<Key, Entry> lead = new HashMap<>();
		for (Entry e : all) if (e.team() != null) lead.merge(e.team(), e, (x, y) -> x.golem().compareTo(y.golem()) <= 0 ? x : y);
		List<Entry> out = new ArrayList<>();
		for (Entry e : all) if (e.team() == null || lead.get(e.team()) == e) out.add(e);
		return out;
	}

	public static void remove(CopperGolem golem) {
		ENTRIES.remove(golem.getUUID());
		SorterTeam.forget(golem);
	}

	public static void clear() {
		ENTRIES.clear();
		SorterTeam.clear();
	}

	/** Live entries of {@code level} whose area box intersects {@code region}, except {@code except} (may be null). */
	public static List<Entry> near(ServerLevel level, AABB region, @Nullable UUID except) {
		purge(level);
		List<Entry> out = new ArrayList<>();
		for (Entry e : ENTRIES.values()) {
			if (e.dimension() != level.dimension() || e.golem().equals(except) || !e.box().intersects(region)) continue;
			out.add(e);
		}
		return out;
	}
}

package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.SorterRole;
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
 * Server-side registry of the Auto-sort Chest Sorters: golem UUID to (dimension, area box, input chest, team), refreshed by
 * {@code GolemTicker:tick} every tick for a Chest Sorter, before its early returns (frozen, following, walking, error cooldown),
 * so a paused golem keeps its hall. An entry not refreshed for {@link #EXPIRY} ticks is dead
 * (golem removed, unloaded, profession changed, Auto sort off). Why: assignments have no range limit, so a golem can be
 * anywhere relative to its hall and a spatial entity scan around the player or the hall would miss it; callers look the
 * golem up by UUID only for halls near them. {@code team} is the UUID of the hall's leader: the golem's own UUID for a leader,
 * the bound leader's for a supporter. See superdoc/features/storage-plan.md and sorter-teams.md.
 */
public final class AutoSorters {
	public static final int EXPIRY = 100;

	public record Entry(UUID golem, ResourceKey<Level> dimension, AABB box, @Nullable BlockPos input, long tick, UUID team) {
		/** A leader's entry (supporters share its team id but are not leaders). */
		public boolean isLeader() {
			return golem.equals(team);
		}
	}

	private static final Map<UUID, Entry> ENTRIES = new HashMap<>();

	private AutoSorters() {}

	/**
	 * Registers or drops the golem's entry according to its current data. A supporter first binds to the leader using its
	 * input chest and mirrors it ({@link SorterTeam#bind}); an unbound supporter is not registered (it is no hall).
	 */
	public static void refresh(ServerLevel level, CopperGolem golem, GolemData data) {
		if (ChestSorterProfession.ID.equals(data.profession)) {
			com.coppergolemsrevamped.core.GolemService.syncName(golem, data); // "Chest Sorter (S)" for supporters, on load and on role toggle
		}
		if (data.role == SorterRole.SUPPORTER) {
			if (SorterTeam.bind(level, golem, data) == SorterTeam.Bind.UNBOUND) {
				ENTRIES.remove(golem.getUUID());
				return;
			}
		} else {
			SorterTeam.ensureOwnPlan(golem, data);
		}
		AABB box = data.autoSort ? CleanerLogic.box(data) : null;
		if (box == null) {
			ENTRIES.remove(golem.getUUID());
			return;
		}
		ENTRIES.put(golem.getUUID(), new Entry(golem.getUUID(), level.dimension(), box,
			data.assignments.get(ChestSorterProfession.INPUT), level.getGameTime(), SorterTeam.teamId(golem, data)));
	}

	private static void purge(ServerLevel level) {
		long now = level.getGameTime();
		ENTRIES.values().removeIf(e -> e.dimension() == level.dimension() && (now - e.tick() > EXPIRY || now < e.tick()));
	}

	public static void remove(CopperGolem golem) {
		ENTRIES.remove(golem.getUUID());
		SorterTeam.forget(golem);
	}

	public static void clear() {
		ENTRIES.clear();
		SorterTeam.clear();
	}

	/**
	 * What the loaded Auto-sort golems of the hall with this input chest (a leader and its supporters) carry right now: stock in
	 * flight, which the item re-balance counts so items on the move do not make an assignment flip.
	 */
	public static List<net.minecraft.world.item.ItemStack> carriedAt(ServerLevel level, BlockPos input) {
		List<net.minecraft.world.item.ItemStack> out = new ArrayList<>();
		purge(level);
		for (Entry e : ENTRIES.values()) {
			if (e.dimension() != level.dimension() || !input.equals(e.input())) continue;
			if (level.getEntity(e.golem()) instanceof CopperGolem g && g.isAlive()) {
				for (net.minecraft.world.item.ItemStack st : ChestSorterLogic.carry(GolemData.get(g))) if (!st.isEmpty()) out.add(st);
			}
		}
		return out;
	}

	/** Live members of a team (its leader's entry first, then the supporters by UUID). */
	public static List<Entry> members(ServerLevel level, @Nullable UUID team) {
		List<Entry> out = new ArrayList<>();
		if (team == null) return out;
		purge(level);
		for (Entry e : ENTRIES.values()) if (e.dimension() == level.dimension() && team.equals(e.team())) out.add(e);
		out.sort((x, y) -> x.isLeader() != y.isLeader() ? (x.isLeader() ? -1 : 1) : x.golem().compareTo(y.golem()));
		return out;
	}

	/**
	 * The leader to bind a supporter to: among the registered leaders whose input chest is {@code input}, the one with the
	 * most supporters, ties to the smallest UUID. Null when no leader uses it.
	 */
	public static @Nullable Entry leaderUsing(ServerLevel level, BlockPos input, @Nullable UUID except) {
		purge(level);
		Entry best = null;
		int bestN = -1;
		for (Entry e : ENTRIES.values()) {
			if (e.dimension() != level.dimension() || !e.isLeader() || e.golem().equals(except) || !input.equals(e.input())) continue;
			int n = 0;
			for (Entry o : ENTRIES.values()) if (o.dimension() == level.dimension() && e.golem().equals(o.team()) && !o.isLeader()) n++;
			if (n > bestN || (n == bestN && e.golem().compareTo(best.golem()) < 0)) {
				best = e;
				bestN = n;
			}
		}
		return best;
	}

	/** Live leaders of {@code level} that have an input chest, nearest input to {@code from} first (the supporter's input picker). */
	public static List<Entry> leadersByInputDistance(ServerLevel level, BlockPos from) {
		purge(level);
		List<Entry> out = new ArrayList<>();
		for (Entry e : ENTRIES.values()) if (e.dimension() == level.dimension() && e.isLeader() && e.input() != null) out.add(e);
		out.sort(java.util.Comparator.<Entry>comparingDouble(e -> e.input().distSqr(from)).thenComparing(Entry::golem));
		return out;
	}

	/**
	 * {@link #near} with each team collapsed to one entry: a loaded leader, else a loaded supporter (so a hall does not vanish
	 * from highlights while its leader is unloaded), else the leader, else the smallest UUID.
	 */
	public static List<Entry> halls(ServerLevel level, AABB region, @Nullable UUID except) {
		List<Entry> all = near(level, region, except);
		Map<UUID, Entry> lead = new HashMap<>();
		Map<UUID, Integer> score = new HashMap<>();
		for (Entry e : all) {
			boolean loaded = level.getEntity(e.golem()) instanceof CopperGolem g && g.isAlive();
			int sc = loaded ? (e.isLeader() ? 0 : 1) : (e.isLeader() ? 2 : 3);
			Entry cur = lead.get(e.team());
			if (cur == null || sc < score.get(e.team()) || (sc == score.get(e.team()) && e.golem().compareTo(cur.golem()) < 0)) {
				lead.put(e.team(), e);
				score.put(e.team(), sc);
			}
		}
		List<Entry> out = new ArrayList<>();
		for (Entry e : all) if (lead.get(e.team()).golem().equals(e.golem())) out.add(e);
		return out;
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

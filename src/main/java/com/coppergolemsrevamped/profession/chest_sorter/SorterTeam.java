package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters.Entry;
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters.Key;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Hall teams: Auto-sort Chest Sorters with the same input chest and the same area (same {@link Key}) work one hall together.
 * Membership is derived at runtime from the registry ({@link AutoSorters}), nothing is saved. The leader is the member with the
 * smallest UUID that is loaded; every member's {@code GolemData:storage} is the leader's
 * {@link com.coppergolemsrevamped.core.StoragePlanData} object (shared reference), so planning, painting, previews and
 * reordering of any member act on the one plan, and each member's save holds a current copy of it (the fallback when the
 * leader is gone). See superdoc/features/sorter-teams.md.
 */
public final class SorterTeam {
	private SorterTeam() {}

	/** A source chest claimed for a reorder trip is skipped by the other members for this long (ticks). */
	public static final long CLAIM_TICKS = 200;
	/** "Join nearby hall" looks for an input chest this far (blocks) from the golem. */
	public static final double JOIN_RANGE = 16;

	/** The key each golem was last registered with: a change or a drop means it left its team. */
	private static final Map<CopperGolem, Key> LAST = new WeakHashMap<>();

	private record ClaimKey(ResourceKey<Level> dimension, long pos) {}

	private record Claim(UUID golem, long until) {}

	private static final Map<ClaimKey, Claim> CLAIMS = new HashMap<>();

	/** Called by {@link AutoSorters#refresh} (every tick of a Chest Sorter): leave detection, then the plan is taken from the leader. */
	static void onRefresh(ServerLevel level, CopperGolem golem, GolemData data, @Nullable Key key) {
		Key prev = LAST.get(golem);
		if (prev != null && !prev.equals(key)) detach(golem, data);
		if (key == null) {
			LAST.remove(golem);
			return;
		}
		LAST.put(golem, key);
		CopperGolem leader = leaderOf(level, golem, key);
		if (leader == null || leader == golem) return;
		GolemData ld = GolemData.get(leader);
		if (data.storage != ld.storage) {
			data.storage = ld.storage;
			StoragePlan.invalidate(golem);
		}
	}

	/** A golem that leaves its team keeps a private copy of the shared plan (and its views are stale). */
	private static void detach(CopperGolem golem, GolemData data) {
		int rev = data.storage.revision;
		data.storage = data.storage.copy();
		data.storage.revision = rev + 1;
		StoragePlan.invalidate(golem);
	}

	/** The golem's transient team state is dropped ({@link ChestSorterLogic#forget}): it leaves its team with a private plan copy. */
	static void forget(CopperGolem golem) {
		if (LAST.remove(golem) != null) detach(golem, GolemData.get(golem));
		releaseClaims(golem);
	}

	static void clear() {
		LAST.clear();
		CLAIMS.clear();
	}

	/** The loaded leader golem of the team {@code key} ({@code golem} itself when it leads), null without a team. */
	public static @Nullable CopperGolem leaderOf(ServerLevel level, CopperGolem golem, @Nullable Key key) {
		for (Entry e : AutoSorters.members(level, key)) {
			if (e.golem().equals(golem.getUUID())) return golem;
			if (level.getEntity(e.golem()) instanceof CopperGolem g && g.isAlive()) return g;
		}
		return null;
	}

	/** The golem's team leader (may be the golem itself), null when it has no team (no Auto sort, input or area). */
	public static @Nullable CopperGolem leader(ServerLevel level, CopperGolem golem) {
		return leaderOf(level, golem, AutoSorters.keyOf(level, GolemData.get(golem)));
	}

	/** Members of the golem's team including itself (registered ones); 1 without teammates. */
	public static int size(ServerLevel level, CopperGolem golem) {
		return Math.max(1, AutoSorters.members(level, AutoSorters.keyOf(level, GolemData.get(golem))).size());
	}

	/** The other loaded members of the golem's team. */
	public static List<CopperGolem> mates(ServerLevel level, CopperGolem golem) {
		List<CopperGolem> out = new ArrayList<>();
		Key key = AutoSorters.keyOf(level, GolemData.get(golem));
		if (key == null) return out;
		for (Entry e : AutoSorters.members(level, key)) {
			if (e.golem().equals(golem.getUUID())) continue;
			if (level.getEntity(e.golem()) instanceof CopperGolem g && g.isAlive()) out.add(g);
		}
		return out;
	}

	/** One line for the storage menu and the Status tab, null for a golem alone. */
	public static @Nullable String info(ServerLevel level, CopperGolem golem) {
		int n = size(level, golem);
		if (n < 2) return null;
		CopperGolem lead = leader(level, golem);
		String who = lead == null || lead == golem ? "this golem" : lead.getName().getString();
		return "Team: " + n + " golems (leader: " + who + ")";
	}

	// -- reorder claims ---------------------------------------------------------------------------------------------

	/** True when another golem holds an unexpired claim on the chest at {@code pos}. */
	public static boolean claimedByOther(ServerLevel level, CopperGolem golem, BlockPos pos) {
		Claim c = CLAIMS.get(new ClaimKey(level.dimension(), pos.asLong()));
		return c != null && c.until() > level.getGameTime() && !c.golem().equals(golem.getUUID());
	}

	public static void claim(ServerLevel level, CopperGolem golem, BlockPos pos) {
		long now = level.getGameTime();
		CLAIMS.values().removeIf(c -> c.until() <= now);
		CLAIMS.put(new ClaimKey(level.dimension(), pos.asLong()), new Claim(golem.getUUID(), now + CLAIM_TICKS));
	}

	public static void releaseClaims(CopperGolem golem) {
		if (!CLAIMS.isEmpty()) CLAIMS.values().removeIf(c -> c.golem().equals(golem.getUUID()));
	}

	// -- joining ----------------------------------------------------------------------------------------------------

	/** Assigning {@code input}: joins the hall that already uses that chest. The player message, or null when no hall uses it. */
	public static @Nullable String autoJoin(ServerLevel level, CopperGolem golem, GolemData data, BlockPos input) {
		Entry best = null;
		Key mine = AutoSorters.keyOf(level, data);
		for (Entry e : AutoSorters.near(level, new AABB(input).inflate(ChestSorterProfession.MAX_AREA * 2.0), golem.getUUID())) {
			if (e.input() != null && e.input().equals(input) && !java.util.Objects.equals(e.team(), mine) && (best == null || e.golem().compareTo(best.golem()) < 0)) best = e;
		}
		return best == null ? null : joinHall(level, golem, data, best);
	}

	/** "Join nearby hall": the nearest other Auto-sort hall whose input chest is within {@link #JOIN_RANGE} of the golem. */
	public static @Nullable String joinNearby(ServerLevel level, CopperGolem golem, GolemData data) {
		Entry best = null;
		double bd = Double.MAX_VALUE;
		Vec3 me = golem.position();
		Key mine = AutoSorters.keyOf(level, data);
		for (Entry e : AutoSorters.near(level, new AABB(me, me).inflate(JOIN_RANGE + ChestSorterProfession.MAX_AREA * 2.0), golem.getUUID())) {
			if (e.input() == null || e.team() == null || e.team().equals(mine)) continue;
			double d = Math.sqrt(e.input().distToCenterSqr(me));
			if (d <= JOIN_RANGE && (d < bd || (d == bd && best != null && e.golem().compareTo(best.golem()) < 0))) {
				best = e;
				bd = d;
			}
		}
		return best == null ? null : joinHall(level, golem, data, best);
	}

	/** Copies the hall's input, area and Auto-sort settings from a loaded member onto {@code golem} and registers it, so it is a member at once. */
	private static @Nullable String joinHall(ServerLevel level, CopperGolem golem, GolemData data, Entry hall) {
		CopperGolem lead = null;
		for (Entry e : AutoSorters.members(level, hall.team())) {
			if (level.getEntity(e.golem()) instanceof CopperGolem g && g.isAlive() && g != golem) {
				lead = g;
				break;
			}
		}
		if (lead == null) return null;
		GolemData ld = GolemData.get(lead);
		for (String k : new String[] {ChestSorterProfession.INPUT, "area_a", "area_b"}) {
			BlockPos p = ld.assignments.get(k);
			if (p != null) data.assignments.put(k, p);
		}
		data.autoSort = true;
		data.stackVertically = ld.stackVertically;
		data.groupSimilar = ld.groupSimilar;
		data.rememberItems = ld.rememberItems;
		GolemData.save(golem, data);
		AutoSorters.refresh(level, golem, data);
		return "Joined the storage hall of " + lead.getName().getString() + " (" + size(level, golem) + " golems)";
	}
}

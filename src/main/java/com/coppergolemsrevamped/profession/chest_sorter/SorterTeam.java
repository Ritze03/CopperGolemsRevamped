package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.SorterRole;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters.Entry;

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

/**
 * Hall teams: a Chest Sorter in the {@link SorterRole#SUPPORTER} role helps the {@link SorterRole#LEADER} that uses the same
 * input chest. A team is a leader plus its bound supporters; nothing but the role (and the bound leader's UUID, kept for a
 * leader that is not loaded) is saved. While bound and the leader is loaded, a supporter mirrors the leader every tick
 * ({@link #bind}): area, Auto sort, Stack vertically, Group similar, Remember items, Keep layout, and it uses the leader's
 * {@link StoragePlanData} object itself (shared reference), so planning, painting and reordering through any member act on the
 * one plan. A supporter never syncs or re-plans it. See superdoc/features/sorter-teams.md.
 */
public final class SorterTeam {
	private SorterTeam() {}

	/** A source chest claimed for a reorder trip is skipped by the other members for this long (ticks). */
	public static final long CLAIM_TICKS = 200;

	/** How a golem relates to its leader after {@link #bind}. */
	public enum Bind {
		/** Role leader. */
		LEADER,
		/** Supporter, leader loaded: mirrored live, plan shared. */
		BOUND,
		/** Supporter, leader registered but not loaded (or not seen lately): keeps working on its last mirrored copy. */
		LEADER_ABSENT,
		/** Supporter without a leader using its input chest (or whose leader stopped being one): idles. */
		UNBOUND
	}

	private static final Map<CopperGolem, Bind> STATE = new WeakHashMap<>();
	/** The leader's plan object a supporter shares right now: if it is still the golem's storage the plan is shared. */
	private static final Map<CopperGolem, StoragePlanData> SHARED = new WeakHashMap<>();
	/** Game time a supporter first missed its leader (transient). */
	private static final Map<CopperGolem, Long> ABSENT_SINCE = new WeakHashMap<>();
	/** A leader that cannot be found for this long (ticks, 5 minutes; a test hook) is treated as gone: the supporter unbinds. */
	public static final long ABSENT_TICKS = 6000;

	/** Test hook: pretends the golem has missed its leader since game time {@code since}. */
	public static void testAbsentSince(CopperGolem golem, long since) {
		ABSENT_SINCE.put(golem, since);
	}
	private static final Map<CopperGolem, String> LEADER_NAME = new WeakHashMap<>();

	private record ClaimKey(ResourceKey<Level> dimension, long pos) {}

	private record Claim(UUID golem, long until) {}

	private static final Map<ClaimKey, Claim> CLAIMS = new HashMap<>();

	/** The id of the golem's team: its leader's UUID (a leader's own). */
	public static UUID teamId(CopperGolem golem, GolemData data) {
		return data.role == SorterRole.SUPPORTER && data.leader != null ? data.leader : golem.getUUID();
	}

	public static Bind state(CopperGolem golem, GolemData data) {
		return data.role == SorterRole.LEADER ? Bind.LEADER : STATE.getOrDefault(golem, Bind.UNBOUND);
	}

	private static @Nullable CopperGolem loaded(ServerLevel level, UUID id) {
		return level.getEntity(id) instanceof CopperGolem g && g.isAlive() ? g : null;
	}

	/**
	 * A supporter's per-tick binding (from {@link AutoSorters#refresh}): the leader is the registered leader that uses the
	 * supporter's input chest (several: most supporters, then smallest UUID). Loaded: mirror it and share its plan. Not loaded
	 * but remembered ({@code data.leader}): keep working on a private copy. Otherwise unbound.
	 */
	static Bind bind(ServerLevel level, CopperGolem golem, GolemData data) {
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		Entry le = in == null ? null : AutoSorters.leaderUsing(level, in, golem.getUUID());
		CopperGolem lead = le == null ? null : loaded(level, le.golem());
		GolemData ld = lead == null ? null : GolemData.get(lead);
		Bind r;
		if (le != null) data.leader = le.golem();
		if (lead != null && ld.role == SorterRole.LEADER) {
			r = Bind.BOUND;
			mirror(golem, data, lead, ld);
		} else if (le != null || (in != null && data.leader != null && level.getEntity(data.leader) == null)) {
			r = Bind.LEADER_ABSENT;
		} else {
			r = Bind.UNBOUND;
			data.leader = null;
		}
		if (r == Bind.LEADER_ABSENT) {
			long now = level.getGameTime();
			long since = ABSENT_SINCE.computeIfAbsent(golem, g -> now);
			if (now - since > ABSENT_TICKS) { // killed or removed leader: stop waiting, keep the private copy
				data.leader = null;
				r = Bind.UNBOUND;
				ABSENT_SINCE.remove(golem);
			}
		} else {
			ABSENT_SINCE.remove(golem);
		}
		if (r != Bind.BOUND) unshare(golem, data);
		STATE.put(golem, r);
		return r;
	}

	private static void mirror(CopperGolem golem, GolemData data, CopperGolem lead, GolemData ld) {
		for (String k : new String[] {"area_a", "area_b"}) {
			BlockPos p = ld.assignments.get(k);
			if (p != null) data.assignments.put(k, p);
		}
		data.autoSort = ld.autoSort;
		data.stackVertically = ld.stackVertically;
		data.groupSimilar = ld.groupSimilar;
		data.rememberItems = ld.rememberItems;
		data.keepLayoutTake = ld.keepLayoutTake;
		data.keepLayoutStore = ld.keepLayoutStore;
		LEADER_NAME.put(golem, lead.getName().getString());
		if (data.storage != ld.storage) {
			data.storage = ld.storage;
			StoragePlan.invalidate(golem);
		}
		SHARED.put(golem, ld.storage);
	}

	/** A golem that shared a plan keeps a private copy of it (revision bumped so cached views are stale). */
	private static void unshare(CopperGolem golem, GolemData data) {
		StoragePlanData shared = SHARED.remove(golem);
		if (shared == null || shared != data.storage) return;
		int rev = data.storage.revision;
		data.storage = data.storage.copy();
		data.storage.revision = rev + 1;
		StoragePlan.invalidate(golem);
	}

	/** A leader never shares a plan: if it still holds a shared object (it was a supporter), it gets a private copy. */
	static void ensureOwnPlan(CopperGolem golem, GolemData data) {
		unshare(golem, data);
		STATE.remove(golem);
	}

	/** Back to the leader role (also a profession change away from the sorter): a private copy of the plan, settings and targets stay. */
	public static void leave(CopperGolem golem, GolemData data) {
		SHARED.remove(golem);
		int rev = data.storage.revision; // always a copy: a leader's object is shared by its supporters, which keep it
		data.storage = data.storage.copy();
		data.storage.revision = rev + 1;
		StoragePlan.invalidate(golem);
		data.role = SorterRole.LEADER;
		data.leader = null;
		STATE.remove(golem);
	}

	/** The golem's transient team state is dropped ({@link ChestSorterLogic#forget}). */
	static void forget(CopperGolem golem) {
		unshare(golem, GolemData.get(golem));
		STATE.remove(golem);
		LEADER_NAME.remove(golem);
		releaseClaims(golem);
	}

	static void clear() {
		STATE.clear();
		SHARED.clear();
		LEADER_NAME.clear();
		CLAIMS.clear();
	}

	/** True when plan edits through this golem reach a plan it may change: a leader, or a supporter whose loaded leader's plan it shares. */
	public static boolean canEdit(CopperGolem golem, GolemData data) {
		return data.role == SorterRole.LEADER || (STATE.get(golem) == Bind.BOUND && SHARED.get(golem) == data.storage);
	}

	/** The other loaded members of the golem's team (its leader and the other supporters). */
	public static List<CopperGolem> mates(ServerLevel level, CopperGolem golem) {
		List<CopperGolem> out = new ArrayList<>();
		GolemData data = GolemData.get(golem);
		for (Entry e : AutoSorters.members(level, teamId(golem, data))) {
			if (e.golem().equals(golem.getUUID())) continue;
			CopperGolem g = loaded(level, e.golem());
			if (g != null) out.add(g);
		}
		return out;
	}

	/** Loaded members of the golem's team including itself; 1 without teammates. */
	public static int size(ServerLevel level, CopperGolem golem) {
		return 1 + mates(level, golem).size();
	}

	/** The loaded leader of the golem's team (the golem itself for a leader), null when not loaded or unbound. */
	public static @Nullable CopperGolem leader(ServerLevel level, CopperGolem golem) {
		GolemData data = GolemData.get(golem);
		if (data.role == SorterRole.LEADER) return golem;
		return state(golem, data) == Bind.UNBOUND || data.leader == null ? null : loaded(level, data.leader);
	}

	/** One line for the storage menu and the Status tab, null for a golem alone. */
	public static @Nullable String info(ServerLevel level, CopperGolem golem) {
		GolemData data = GolemData.get(golem);
		if (data.role == SorterRole.SUPPORTER && state(golem, data) == Bind.UNBOUND) return null;
		int n = size(level, golem);
		if (n < 2) return null;
		CopperGolem lead = leader(level, golem);
		String who = lead == golem ? "this golem" : lead != null ? lead.getName().getString() : LEADER_NAME.getOrDefault(golem, "not loaded");
		return "Team: " + n + " golems (leader: " + who + ")";
	}

	/** The leader's name as last seen by a supporter (for texts). */
	public static String leaderName(CopperGolem golem) {
		return LEADER_NAME.getOrDefault(golem, "its leader");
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

	// -- roles and input ----------------------------------------------------------------------------------------------

	/** Settings "Role" toggle. The chat message. */
	public static String toggleRole(ServerLevel level, CopperGolem golem, GolemData data) {
		if (data.role == SorterRole.LEADER) {
			data.role = SorterRole.SUPPORTER;
			data.leader = null;
			GolemData.save(golem, data);
			AutoSorters.refresh(level, golem, data);
			return supporterMessage(level, golem, data, "Now a supporter") + " Its own plan, painted chests and layout slots are replaced by the leader's.";
		}
		leave(golem, data);
		GolemData.save(golem, data);
		AutoSorters.refresh(level, golem, data);
		return "Now a leader: it keeps a copy of the plan, area and settings of the hall it helped. This golem now has its own plan on the same area: give it a different area, or both will leave each other's chests alone.";
	}

	private static String supporterMessage(ServerLevel level, CopperGolem golem, GolemData data, String prefix) {
		Bind b = state(golem, data);
		if (b == Bind.UNBOUND) return prefix + ": set the input chest of a leader.";
		return prefix + " of " + leaderName(golem) + " (" + size(level, golem) + " golems).";
	}

	/**
	 * After a Chest Sorter was assigned the input chest {@code input}: a supporter (re)binds to the leader using it; a leader
	 * stays independent and is only told when another leader uses that chest. The chat message or null.
	 */
	public static @Nullable String afterInputAssigned(ServerLevel level, CopperGolem golem, GolemData data, BlockPos input) {
		if (data.role == SorterRole.SUPPORTER) {
			data.leader = null;
			GolemData.save(golem, data);
			AutoSorters.refresh(level, golem, data);
			return supporterMessage(level, golem, data, "Supporting");
		}
		Entry other = AutoSorters.leaderUsing(level, input, golem.getUUID());
		if (other == null) return null;
		String who = level.getEntity(other.golem()) instanceof CopperGolem g ? g.getName().getString() : "another golem";
		return "This input feeds " + who + "'s hall. Switch this golem to Supporter to help it.";
	}

	/** What a supporter says about itself, null for a leader or a bound supporter that works normally. */
	public static @Nullable String supporterStatus(CopperGolem golem, GolemData data) {
		if (data.role != SorterRole.SUPPORTER) return null;
		return switch (state(golem, data)) {
			case UNBOUND -> "Supporter: set the input chest of a leader";
			case LEADER_ABSENT -> "Supporting " + leaderName(golem) + " (leader not loaded)";
			default -> data.storage.hasPlan() ? null : "Supporting " + leaderName(golem) + ": waiting for its plan";
		};
	}
}

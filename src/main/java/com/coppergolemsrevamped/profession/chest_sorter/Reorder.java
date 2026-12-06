package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic.Dest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.coppergolemsrevamped.profession.cleaner.CleanerLogic;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Reordering (Auto sort with a plan): items lying in the wrong planned chest are moved to where the plan puts them. Pure
 * decisions over {@link Dest}s; the trip itself is in {@link ChestSorterLogic}. See storage-plan.md, Reorder.
 * Rank 0 = wrong category, or an Overflow chest holding something its category has room for now (drain back);
 * rank 1 = right category, wrong sub-category chest whose own sub has room.
 */
final class Reorder {
	private Reorder() {}

	/** Per-scan cache: the plan targets of an item type over all chests (the source chest is only removed when it is among them). */
	static final class Memo {
		final Map<Item, List<Dest>> full = new HashMap<>();
		/** The lock rule per item key, and the step-out targets per item key and source chest (see sameSub). */
		final Map<String, Boolean> locked = new HashMap<>();
		final Map<String, List<Dest>> step = new HashMap<>();
		/** Per item: the chests holding it with their count, in plan order (built on first use, see consolidate). */
		@Nullable Map<Item, List<Hold>> holds;
	}

	/** A chest holding an item: its index in the scan's chest list (plan order) and how many of the item it holds. */
	private record Hold(Dest dest, int idx, int count) {}

	private static Map<Item, List<Hold>> holds(List<Dest> dests, Memo memo) {
		if (memo.holds != null) return memo.holds;
		Map<Item, List<Hold>> out = new HashMap<>();
		for (int idx = 0; idx < dests.size(); idx++) {
			Container c = dests.get(idx).container();
			Map<Item, Integer> here = new HashMap<>();
			for (int i = 0; i < c.getContainerSize(); i++) {
				ItemStack st = c.getItem(i);
				if (!st.isEmpty()) here.merge(st.getItem(), st.getCount(), Integer::sum);
			}
			for (Map.Entry<Item, Integer> e : here.entrySet()) out.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(new Hold(dests.get(idx), idx, e.getValue()));
		}
		return memo.holds = out;
	}

	/**
	 * Consolidation, rank 2 (the lowest): an item that lies in two chests of its sub-category at the same tier (or a worse one than
	 * the target's), with all of the source's share fitting into the other chest, moves its portion from the chest that holds less
	 * of it to the one that holds more (equal amounts: from the later chest in plan order to the earlier one). That strictly
	 * lowers the number of chests the item occupies and always runs in one direction, so nothing ping-pongs. Never into a worse tier.
	 */
	private static List<Dest> consolidate(List<Dest> dests, Dest source, ItemStack stack, GolemData data, Memo memo, int @Nullable [] rank, StorageCategories.Slot s) {
		String key = StoragePlan.itemKey(stack.getItem());
		int ts = StoragePlan.tierOf(data.storage, source.pos(), s, key);
		List<Hold> hs = holds(dests, memo).get(stack.getItem());
		if (ts < 0 || ts > 3 || hs == null) return List.of();
		Hold me = null;
		for (Hold h : hs) if (h.dest().pos().equals(source.pos())) me = h;
		// me == null: the source holds none of it any more, the stack is on its way (a trip's delivery): any holder with room will do
		if (me == null ? hs.isEmpty() : hs.size() < 2) return List.of();
		int mine = me == null ? stack.getCount() : me.count();
		List<Hold> cand = new ArrayList<>();
		for (Hold h : hs) {
			if (h == me) continue;
			int tt = StoragePlan.tierOf(data.storage, h.dest().pos(), s, key);
			if (tt < 0 || tt > Math.min(ts, 2)) continue; // never into another item's own chest: pointless when its own chests are full
			if (me != null && (h.count() < me.count() || (h.count() == me.count() && h.idx() > me.idx()))) continue; // only towards the chest holding more
			if (TransporterLogic.roomFor(h.dest().container(), stack, ChestSorterLogic.store(data, h.dest().container())) < mine) continue;
			cand.add(h);
		}
		if (cand.isEmpty()) return List.of();
		cand.sort(java.util.Comparator.comparingInt(Hold::count).reversed().thenComparingInt(Hold::idx));
		if (rank != null) rank[0] = 2;
		List<Dest> out = new ArrayList<>(cand.size());
		for (Hold h : cand) out.add(h.dest());
		return out;
	}

	/** The chest's plan code (chests not in the plan count as Overflow). */
	private static int code(GolemData data, Dest d) {
		Integer c = data.storage.plan.get(d.pos().asLong());
		return c == null ? StoragePlanData.code(StorageCategories.OVERFLOW, 0) : c;
	}

	/** Where a stack lying in {@code source} should move (chests with room, source excluded), empty when it is where it belongs or has nowhere to go. */
	static List<Dest> targets(List<Dest> dests, Dest source, ItemStack stack, GolemData data, Memo memo) {
		return rankedTargets(dests, source, stack, data, memo, null);
	}

	/** As {@link #targets}; {@code rank} (if not null) gets the rank of the move in [0]. */
	private static List<Dest> rankedTargets(List<Dest> dests, Dest source, ItemStack stack, GolemData data, Memo memo, int @Nullable [] rank) {
		int code = code(data, source);
		int cc = StoragePlanData.catOf(code);
		StorageCategories.Slot s = StorageCategories.classify(stack);
		boolean overflowSrc = cc == StorageCategories.OVERFLOW;
		if (overflowSrc && s.cat() == StorageCategories.OVERFLOW) return List.of();
		if (cc == s.cat() && StoragePlanData.subOf(code) == s.sub()) {
			List<Dest> t = sameSub(dests, source, stack, data, memo, rank, s);
			return t.isEmpty() ? consolidate(dests, source, stack, data, memo, rank, s) : t;
		}
		List<Dest> t = memo.full.computeIfAbsent(stack.getItem(), k -> StoragePlan.targets(dests, stack, data));
		if (t.isEmpty()) return t;
		// the plan's best chests include the source itself: the item is already where it would go (a spill or Overflow stack that stays)
		if (t.stream().anyMatch(d -> d.pos().equals(source.pos()))) return List.of();
		int tcode = code(data, t.get(0));
		// a stack outside its sub (Overflow, spill) never goes into another item's own chest: it would only trade places with a stack that steps out
		if ((overflowSrc || cc == s.cat()) && StoragePlanData.catOf(tcode) == s.cat() && StoragePlanData.subOf(tcode) == s.sub()
			&& StoragePlan.tierOf(data.storage, t.get(0).pos(), s, StoragePlan.itemKey(stack.getItem())) == 3) return List.of();
		int r;
		if (overflowSrc) {
			if (StoragePlanData.catOf(tcode) == StorageCategories.OVERFLOW) return List.of(); // its category has no room: it stays
			r = 0;
		} else if (cc != s.cat()) {
			r = 0;
		} else {
			if (StoragePlanData.catOf(tcode) != s.cat() || StoragePlanData.subOf(tcode) != s.sub()) return List.of(); // only into its own sub
			r = 1;
		}
		if (rank != null) rank[0] = r;
		return t;
	}

	/**
	 * A stack lying in a chest of its own sub-category: with one item per chest (storage-plan.md) it moves only into a strictly
	 * better tier ({@link StoragePlan#tierOf}: own chest, shared chest assigned to it, free chest, another item's chest) that has
	 * room, rank 1. In its own chest, or with no assignment, it stays.
	 */
	private static List<Dest> sameSub(List<Dest> dests, Dest source, ItemStack stack, GolemData data, Memo memo, int @Nullable [] rank, StorageCategories.Slot s) {
		if (data.storage.owners.isEmpty()) return List.of();
		String key = StoragePlan.itemKey(stack.getItem());
		int ts = StoragePlan.tierOf(data.storage, source.pos(), s, key);
		if (ts <= 0) return List.of();
		List<Dest> t = memo.full.computeIfAbsent(stack.getItem(), k -> StoragePlan.targets(dests, stack, data));
		if (t.isEmpty()) return t;
		int tt = StoragePlan.tierOf(data.storage, t.get(0).pos(), s, key);
		if (tt < ts) {
			if (rank != null) rank[0] = 1;
			return t;
		}
		// Items locked in each other's full own chests (two, or a cycle of three or more; the sub has no other room): the stack
		// steps out to a spill or Overflow chest, which frees a slot so that some item reaches its own chest; the stack then drains
		// back to its own chest. Steps out only when its own chest is full and holds another item. Spill/Overflow stacks never go
		// back into a foreign own chest (see rankedTargets), so nothing ping-pongs. Both parts are memoised per scan.
		if (ts == 3 && memo.locked.computeIfAbsent(key, k -> lockedOwn(dests, stack, key, data, s))) {
			// the source itself is not a way out: taking the stack frees room there, which must not count
			List<Dest> out = memo.step.computeIfAbsent(key + "@" + source.pos().asLong(), k -> StoragePlan.targets(dests, stack, data, source.pos()));
			if (!out.isEmpty() && StoragePlan.tierOf(data.storage, out.get(0).pos(), s, key) > ts) {
				if (rank != null) rank[0] = 1;
				return out;
			}
		}
		return List.of();
	}

	/** True when an own chest of {@code key} has no room for {@code stack} and holds some other item (the item is locked out of its own chest). */
	private static boolean lockedOwn(List<Dest> dests, ItemStack stack, String key, GolemData data, StorageCategories.Slot s) {
		for (Dest d : dests) {
			if (StoragePlan.tierOf(data.storage, d.pos(), s, key) != 0) continue;
			Container c = d.container();
			if (TransporterLogic.roomFor(c, stack, ChestSorterLogic.store(data, c)) > 0) continue;
			for (int i = 0; i < c.getContainerSize(); i++) {
				ItemStack st = c.getItem(i);
				if (!st.isEmpty() && !st.is(stack.getItem())) return true;
			}
		}
		return false;
	}

	/** A stack the golem can take out ({@code Keep layout (taking)} leaves 1 per slot: a stack of 1 then never moves). */
	private static boolean movable(Container c, ItemStack st, GolemData data) {
		return !st.isEmpty() && TransporterLogic.takeable(c, st, data.keepLayoutTake) > 0;
	}

	/**
	 * Chests of other Auto-sort Chest Sorters' halls: their input chests and everything inside their areas. Two golems with
	 * overlapping areas would otherwise move items back and forth by their different plans; such chests are left to sorting
	 * only (a hall belongs to one team, see sorter-teams.md).
	 */
	record Foreign(Set<Long> inputs, List<AABB> areas) {
		static final Foreign NONE = new Foreign(Set.of(), List.of());

		List<Dest> filter(List<Dest> dests) {
			if (inputs.isEmpty() && areas.isEmpty()) return dests;
			List<Dest> out = new ArrayList<>(dests.size());
			outer:
			for (Dest d : dests) {
				if (inputs.contains(d.pos().asLong())) continue;
				for (AABB a : areas) if (a.contains(d.pos().getX() + 0.5, d.pos().getY() + 0.5, d.pos().getZ() + 0.5)) continue outer;
				out.add(d);
			}
			return out;
		}
	}

	static Foreign foreign(ServerLevel level, CopperGolem golem, GolemData data) {
		AABB box = CleanerLogic.box(data);
		if (box == null) return Foreign.NONE;
		Set<Long> inputs = new HashSet<>();
		List<AABB> areas = new ArrayList<>();
		java.util.UUID mine = SorterTeam.teamId(golem, data);
		for (AutoSorters.Entry o : AutoSorters.near(level, box.inflate(1), golem.getUUID())) {
			if (mine.equals(o.team())) continue; // teammates work the same hall by the same plan
			if (o.input() != null) inputs.add(o.input().asLong());
			areas.add(o.box());
		}
		return inputs.isEmpty() && areas.isEmpty() ? Foreign.NONE : new Foreign(inputs, areas);
	}

	/** Stacks in planned chests that could move now (a target with room). */
	static int count(List<Dest> dests, GolemData data) {
		Memo memo = new Memo();
		int n = 0;
		for (Dest d : dests) {
			Container c = d.container();
			for (int i = 0; i < c.getContainerSize(); i++) {
				ItemStack st = c.getItem(i);
				if (movable(c, st, data) && !targets(dests, d, st, data, memo).isEmpty()) n++;
			}
		}
		return n;
	}

	/** The chest to reorder next: the nearest to the golem with a rank 0 stack, else the nearest with a rank 1 stack; null when all is in place. */
	static @Nullable Dest findSource(CopperGolem golem, List<Dest> dests, GolemData data) {
		return findSource(golem, dests, data, p -> false);
	}

	/** As above, never a chest {@code skip} accepts (a source another team member works on, see SorterTeam). */
	static @Nullable Dest findSource(CopperGolem golem, List<Dest> dests, GolemData data, java.util.function.Predicate<BlockPos> skip) {
		Memo memo = new Memo();
		int[] rank = new int[1];
		Dest best = null;
		int bestRank = 3;
		double bd = Double.MAX_VALUE;
		for (Dest d : dests) {
			int r = 3;
			if (skip.test(d.pos())) continue;
			Container c = d.container();
			for (int i = 0; i < c.getContainerSize() && r > 0; i++) {
				ItemStack st = c.getItem(i);
				if (movable(c, st, data) && !rankedTargets(dests, d, st, data, memo, rank).isEmpty()) r = Math.min(r, rank[0]);
			}
			if (r == 3) continue;
			double dd = golem.distanceToSqr(Vec3.atCenterOf(d.pos()));
			if (r < bestRank || (r == bestRank && dd < bd)) {
				best = d;
				bestRank = r;
				bd = dd;
			}
		}
		return best;
	}
}

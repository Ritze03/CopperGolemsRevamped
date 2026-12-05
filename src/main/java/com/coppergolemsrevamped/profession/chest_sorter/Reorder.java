package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic.Dest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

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
		if (cc == s.cat() && StoragePlanData.subOf(code) == s.sub()) return List.of();
		List<Dest> t = memo.full.computeIfAbsent(stack.getItem(), k -> StoragePlan.targets(dests, stack, data));
		if (t.isEmpty()) return t;
		if (t.stream().anyMatch(d -> d.pos().equals(source.pos()))) {
			List<Dest> rest = new ArrayList<>(dests.size());
			for (Dest d : dests) if (!d.pos().equals(source.pos())) rest.add(d);
			t = StoragePlan.targets(rest, stack, data);
			if (t.isEmpty()) return t;
		}
		int tcode = code(data, t.get(0));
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

	/** Stacks in planned chests that could move now (a target with room). */
	static int count(List<Dest> dests, GolemData data) {
		Memo memo = new Memo();
		int n = 0;
		for (Dest d : dests) {
			Container c = d.container();
			for (int i = 0; i < c.getContainerSize(); i++) {
				ItemStack st = c.getItem(i);
				if (!st.isEmpty() && !targets(dests, d, st, data, memo).isEmpty()) n++;
			}
		}
		return n;
	}

	/** The chest to reorder next: the nearest to the golem with a rank 0 stack, else the nearest with a rank 1 stack; null when all is in place. */
	static @Nullable Dest findSource(CopperGolem golem, List<Dest> dests, GolemData data) {
		Memo memo = new Memo();
		int[] rank = new int[1];
		Dest best = null;
		int bestRank = 2;
		double bd = Double.MAX_VALUE;
		for (Dest d : dests) {
			int r = 2;
			Container c = d.container();
			for (int i = 0; i < c.getContainerSize() && r > 0; i++) {
				ItemStack st = c.getItem(i);
				if (!st.isEmpty() && !rankedTargets(dests, d, st, data, memo, rank).isEmpty()) r = Math.min(r, rank[0]);
			}
			if (r == 2) continue;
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

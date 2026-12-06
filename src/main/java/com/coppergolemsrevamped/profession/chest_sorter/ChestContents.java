package com.coppergolemsrevamped.profession.chest_sorter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The canonical order of a chest's contents (superdoc/features/chest-sorter.md, "Sorting chest contents"): partial stacks of the
 * identical item (same item and same components) merged, slots ordered by numeric registry id of the item ascending, then the
 * variant's first occurrence in the chest (stable across restarts), then count descending, empty slots at the end. A double chest is one 54-slot container, so it is sorted as one.
 */
public final class ChestContents {
	private ChestContents() {}

	/** Items of {@code item} (any components) in {@code c}. */
	public static int count(Container c, Item item) {
		int n = 0;
		for (int i = 0; i < c.getContainerSize(); i++) {
			ItemStack st = c.getItem(i);
			if (st.is(item)) n += st.getCount();
		}
		return n;
	}

	/** The contents of {@code c} in canonical order, one entry per slot (empty stacks last). */
	static List<ItemStack> canonical(Container c) {
		int size = c.getContainerSize();
		List<ItemStack> groups = new ArrayList<>();
		for (int i = 0; i < size; i++) {
			ItemStack st = c.getItem(i);
			if (st.isEmpty()) continue;
			ItemStack into = null;
			for (ItemStack g : groups) if (ItemStack.isSameItemSameComponents(g, st)) {
				into = g;
				break;
			}
			if (into == null) groups.add(st.copy());
			else into.grow(st.getCount()); // may exceed the max size for now, split below
		}
		List<ItemStack> out = new ArrayList<>();
		java.util.Map<ItemStack, Integer> order = new java.util.IdentityHashMap<>(); // first occurrence of the variant in the chest: stable, unlike a hash of the components
		for (ItemStack g : groups) {
			int max = Math.max(1, Math.min(g.getMaxStackSize(), c.getMaxStackSize()));
			int left = g.getCount();
			while (left > 0) {
				int n = Math.min(max, left);
				ItemStack part = g.copyWithCount(n);
				order.put(part, groups.indexOf(g));
				out.add(part);
				left -= n;
			}
		}
		out.sort(Comparator.<ItemStack>comparingInt(s -> BuiltInRegistries.ITEM.getId(s.getItem()))
			.thenComparingInt(order::get)
			.thenComparing(Comparator.<ItemStack>comparingInt(ItemStack::getCount).reversed()));
		while (out.size() < size) out.add(ItemStack.EMPTY);
		return out;
	}

	/** True when {@code c} is already in canonical order (a merge or a move would change nothing). */
	public static boolean sorted(Container c) {
		List<ItemStack> want = canonical(c);
		if (want.size() != c.getContainerSize()) return true; // oversized stacks would need more slots than there are: never touch such a chest
		for (int i = 0; i < want.size(); i++) {
			ItemStack have = c.getItem(i);
			ItemStack w = want.get(i);
			if (have.isEmpty() != w.isEmpty()) return false;
			if (!have.isEmpty() && (have.getCount() != w.getCount() || !ItemStack.isSameItemSameComponents(have, w))) return false;
		}
		return true;
	}

	/** Puts {@code c} into canonical order in place; returns true when anything changed. Item counts are conserved. */
	public static boolean sort(Container c) {
		if (sorted(c)) return false;
		List<ItemStack> want = canonical(c);
		for (int i = 0; i < want.size(); i++) c.setItem(i, want.get(i));
		c.setChanged();
		return true;
	}
}

package com.coppergolemsrevamped.profession.chest_sorter;

import java.util.HashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The creative-menu order of items (tab, then position in the tab), the sort key of Chest Sorter's Auto sort. Built once
 * per server run from {@link CreativeModeTabs}; an item not in any tab sorts after all others, by registry id.
 */
final class ItemOrder {
	private ItemOrder() {}

	private static @Nullable Map<Item, Integer> order;

	/** Builds the table on first use (the search, hotbar, inventory and operator tabs are skipped; first occurrence wins). */
	static void ensure(ServerLevel level) {
		if (order != null) return;
		Map<Item, Integer> m = new HashMap<>();
		CreativeModeTabs.tryRebuildTabContents(level.enabledFeatures(), false, level.registryAccess());
		for (CreativeModeTab tab : CreativeModeTabs.allTabs()) {
			if (tab.getType() != CreativeModeTab.Type.CATEGORY || "op_blocks".equals(BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab).getPath())) continue;
			for (ItemStack st : tab.getDisplayItems()) m.putIfAbsent(st.getItem(), m.size());
		}
		order = m;
	}

	static int of(Item item) {
		Integer i = order == null ? null : order.get(item);
		return i != null ? i : 1_000_000 + BuiltInRegistries.ITEM.getId(item);
	}
}

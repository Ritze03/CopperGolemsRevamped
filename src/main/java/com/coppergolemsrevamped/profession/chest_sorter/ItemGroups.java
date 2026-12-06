package com.coppergolemsrevamped.profession.chest_sorter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The Chest Sorter's "Group similar items" groups (see superdoc/features/chest-sorter.md, Item groups): one fixed list,
 * no config. An item may be in several groups; two items are similar when they share one.
 */
public final class ItemGroups {
	private ItemGroups() {}

	record Group(String name, Predicate<ItemStack> test) {}

	static final List<Group> ALL = new ArrayList<>();

	private static String path(ItemStack s) {
		return BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
	}

	private static Predicate<ItemStack> tags(String... names) {
		List<TagKey<Item>> keys = new ArrayList<>();
		for (String n : names) keys.add(TagKey.create(Registries.ITEM, Identifier.withDefaultNamespace(n)));
		return s -> {
			for (TagKey<Item> k : keys) if (s.is(k)) return true;
			return false;
		};
	}

	private static Predicate<ItemStack> items(Item... list) {
		Set<Item> set = Set.of(list);
		return s -> set.contains(s.getItem());
	}

	private static void add(String name, Predicate<ItemStack> test) {
		ALL.add(new Group(name, test));
	}

	static {
		add("Saplings", tags("saplings"));
		add("Logs", tags("logs"));
		add("Planks", tags("planks"));
		add("Leaves", tags("leaves"));
		add("Ingots & raw metals", items(Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT, Items.NETHERITE_INGOT, Items.NETHERITE_SCRAP,
			Items.ANCIENT_DEBRIS, Items.RAW_IRON, Items.RAW_GOLD, Items.RAW_COPPER));
		add("Nuggets", tags("metal_nuggets"));
		add("Gems & minerals", items(Items.DIAMOND, Items.EMERALD, Items.LAPIS_LAZULI, Items.QUARTZ, Items.AMETHYST_SHARD, Items.REDSTONE));
		add("Fuel", tags("coals"));
		add("Ores", tags("ores"));
		add("Armor", tags("head_armor", "chest_armor", "leg_armor", "foot_armor").or(items(Items.TURTLE_HELMET, Items.WOLF_ARMOR,
			Items.LEATHER_HORSE_ARMOR, Items.COPPER_HORSE_ARMOR, Items.IRON_HORSE_ARMOR, Items.GOLDEN_HORSE_ARMOR, Items.DIAMOND_HORSE_ARMOR, Items.NETHERITE_HORSE_ARMOR)));
		add("Tools", tags("pickaxes", "axes", "shovels", "hoes").or(items(Items.SHEARS, Items.FISHING_ROD, Items.FLINT_AND_STEEL, Items.BRUSH)));
		add("Weapons", tags("swords", "spears").or(items(Items.BOW, Items.CROSSBOW, Items.TRIDENT, Items.MACE)));
		add("Upgrade templates", s -> path(s).endsWith("_smithing_template"));
		add("Pottery sherds", tags("decorated_pot_sherds"));
		add("Wool", tags("wool"));
		add("Carpets", tags("wool_carpets"));
		add("Dyes", tags("dyes"));
		add("Concrete", tags("concrete"));
		add("Concrete powder", tags("concrete_powders"));
		add("Terracotta", tags("terracotta"));
		add("Glazed terracotta", tags("glazed_terracotta"));
		add("Flowers", tags("flowers"));
		add("Seeds", items(Items.WHEAT_SEEDS, Items.BEETROOT_SEEDS, Items.MELON_SEEDS, Items.PUMPKIN_SEEDS, Items.TORCHFLOWER_SEEDS, Items.PITCHER_POD));
		add("Music discs", s -> path(s).startsWith("music_disc_"));
		add("Stairs", tags("stairs"));
		add("Slabs", tags("slabs"));
		add("Walls", tags("walls"));
		add("Glass", s -> path(s).equals("glass") || path(s).endsWith("_glass")); // not spyglass
		add("Glass panes", s -> path(s).equals("glass_pane") || path(s).endsWith("_glass_pane"));
		add("Stone", tags("stone_crafting_materials").or(items(Items.STONE, Items.COBBLESTONE, Items.MOSSY_COBBLESTONE, Items.SMOOTH_STONE,
			Items.GRANITE, Items.DIORITE, Items.ANDESITE, Items.POLISHED_GRANITE, Items.POLISHED_DIORITE, Items.POLISHED_ANDESITE,
			Items.DEEPSLATE, Items.COBBLED_DEEPSLATE, Items.POLISHED_DEEPSLATE, Items.TUFF, Items.POLISHED_TUFF, Items.CALCITE,
			Items.BLACKSTONE, Items.POLISHED_BLACKSTONE, Items.BASALT, Items.SMOOTH_BASALT, Items.POLISHED_BASALT)));
		add("Stone bricks", tags("stone_bricks"));
	}

	/** True when {@code a} and {@code b} share a group. Items in no group are never similar (callers use the exact rule). */
	public static boolean similar(ItemStack a, ItemStack b) {
		return (mask(a.getItem()) & mask(b.getItem())) != 0;
	}

	/** The first group of {@code item} (its index in {@code ALL}) as a sort key, 64 when it is in none: items with one key are "related". */
	public static int firstGroup(Item item) {
		long m = mask(item);
		return m == 0 ? 64 : Long.numberOfTrailingZeros(m);
	}

	/** Per item: bit i set when the item is in group {@code ALL[i]} (at most 64 groups); cleared when tags reload. */
	private static final java.util.Map<Item, Long> MASKS = new java.util.concurrent.ConcurrentHashMap<>();

	static {
		net.fabricmc.fabric.api.event.lifecycle.v1.CommonLifecycleEvents.TAGS_LOADED.register((registries, client) -> MASKS.clear());
	}

	/** The groups of {@code item} as a bit mask (cached): two items are similar when their masks share a bit. */
	static long mask(Item item) {
		return MASKS.computeIfAbsent(item, it -> {
			ItemStack s = it.getDefaultInstance();
			long m = 0;
			for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).test().test(s)) m |= 1L << i;
			return m;
		});
	}
}

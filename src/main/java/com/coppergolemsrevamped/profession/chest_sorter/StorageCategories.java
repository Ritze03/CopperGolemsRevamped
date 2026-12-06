package com.coppergolemsrevamped.profession.chest_sorter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The storage hall's category table (superdoc/features/storage-plan.md): 13 categories, each with a dye colour and
 * sub-categories that carry a default weight (how much is typically stored). Data-like: a fixed list, no config.
 * {@link #classify} gives an item its (category, sub-category): the first sub-category in table order whose predicate
 * matches, else the last one, Overflow. Predicates are registry-path regexes, vanilla {@code minecraft:} item tags and
 * short id lists; shapes (stairs, slabs, fences, doors...) are part of their material's sub-category.
 */
public final class StorageCategories {
	private StorageCategories() {}

	/** A sub-category: display name, default weight (how much is typically stored), and the matching rule. */
	public record Sub(String name, int weight, Predicate<ItemStack> test) {}

	public record Category(String name, DyeColor color, List<Sub> subs) {}

	/** An item's place: indexes into {@link #ALL} and that category's subs. */
	public record Slot(int cat, int sub) {}

	/** The table (unmodifiable after class init). */
	public static final List<Category> ALL;
	private static final List<Category> BUILD = new ArrayList<>();
	/** Index of the Overflow category (the last one; its one sub-category takes whatever no rule matches). */
	public static final int OVERFLOW;
	/** Number of sub-categories over all categories; {@link #flat} indexes them. */
	public static final int FLAT_COUNT;
	private static final int[] OFFSET;
	/** The Ores sub-category, tested before the table so ores never land in a stone or metal sub by their name. */
	private static final Slot ORES;

	/**
	 * Importance order, most important first: the order the planner packs the categories (nearest the input first) and
	 * the menus list them. Why: user, "adjust the default order of groups, most important to least". Category ids (indexes
	 * into {@link #ALL}) are what is saved (plan codes, painted chests, multipliers, highlight filter), so they stay in
	 * the original table order and only this list is the display/plan order; reordering {@link #ALL} would remap saves.
	 * Overflow is always last.
	 */
	private static final String[] ORDER_NAMES = {"Ores & metals", "Food", "Tools & weapons", "Stone", "Wood", "Earth", "Redstone",
		"Mob drops", "Armor & smithing", "Plants", "Colour", "Brewing & magic", "Overflow"};
	/** Category ids in importance order ({@code ORDER[rank] = id}). */
	public static final int[] ORDER;
	/** Importance rank per category id ({@code RANK[id]}), the inverse of {@link #ORDER}. */
	private static final int[] RANK;

	private static String path(ItemStack s) {
		return BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
	}

	/** Registry path matches the whole regex. */
	private static Predicate<ItemStack> rx(String regex) {
		Pattern p = Pattern.compile(regex);
		return s -> p.matcher(path(s)).matches();
	}

	private static Predicate<ItemStack> tag(String... names) {
		List<TagKey<Item>> keys = new ArrayList<>();
		for (String n : names) keys.add(TagKey.create(Registries.ITEM, Identifier.withDefaultNamespace(n)));
		return s -> {
			for (TagKey<Item> k : keys) if (s.is(k)) return true;
			return false;
		};
	}

	private static Predicate<ItemStack> ids(String... paths) {
		Set<String> set = Set.of(paths);
		return s -> set.contains(path(s));
	}

	private static Sub sub(String name, int weight, Predicate<ItemStack> test) {
		return new Sub(name, weight, test);
	}

	private static Sub sub(String name, Predicate<ItemStack> test) {
		return new Sub(name, 1, test);
	}

	private static void cat(String name, DyeColor color, Sub... subs) {
		BUILD.add(new Category(name, color, List.of(subs)));
	}

	private static final String SHAPES = "(_(stairs|slab|wall|button|pressure_plate))?";

	/** One wood type: logs, planks and every wooden shape (also the stripped forms, boats, signs, shelves). */
	private static Predicate<ItemStack> wood(String w, String extra) {
		return rx("(stripped_)?" + w + "_(log|wood|stem|hyphae|block|planks|stairs|slab|fence|fence_gate|door|trapdoor|sign|hanging_sign|button|pressure_plate|boat|chest_boat|raft|chest_raft|shelf|mosaic|mosaic_stairs|mosaic_slab"
			+ extra + ")");
	}

	static {
		cat("Stone", DyeColor.LIGHT_GRAY,
			sub("Stone", 4, rx("stone" + SHAPES)),
			sub("Cobblestone", 5, rx("cobblestone" + SHAPES)),
			sub("Mossy cobblestone", rx("mossy_cobblestone" + SHAPES)),
			sub("Smooth stone", rx("smooth_stone(_slab)?")),
			sub("Stone bricks", 2, rx("(cracked_|chiseled_|mossy_)?stone_brick(s|_stairs|_slab|_wall)?")),
			sub("Granite", 3, rx("(polished_)?granite" + SHAPES)),
			sub("Diorite", 3, rx("(polished_)?diorite" + SHAPES)),
			sub("Andesite", 3, rx("(polished_)?andesite" + SHAPES)),
			sub("Deepslate", 3, rx("(polished_|chiseled_)?deepslate" + SHAPES + "|reinforced_deepslate")),
			sub("Cobbled deepslate", 5, rx("cobbled_deepslate" + SHAPES)),
			sub("Deepslate bricks & tiles", rx("(cracked_)?deepslate_(brick|tile)s?" + SHAPES)),
			sub("Tuff", 2, rx("(polished_|chiseled_)?tuff(_bricks?)?" + SHAPES + "|chiseled_tuff_bricks")),
			sub("Calcite", ids("calcite")),
			sub("Blackstone", 2, rx("(gilded_)?blackstone" + SHAPES + "|(chiseled_|cracked_)?polished_blackstone(_bricks?)?" + SHAPES)),
			sub("Basalt", rx("(smooth_|polished_)?basalt")),
			sub("Bricks", rx("brick|bricks|brick" + SHAPES)),
			sub("Mud bricks", rx("mud_brick(s|_stairs|_slab|_wall)?")),
			// "cut_standstone_slab" is sic: Mojang's own registry spelling of the cut sandstone slab
			sub("Sandstone", 2, rx("(cut_|chiseled_|smooth_)?sandstone" + SHAPES + "|cut_standstone_slab")),
			sub("Red sandstone", rx("(cut_|chiseled_|smooth_)?red_sandstone" + SHAPES)),
			sub("Prismarine", rx("(dark_)?prismarine(_bricks?)?" + SHAPES + "|prismarine_(shard|crystals)")),
			sub("Nether bricks", rx("(red_|cracked_|chiseled_)?nether_brick(s)?(_stairs|_slab|_wall|_fence)?")),
			sub("Quartz", rx("smooth_quartz(_stairs|_slab)?|chiseled_quartz_block|quartz_(block|bricks|pillar|stairs|slab)")),
			sub("Purpur", rx("purpur_(block|pillar|stairs|slab)")),
			sub("End stone bricks", rx("end_stone_brick(s|_stairs|_slab|_wall)")),
			sub("Resin bricks", rx("(chiseled_)?resin_brick(s|_stairs|_slab|_wall)?|resin_block")),
			sub("Sulfur & cinnabar", rx("(polished_|chiseled_)?(sulfur|cinnabar)(_bricks?)?" + SHAPES + "|potent_sulfur|chiseled_(sulfur|cinnabar)")),
			sub("Dripstone", ids("dripstone_block", "pointed_dripstone")));

		cat("Wood", DyeColor.BROWN,
			sub("Oak", 4, wood("oak", "").or(ids("stick"))),
			sub("Spruce", 4, wood("spruce", "")),
			sub("Birch", 3, wood("birch", "")),
			sub("Jungle", wood("jungle", "")),
			sub("Acacia", wood("acacia", "")),
			sub("Dark oak", 2, wood("dark_oak", "")),
			sub("Mangrove", wood("mangrove", "").or(ids("mangrove_roots", "muddy_mangrove_roots"))),
			sub("Cherry", wood("cherry", "")),
			sub("Pale oak", wood("pale_oak", "")),
			sub("Poplar", wood("poplar", "")),
			sub("Bamboo", wood("bamboo", "")),
			sub("Crimson", wood("crimson", "")),
			sub("Warped", wood("warped", "")),
			sub("Ladders & scaffolding", ids("ladder", "scaffolding")));

		cat("Colour", DyeColor.MAGENTA,
			sub("Wool", 2, tag("wool")),
			sub("Carpets", tag("wool_carpets")),
			sub("Concrete", 2, tag("concrete")),
			sub("Concrete powder", tag("concrete_powders")),
			sub("Terracotta", 2, tag("terracotta")),
			sub("Glazed terracotta", tag("glazed_terracotta")),
			sub("Glass", 2, rx("glass|.*_glass")),
			sub("Glass panes", rx("glass_pane|.*_glass_pane")),
			sub("Dyes", tag("dyes")),
			sub("Candles", tag("candles")),
			sub("Beds", tag("beds").or(rx(".*_bed"))),
			sub("Banners", tag("banners").or(rx(".*banner_pattern"))),
			sub("Cushions", rx("cushion|.*_cushion")));

		cat("Earth", DyeColor.GRAY,
			sub("Dirt & grass", 5, ids("dirt", "coarse_dirt", "rooted_dirt", "dirt_path", "grass_block", "podzol", "mycelium", "farmland").or(tag("dirt", "grass_blocks"))),
			sub("Sand", 3, tag("sand").or(ids("suspicious_sand"))),
			sub("Gravel", 3, ids("gravel", "suspicious_gravel")),
			sub("Clay & mud", ids("clay", "clay_ball", "mud", "packed_mud")),
			sub("Snow & ice", ids("snow", "snow_block", "snowball", "ice", "packed_ice", "blue_ice")),
			sub("Nether ground", 3, ids("netherrack", "soul_sand", "soul_soil", "crimson_nylium", "warped_nylium", "magma_block")),
			sub("End stone", ids("end_stone")),
			sub("Obsidian", ids("obsidian", "crying_obsidian")),
			sub("Sculk", ids("sculk", "sculk_vein", "sculk_catalyst", "sculk_shrieker")));

		cat("Plants", DyeColor.GREEN,
			sub("Saplings", tag("saplings").or(ids("azalea", "flowering_azalea", "mangrove_propagule"))),
			sub("Leaves", tag("leaves")),
			sub("Flowers", tag("flowers").or(ids("sunflower", "lilac", "rose_bush", "peony", "pink_petals", "wildflowers", "cactus_flower"))),
			sub("Seeds", 2, ids("wheat_seeds", "beetroot_seeds", "melon_seeds", "pumpkin_seeds", "torchflower_seeds", "pitcher_pod")),
			sub("Crops", 2, ids("wheat", "hay_block", "pumpkin", "carved_pumpkin", "melon", "cocoa_beans", "nether_wart_block", "warped_wart_block")),
			sub("Mushrooms", rx("(red|brown)_mushroom(_block)?|mushroom_stem|shelf_mushroom|(crimson|warped)_fungus")),
			sub("Vines & moss", rx(".*vines?|.*moss.*|glow_lichen|hanging_roots|spore_blossom|(flowering_)?azalea|.*dripleaf|short_grass|tall_grass|fern|large_fern|dead_bush|bush|red_shrub|firefly_bush|leaf_litter|.*dry_grass|nether_sprouts|(crimson|warped)_roots")),
			sub("Water plants", rx("kelp|seagrass|sea_pickle|lily_pad|dried_kelp_block|.*coral.*|frogspawn|sponge|wet_sponge")),
			sub("Cactus, cane & bamboo", ids("cactus", "sugar_cane", "bamboo")));

		cat("Ores & metals", DyeColor.YELLOW,
			sub("Ores", tag("ores")),
			sub("Raw metals", 2, rx("raw_(iron|gold|copper)(_block)?")),
			sub("Ingots", 3, ids("iron_ingot", "gold_ingot", "copper_ingot", "netherite_ingot", "netherite_scrap", "ancient_debris")),
			sub("Nuggets", tag("metal_nuggets").or(rx(".*_nugget"))),
			sub("Gems & minerals", 2, ids("diamond", "emerald", "lapis_lazuli", "quartz", "amethyst_shard", "echo_shard", "amethyst_cluster",
				"small_amethyst_bud", "medium_amethyst_bud", "large_amethyst_bud", "budding_amethyst")),
			sub("Fuel", 2, tag("coals").or(ids("coal_block"))),
			sub("Storage blocks", rx("(iron|gold|diamond|emerald|lapis|netherite|amethyst)_block")),
			sub("Metal building", rx("iron_bars|copper_bars|(waxed_)?((exposed|weathered|oxidized)_)?copper_bars|iron_chain|(waxed_)?((exposed|weathered|oxidized)_)?copper_chain|chain")),
			sub("Copper blocks", rx("(waxed_)?((exposed|weathered|oxidized)_)?(copper_block|cut_copper(_stairs|_slab)?|chiseled_copper|copper_grate|copper_door|copper_trapdoor)")));

		cat("Redstone", DyeColor.RED,
			sub("Dust & components", 2, ids("redstone", "redstone_block", "repeater", "comparator", "redstone_torch", "observer", "target", "lever",
				"tripwire_hook", "daylight_detector", "sculk_sensor", "calibrated_sculk_sensor", "lightning_rod", "note_block").or(tag("lightning_rods"))),
			sub("Pistons & mechanisms", ids("piston", "sticky_piston", "slime_block", "dispenser", "crafter", "iron_door", "iron_trapdoor",
				"light_weighted_pressure_plate", "heavy_weighted_pressure_plate")),
			sub("Hoppers & droppers", ids("hopper", "dropper", "chest", "trapped_chest", "barrel", "ender_chest").or(tag("shulker_boxes")).or(rx("(waxed_)?((exposed|weathered|oxidized)_)?copper_chest"))),
			sub("Rails & minecarts", tag("rails").or(rx(".*minecart"))),
			sub("Lamps & lights", rx("redstone_lamp|.*lantern|.*torch|glowstone|sea_lantern|shroomlight|jack_o_lantern|end_rod|.*campfire|.*froglight|light|(waxed_)?((exposed|weathered|oxidized)_)?copper_bulb")));

		cat("Tools & weapons", DyeColor.LIGHT_BLUE,
			sub("Tools", 2, tag("pickaxes", "axes", "shovels", "hoes")),
			sub("Weapons", tag("swords", "spears").or(ids("bow", "crossbow", "trident", "mace", "shield"))),
			sub("Arrows & ammo", ids("arrow", "spectral_arrow", "tipped_arrow", "wind_charge", "fire_charge", "firework_rocket", "firework_star", "flint")),
			sub("Utility", ids("shears", "fishing_rod", "flint_and_steel", "brush", "compass", "recovery_compass", "clock", "spyglass", "lead", "name_tag",
				"carrot_on_a_stick", "warped_fungus_on_a_stick", "map", "filled_map", "goat_horn").or(rx(".*bucket|.*bundle|.*_map"))),
			sub("Workstations", ids("crafting_table", "furnace", "blast_furnace", "smoker", "loom", "stonecutter", "composter", "smithing_table", "fletching_table", "cartography_table", "lodestone")));

		cat("Armor & smithing", DyeColor.BLUE,
			sub("Armor", 2, tag("head_armor", "chest_armor", "leg_armor", "foot_armor").or(ids("turtle_helmet", "elytra"))),
			sub("Animal armor", rx("wolf_armor|.*_horse_armor|.*nautilus_armor|saddle|.*harness")),
			sub("Templates", rx(".*_smithing_template")),
			sub("Trim materials", tag("trim_materials")));

		cat("Food", DyeColor.ORANGE,
			sub("Meat & fish", 2, ids("beef", "cooked_beef", "porkchop", "cooked_porkchop", "mutton", "cooked_mutton", "chicken", "cooked_chicken",
				"rabbit", "cooked_rabbit", "cod", "cooked_cod", "salmon", "cooked_salmon", "tropical_fish", "pufferfish")),
			sub("Crop food", 2, ids("apple", "carrot", "potato", "poisonous_potato", "beetroot", "melon_slice", "sweet_berries", "glow_berries",
				"chorus_fruit", "popped_chorus_fruit", "dried_kelp")),
			sub("Baked & sweets", ids("bread", "cookie", "cake", "pumpkin_pie", "baked_potato", "sugar")),
			sub("Golden & special", ids("golden_apple", "enchanted_golden_apple", "golden_carrot", "glistering_melon_slice")),
			sub("Soups & stews", ids("mushroom_stew", "rabbit_stew", "beetroot_soup", "suspicious_stew", "bowl")),
			sub("Honey", ids("honeycomb", "honey_bottle", "honeycomb_block", "honey_block")));

		cat("Mob drops", DyeColor.LIME,
			sub("Rotten flesh", 2, ids("rotten_flesh")),
			sub("String & webs", 2, ids("string", "cobweb", "spider_eye")),
			sub("Bones", 2, ids("bone", "bone_meal", "bone_block")),
			sub("Gunpowder", 2, ids("gunpowder", "tnt")),
			sub("Slime & magma", ids("slime_ball", "magma_cream")),
			sub("Pearls & eyes", ids("ender_pearl", "ender_eye")),
			sub("Leather & feathers", ids("leather", "feather", "rabbit_hide", "turtle_scute", "armadillo_scute", "scute", "egg", "blue_egg", "brown_egg", "ink_sac", "glow_ink_sac")),
			sub("Rare drops", ids("nether_star", "dragon_egg", "totem_of_undying", "shulker_shell", "heart_of_the_sea", "nautilus_shell", "trial_key",
				"ominous_trial_key", "ominous_bottle", "breeze_rod", "blaze_rod", "ghast_tear", "phantom_membrane", "resin_clump", "turtle_egg", "sniffer_egg", "disc_fragment_5").or(tag("skulls"))));

		cat("Brewing & magic", DyeColor.PURPLE,
			sub("Potions", ids("potion", "splash_potion", "lingering_potion", "glass_bottle", "dragon_breath")),
			sub("Brewing ingredients", ids("nether_wart", "blaze_powder", "glowstone_dust", "fermented_spider_eye", "rabbit_foot", "brewing_stand", "cauldron")),
			sub("Enchanting & books", 2, ids("book", "enchanted_book", "writable_book", "written_book", "knowledge_book", "paper", "enchanting_table",
				"bookshelf", "chiseled_bookshelf", "lectern", "anvil", "chipped_anvil", "damaged_anvil", "grindstone")),
			sub("Experience", ids("experience_bottle")));

		cat("Overflow", DyeColor.WHITE, sub("Overflow", s -> true));

		ALL = java.util.Collections.unmodifiableList(BUILD);
		OVERFLOW = ALL.size() - 1;
		OFFSET = new int[ALL.size() + 1];
		for (int i = 0; i < ALL.size(); i++) OFFSET[i + 1] = OFFSET[i] + ALL.get(i).subs().size();
		FLAT_COUNT = OFFSET[ALL.size()];
		int oc = 0;
		for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).name().equals("Ores & metals")) oc = i;
		ORES = new Slot(oc, 0);
		ORDER = new int[ALL.size()];
		RANK = new int[ALL.size()];
		for (int r = 0; r < ORDER_NAMES.length; r++) {
			for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).name().equals(ORDER_NAMES[r])) ORDER[r] = i;
			RANK[ORDER[r]] = r;
		}
	}

	public static int rank(int cat) {
		return RANK[cat];
	}

	/** Position of (cat, sub) in a flat array over all sub-categories (table order). */
	public static int flat(int cat, int sub) {
		return OFFSET[cat] + sub;
	}

	public static int flat(Slot s) {
		return flat(s.cat(), s.sub());
	}

	public static Slot fromFlat(int flat) {
		for (int c = ALL.size() - 1; c >= 0; c--) if (flat >= OFFSET[c]) return new Slot(c, flat - OFFSET[c]);
		throw new IllegalArgumentException("flat " + flat);
	}

	/** A fingerprint of the table's names, stored with a saved plan: a changed table invalidates the old codes. */
	public static int signature() {
		StringBuilder sb = new StringBuilder();
		for (Category c : ALL) {
			sb.append(c.name()).append(':');
			for (Sub u : c.subs()) sb.append(u.name()).append(',');
			sb.append(';');
		}
		return sb.toString().hashCode();
	}

	/** Overflow's one slot. */
	public static Slot overflow() {
		return new Slot(OVERFLOW, 0);
	}

	public static String catName(int cat) {
		return ALL.get(cat).name();
	}

	public static String subName(int cat, int sub) {
		return ALL.get(cat).subs().get(sub).name();
	}

	public static DyeColor color(int cat) {
		return ALL.get(cat).color();
	}

	/** Registry-path and tag rules only (no family fallback); ores first, then table order. */
	static Slot classifyDirect(ItemStack stack) {
		if (stack.isEmpty()) return overflow();
		if (ALL.get(ORES.cat()).subs().get(ORES.sub()).test().test(stack)) return ORES;
		for (int c = 0; c < OVERFLOW; c++) {
			List<Sub> subs = ALL.get(c).subs();
			for (int j = 0; j < subs.size(); j++) if (subs.get(j).test().test(stack)) return new Slot(c, j);
		}
		return overflow();
	}

	private static volatile Map<Item, Item> familyBase;

	/** Variant block item to its {@code BlockFamily} base item (planks for oak stairs); empty if the family API is unusable. */
	private static Map<Item, Item> familyBase() {
		Map<Item, Item> m = familyBase;
		if (m != null) return m;
		m = new HashMap<>();
		try {
			final Map<Item, Item> out = m;
			net.minecraft.data.BlockFamilies.getAllFamilies().forEach(f -> {
				Item base = f.getBaseBlock().asItem();
				for (net.minecraft.world.level.block.Block b : f.getVariants().values()) out.put(b.asItem(), base);
			});
		} catch (Throwable t) { // the data-generator package is missing or changed: the registry-path rules stand alone
			m.clear();
		}
		return familyBase = m;
	}

	/**
	 * The item's (category, sub-category). Items no rule matches but that are a variant of a vanilla block family
	 * ({@code BlockFamilies}) take their family base's slot; everything else is Overflow.
	 */
	public static Slot classify(ItemStack stack) {
		if (stack.isEmpty()) return overflow();
		return CACHE.computeIfAbsent(stack.getItem(), i -> classifyUncached(stack));
	}

	/** Per item (the slot depends on the item only); cleared when tags reload, since the rules read tags. */
	private static final Map<Item, Slot> CACHE = new java.util.concurrent.ConcurrentHashMap<>();

	static {
		net.fabricmc.fabric.api.event.lifecycle.v1.CommonLifecycleEvents.TAGS_LOADED.register((registries, client) -> CACHE.clear());
	}

	private static Slot classifyUncached(ItemStack stack) {
		Slot s = classifyDirect(stack);
		if (s.cat() != OVERFLOW || stack.isEmpty()) return s;
		Item base = familyBase().get(stack.getItem());
		if (base == null || base == stack.getItem()) return s;
		return classifyDirect(base.getDefaultInstance());
	}
}

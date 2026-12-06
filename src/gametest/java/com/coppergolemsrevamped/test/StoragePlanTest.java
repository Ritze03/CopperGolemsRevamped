package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.core.StoragePlanData.FillOrder;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic.Dest;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.ItemAssign;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Block;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Chest;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlanner;
import com.coppergolemsrevamped.profession.chest_sorter.WalkWatch;
import com.coppergolemsrevamped.profession.cleaner.CleanerLogic;
import com.mojang.serialization.DataResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;

/** The storage plan (superdoc/features/storage-plan.md): categories, blocks, plan algorithm, growth/shrink, placement, codec. Mostly pure. */
public class StoragePlanTest {
	private static final BlockPos NEAR = new BlockPos(-3, 64, 0);

	// -- categories -------------------------------------------------------------------------------------------------

	private static void slot(GameTestHelper helper, Item item, String cat, String sub) {
		StorageCategories.Slot s = StorageCategories.classify(new ItemStack(item));
		helper.assertTrue(StorageCategories.catName(s.cat()).equals(cat) && StorageCategories.subName(s.cat(), s.sub()).equals(sub),
			item + " is " + StorageCategories.catName(s.cat()) + "/" + StorageCategories.subName(s.cat(), s.sub()) + ", wanted " + cat + "/" + sub);
	}

	@GameTest
	public void classifyTable(GameTestHelper helper) {
		helper.assertTrue(StorageCategories.ALL.size() == 13 && StorageCategories.catName(StorageCategories.OVERFLOW).equals("Overflow"), "13 categories, Overflow last");
		slot(helper, Items.COBBLESTONE, "Stone", "Cobblestone");
		slot(helper, Items.STONE, "Stone", "Stone");
		slot(helper, Items.POLISHED_GRANITE_STAIRS, "Stone", "Granite");
		slot(helper, Items.STONE_BRICK_WALL, "Stone", "Stone bricks");
		slot(helper, Items.COBBLED_DEEPSLATE, "Stone", "Cobbled deepslate");
		slot(helper, Items.DEEPSLATE_BRICK_WALL, "Stone", "Deepslate bricks & tiles");
		slot(helper, Items.BRICK_STAIRS, "Stone", "Bricks");
		slot(helper, Items.QUARTZ_STAIRS, "Stone", "Quartz");
		slot(helper, Items.OAK_STAIRS, "Wood", "Oak");
		slot(helper, Items.OAK_PLANKS, "Wood", "Oak");
		slot(helper, Items.DARK_OAK_FENCE, "Wood", "Dark oak");
		slot(helper, Items.BIRCH_BOAT, "Wood", "Birch");
		slot(helper, Items.CARPET.red(), "Colour", "Carpets");
		slot(helper, Items.STAINED_GLASS.red(), "Colour", "Glass");
		slot(helper, Items.DYE.red(), "Colour", "Dyes");
		slot(helper, Items.DIRT, "Earth", "Dirt & grass");
		slot(helper, Items.SAND, "Earth", "Sand");
		slot(helper, Items.OAK_SAPLING, "Plants", "Saplings");
		slot(helper, Items.MANGROVE_PROPAGULE, "Plants", "Saplings");
		slot(helper, Items.CHERRY_LEAVES, "Plants", "Leaves");
		slot(helper, Items.WHEAT_SEEDS, "Plants", "Seeds");
		slot(helper, Items.IRON_INGOT, "Ores & metals", "Ingots");
		slot(helper, Items.ANCIENT_DEBRIS, "Ores & metals", "Ingots");
		slot(helper, Items.DEEPSLATE_IRON_ORE, "Ores & metals", "Ores");
		slot(helper, Items.NETHER_QUARTZ_ORE, "Ores & metals", "Ores");
		slot(helper, Items.RAW_IRON, "Ores & metals", "Raw metals");
		slot(helper, Items.QUARTZ, "Ores & metals", "Gems & minerals");
		slot(helper, net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("cut_copper_stairs")), "Ores & metals", "Copper blocks");
		slot(helper, Items.REDSTONE, "Redstone", "Dust & components");
		slot(helper, Items.HOPPER, "Redstone", "Hoppers & droppers");
		slot(helper, Items.DIAMOND_SWORD, "Tools & weapons", "Weapons");
		slot(helper, Items.DIAMOND_PICKAXE, "Tools & weapons", "Tools");
		slot(helper, Items.DIAMOND_HELMET, "Armor & smithing", "Armor");
		slot(helper, Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE, "Armor & smithing", "Templates");
		slot(helper, Items.BREAD, "Food", "Baked & sweets");
		slot(helper, Items.BEEF, "Food", "Meat & fish");
		slot(helper, Items.ROTTEN_FLESH, "Mob drops", "Rotten flesh");
		slot(helper, Items.ENCHANTED_BOOK, "Brewing & magic", "Enchanting & books");
		slot(helper, Items.POTION, "Brewing & magic", "Potions");
		slot(helper, Items.DEBUG_STICK, "Overflow", "Overflow");
		slot(helper, Items.BEDROCK, "Overflow", "Overflow");
		helper.assertTrue(StorageCategories.classify(ItemStack.EMPTY).cat() == StorageCategories.OVERFLOW, "empty stack");
		helper.succeed();
	}

	// -- blocks -----------------------------------------------------------------------------------------------------

	/** {@code n} blocks of 6 wide x 3 high x 1 deep, one aisle between them (block k at z = 2k), far from the world origin. */
	private static List<Chest> hall(int n) {
		List<Chest> out = new ArrayList<>();
		for (int b = 0; b < n; b++) for (int y = 0; y < 3; y++) for (int x = 0; x < 6; x++) out.add(new Chest(new BlockPos(100 + x, 64 + y, 100 + 2 * b), null));
		return out;
	}

	@GameTest
	public void blocksSplitByAnAisleAndFindTheNearestFirst(GameTestHelper helper) {
		List<Chest> chests = hall(3);
		List<Block> blocks = StorageBlocks.detect(chests, FillOrder.ROWS, StoragePlanData.Direction.SOUTH); // block 3 is at the south (high z) end
		helper.assertTrue(blocks.size() == 3, "blocks " + blocks.size());
		helper.assertTrue(blocks.get(0).chests().get(0).getZ() == 104 && blocks.get(2).chests().get(0).getZ() == 100, "nearest block first");
		for (Block b : blocks) helper.assertTrue(b.chests().size() == 18 && b.w() == 6 && b.h() == 3 && b.d() == 1, "block size " + b.w() + "x" + b.h() + "x" + b.d());
		helper.succeed();
	}

	@GameTest
	public void blocksJoinNeighboursAndCountDoubleChestsOnce(GameTestHelper helper) {
		BlockPos a = new BlockPos(0, 64, 0);
		List<Chest> chests = List.of(
			new Chest(a, a.east()), // a double chest
			new Chest(a.east().above(), null), // touches the double chest's second half from above
			new Chest(a.east(2).north(), null), // diagonal only: its own block
			new Chest(a.east(1).south(2), null)); // an aisle away: its own block
		List<Block> blocks = StorageBlocks.detect(chests, FillOrder.ROWS, StoragePlanData.Direction.WEST);
		helper.assertTrue(blocks.size() == 3, "blocks " + blocks.size());
		helper.assertTrue(blocks.get(0).chests().size() == 2 && blocks.get(0).w() == 2 && blocks.get(0).h() == 2, "first block: " + blocks.get(0));
		int total = 0;
		for (Block b : blocks) total += b.chests().size();
		helper.assertTrue(total == 4, "the double chest is listed once, total " + total);
		helper.succeed();
	}

	private static List<Chest> small() { // 3 wide, 2 high
		List<Chest> out = new ArrayList<>();
		for (int y = 0; y < 2; y++) for (int x = 0; x < 3; x++) out.add(new Chest(new BlockPos(x, 64 + y, 0), null));
		return out;
	}

	@GameTest
	public void fillOrders(GameTestHelper helper) {
		// rows, start side west (low x): top layer first, low x first
		Block r = StorageBlocks.detect(small(), FillOrder.ROWS, StoragePlanData.Direction.WEST).get(0);
		helper.assertTrue(r.chests().get(0).equals(new BlockPos(0, 65, 0)) && r.chests().get(2).equals(new BlockPos(2, 65, 0)) && r.chests().get(3).equals(new BlockPos(0, 64, 0)), "rows " + r.chests());
		helper.assertTrue(r.unit().get(0).equals(r.unit().get(2)) && !r.unit().get(2).equals(r.unit().get(3)), "row numbers " + r.unit());
		// rows, start side east: starts at the high end
		Block rr = StorageBlocks.detect(small(), FillOrder.ROWS, StoragePlanData.Direction.EAST).get(0);
		helper.assertTrue(rr.chests().get(0).equals(new BlockPos(2, 65, 0)) && rr.chests().get(3).equals(new BlockPos(2, 64, 0)), "rows from the high end " + rr.chests());
		// columns: along the long axis first, then top down
		Block c = StorageBlocks.detect(small(), FillOrder.COLUMNS, StoragePlanData.Direction.WEST).get(0);
		helper.assertTrue(c.chests().get(0).equals(new BlockPos(0, 65, 0)) && c.chests().get(1).equals(new BlockPos(0, 64, 0)) && c.chests().get(2).equals(new BlockPos(1, 65, 0)), "columns " + c.chests());
		helper.assertTrue(c.unit().get(0).equals(c.unit().get(1)) && !c.unit().get(1).equals(c.unit().get(2)), "column numbers " + c.unit());
		helper.succeed();
	}

	/** 14 blocks of 6 x 3 double chests in a line along z (alternating 1 and 3 wide aisles) or, {@code alongZ} false, along x. */
	private static List<Chest> line(boolean alongZ) {
		List<Chest> chests = new ArrayList<>();
		int at = 100;
		for (int k = 0; k < 14; k++) {
			for (int y = 0; y < 3; y++) for (int w = 0; w < 6; w++) {
				BlockPos p = alongZ ? new BlockPos(100 + w, 64 + y, at) : new BlockPos(at, 64 + y, 100 + w);
				chests.add(new Chest(p, alongZ ? p.south() : p.east()));
			}
			at += 2 + (k % 2 == 0 ? 1 : 3);
		}
		return chests;
	}

	/** The coordinate of a block along the hall's line (z when {@code alongZ}, else x): its lowest chest. */
	private static int pos(Block b, boolean alongZ) {
		int m = Integer.MAX_VALUE;
		for (BlockPos c : b.chests()) m = Math.min(m, alongZ ? c.getZ() : c.getX());
		return m;
	}

	/**
	 * The user's wall hall (14 blocks in a line, an input mid-hall is irrelevant: detect has no input): the start side picks
	 * the end the walk starts at. North = increasing z, South = decreasing z for a hall along z; West = increasing x, East =
	 * decreasing x for a hall along x. Never a jump (restart), and the categories lie in importance order along the walk
	 * (Ores & metals first). Before, the walk started next to the input and jumped back at it.
	 */
	@GameTest
	public void everyStartSideRunsTheLineHallStraight(GameTestHelper helper) {
		for (boolean alongZ : new boolean[] {true, false}) for (StoragePlanData.Direction side : StoragePlanData.Direction.values()) for (FillOrder order : FillOrder.values()) {
			List<Chest> chests = line(alongZ);
			List<Block> blocks = StorageBlocks.detect(chests, order, side);
			helper.assertTrue(blocks.size() == 14, "14 blocks");
			boolean along = alongZ ? side == StoragePlanData.Direction.NORTH || side == StoragePlanData.Direction.SOUTH : side == StoragePlanData.Direction.WEST || side == StoragePlanData.Direction.EAST;
			boolean increasing = side == StoragePlanData.Direction.NORTH || side == StoragePlanData.Direction.WEST;
			for (int i = 0; i < 14; i++) {
				helper.assertTrue(!blocks.get(i).restart(), side + ": no jump, step " + i);
				if (i > 0 && along) helper.assertTrue(increasing ? pos(blocks.get(i), alongZ) > pos(blocks.get(i - 1), alongZ) : pos(blocks.get(i), alongZ) < pos(blocks.get(i - 1), alongZ), (alongZ ? "z " : "x ") + side + " " + order + ": straight order, step " + i);
			}
			if (!along) continue; // a side across the line: any one walk, no jump (checked above)
			float[] ones = new float[13];
			java.util.Arrays.fill(ones, 1f);
			StoragePlanner.Result r = StoragePlanner.plan(blocks, Map.of(), StoragePlanner.weights(ones, null), 0.1, true);
			List<Set<Integer>> cats = new ArrayList<>();
			for (Block b : blocks) {
				Set<Integer> set = new HashSet<>();
				for (BlockPos c : b.chests()) set.add(StoragePlanData.catOf(r.plan().get(c.asLong())));
				cats.add(set);
			}
			int last = -1; // the importance rank of the categories only ever grows along the walk
			for (Set<Integer> set : cats) {
				int top = -1;
				for (int rank = 0; rank < 13; rank++) if (set.contains(StorageCategories.ORDER[rank])) {
					helper.assertTrue(rank >= last, side + " " + order + ": categories out of importance order along the walk, " + cats);
					top = rank;
				}
				last = Math.max(last, top);
			}
			helper.assertTrue(cats.get(0).contains(StorageCategories.ORDER[0]), side + ": Ores & metals in the first block, " + cats.get(0));
		}
		helper.succeed();
	}

	/** A grid of blocks: the walk starts at the chosen edge, and a hall that is not one line may jump (restart). */
	@GameTest
	public void gridHallStartsAtTheChosenEdge(GameTestHelper helper) {
		List<Chest> grid = new ArrayList<>(); // 3 x 3 single-chest blocks, 2 apart
		for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) grid.add(new Chest(new BlockPos(2 * x, 64, 2 * z), null));
		BlockPos[] first = new BlockPos[4];
		for (StoragePlanData.Direction side : StoragePlanData.Direction.values()) first[side.ordinal()] = StorageBlocks.detect(grid, FillOrder.ROWS, side).get(0).chests().get(0);
		helper.assertTrue(first[0].equals(new BlockPos(0, 64, 0)), "north starts at min z, then min x: " + first[0]);
		helper.assertTrue(first[1].equals(new BlockPos(4, 64, 0)), "east starts at max x, then min z: " + first[1]);
		helper.assertTrue(first[2].equals(new BlockPos(0, 64, 4)), "south starts at max z, then min x: " + first[2]);
		helper.assertTrue(first[3].equals(new BlockPos(0, 64, 0)), "west starts at min x, then min z: " + first[3]);
		helper.succeed();
	}

	/** A walk that has to jump (a "T" of blocks: the walk finishes one arm, then jumps to the other) marks the jump restart. */
	@GameTest
	public void aJumpingWalkIsMarkedRestart(GameTestHelper helper) {
		List<Chest> t = new ArrayList<>();
		for (int x : new int[] {0, 2, 4, 6, 8}) t.add(new Chest(new BlockPos(x, 64, 0), null));
		int restarts = 0;
		for (Block b : StorageBlocks.detect(t, FillOrder.ROWS, StoragePlanData.Direction.WEST)) if (b.restart()) restarts++;
		helper.assertTrue(restarts == 0, "a straight row from its end never restarts: " + restarts);
		t.add(new Chest(new BlockPos(4, 64, -2), null)); // a stub north of the middle block
		int jumps = 0;
		for (Block b : StorageBlocks.detect(t, FillOrder.ROWS, StoragePlanData.Direction.NORTH)) if (b.restart()) jumps++;
		helper.assertTrue(jumps == 1, "starting at the stub the walk goes down the row one way, then jumps back once: " + jumps);
		helper.succeed();
	}

	@GameTest
	public void startSideIsSavedAndOldValuesReadNorth(GameTestHelper helper) {
		helper.assertTrue(new GolemData().storage.direction == StoragePlanData.Direction.NORTH, "default");
		GolemData d = new GolemData();
		d.storage.direction = StoragePlanData.Direction.WEST;
		helper.assertTrue(roundTrip(d).storage.direction == StoragePlanData.Direction.WEST, "round trip");
		helper.assertTrue(d.storage.copy().direction == StoragePlanData.Direction.WEST, "copy");
		CompoundTag t = new CompoundTag();
		CompoundTag st = new CompoundTag();
		st.putString("fill_order", "columns");
		t.put("storage_plan", st);
		helper.assertTrue(GolemData.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow().storage.direction == StoragePlanData.Direction.NORTH, "a save without the field reads North");
		CompoundTag bad = new CompoundTag();
		CompoundTag st2 = new CompoundTag();
		st2.putString("direction", "sideways");
		bad.put("storage_plan", st2);
		helper.assertTrue(GolemData.CODEC.parse(NbtOps.INSTANCE, bad).getOrThrow().storage.direction == StoragePlanData.Direction.NORTH, "an unknown value reads North");
		for (String old : new String[] {"normal", "reversed"}) {
			CompoundTag o = new CompoundTag();
			CompoundTag so = new CompoundTag();
			so.putString("direction", old);
			o.put("storage_plan", so);
			helper.assertTrue(GolemData.CODEC.parse(NbtOps.INSTANCE, o).getOrThrow().storage.direction == StoragePlanData.Direction.NORTH, "the old value " + old + " reads North");
		}
		helper.succeed();
	}

	// -- plan -------------------------------------------------------------------------------------------------------

	private static StoragePlanner.Result plan(List<Chest> chests, Map<Long, Integer> painted, double spare, boolean even) {
		List<Block> blocks = StorageBlocks.detect(chests, FillOrder.ROWS, StoragePlanData.Direction.NORTH);
		float[] ones = new float[13];
		java.util.Arrays.fill(ones, 1f);
		return StoragePlanner.plan(blocks, painted, StoragePlanner.weights(ones, null), spare, even);
	}

	@GameTest
	public void planGivesEverySubAChestAndKeepsTheSpare(GameTestHelper helper) {
		StoragePlanner.Result r = plan(hall(14), Map.of(), 0.1, true);
		helper.assertTrue(r.plan().size() == 252, "plan size " + r.plan().size());
		helper.assertTrue(r.unplaced().isEmpty(), "subs without a chest: " + r.unplaced());
		int[] per = new int[StorageCategories.FLAT_COUNT];
		for (int code : r.plan().values()) per[StorageCategories.flat(StoragePlanData.catOf(code), StoragePlanData.subOf(code))]++;
		for (int i = 0; i < per.length - 1; i++) helper.assertTrue(per[i] >= 1, "sub " + StorageCategories.fromFlat(i) + " has none");
		helper.assertTrue(per[per.length - 1] >= 25, "overflow (spare) has " + per[per.length - 1]);
		// heavier subs get more: cobblestone (5) vs calcite (1)
		helper.assertTrue(per[StorageCategories.flat(0, 1)] > per[StorageCategories.flat(0, 12)], "cobblestone vs calcite");
		helper.succeed();
	}

	@GameTest
	public void evenSortingLeavesNoPartialRow(GameTestHelper helper) {
		for (boolean even : new boolean[] {true, false}) {
			StoragePlanner.Result r = plan(hall(14), Map.of(), 0.1, even);
			// a row = same block (z) and same y; with even sorting all six chests of a row have one category
			Map<String, Set<Integer>> rows = new HashMap<>();
			for (Map.Entry<Long, Integer> e : r.plan().entrySet()) {
				BlockPos p = BlockPos.of(e.getKey());
				rows.computeIfAbsent(p.getZ() + "/" + p.getY(), k -> new HashSet<>()).add(StoragePlanData.catOf(e.getValue()));
			}
			int mixed = 0;
			// the row where the spare (Overflow) chests start may be shared with the last category: the spare is cut off at a chest, not a row
			for (Set<Integer> s : rows.values()) if (s.size() > 1 && !s.contains(StorageCategories.OVERFLOW)) mixed++;
			helper.assertTrue(even ? mixed == 0 : mixed > 0, "even=" + even + ": rows with several categories: " + mixed);
		}
		helper.succeed();
	}

	@GameTest
	public void paintedChestKeepsItsCategory(GameTestHelper helper) {
		List<Chest> chests = hall(14);
		BlockPos painted = new BlockPos(103, 65, 110);
		int food = 9;
		helper.assertTrue(StorageCategories.catName(food).equals("Food"), "category 9 is " + StorageCategories.catName(food));
		StoragePlanner.Result r = plan(chests, Map.of(painted.asLong(), food), 0.1, true);
		int code = r.plan().get(painted.asLong());
		helper.assertTrue(StoragePlanData.catOf(code) == food, "painted chest is category " + StoragePlanData.catOf(code));
		int n = 0;
		for (int c : r.plan().values()) if (StoragePlanData.catOf(c) == food) n++;
		helper.assertTrue(n >= 5 && r.unplaced().isEmpty(), "Food has " + n + " chests incl. the painted one, unplaced " + r.unplaced());
		helper.succeed();
	}

	/** Halls with fewer chests than sub-categories plan per category: every category a chest, Overflow keeps at least one. */
	@GameTest
	public void smallHallsGiveEveryCategoryAChestAndKeepOverflow(GameTestHelper helper) {
		for (int n : new int[] {30, 54, 100}) {
			StoragePlanner.Result r = plan(hall(6).subList(0, n), Map.of(), 0.1, true);
			helper.assertTrue(r.plan().size() == n, n + " chests planned " + r.plan().size());
			Set<Integer> cats = new HashSet<>();
			int over = 0;
			for (int code : r.plan().values()) {
				cats.add(StoragePlanData.catOf(code));
				if (StoragePlanData.catOf(code) == StorageCategories.OVERFLOW) over++;
			}
			helper.assertTrue(cats.size() == 13, n + " chests: categories with a chest " + cats.size());
			helper.assertTrue(over >= 1, n + " chests: no Overflow chest");
		}
		helper.succeed();
	}

	// -- growth and shrink (syncCore over fabricated destinations) --------------------------------------------------

	private static List<Dest> dests(GameTestHelper helper, int blocks) {
		List<Dest> out = new ArrayList<>();
		for (int b = 0; b < blocks; b++) for (int y = 0; y < 3; y++) for (int x = 0; x < 6; x++) {
			SimpleContainer c = new SimpleContainer(27);
			out.add(new Dest(helper.absolutePos(new BlockPos(1 + x, 1 + y, b * 2)), c, Set.of(), List.of(c), Set.of(), 0L));
		}
		return out;
	}

	/** Syncs twice, at 0 and after the gone debounce, so a removal takes effect at once; an unloaded area changes nothing. */
	private static void sync(GameTestHelper helper, GolemData data, List<Dest> dests, boolean loaded) {
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), dests, loaded, 0);
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), dests, loaded, StoragePlan.GONE_TICKS);
	}

	private static BlockPos input(GameTestHelper helper) {
		return helper.absolutePos(new BlockPos(0, 1, 0));
	}

	@GameTest
	public void growthLeavesNewChestsAsOverflow(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> three = dests(helper, 3);
		List<Dest> two = three.subList(0, 36);
		sync(helper, data, two, true);
		Map<Long, Integer> before = new java.util.LinkedHashMap<>(data.storage.plan);
		helper.assertTrue(before.size() == 36, "planned " + before.size());
		sync(helper, data, three, true);
		helper.assertTrue(data.storage.plan.equals(before), "growth must not re-plan");
		Dest fresh = three.get(40);
		helper.assertTrue(!data.storage.plan.containsKey(fresh.pos().asLong()), "new chest is not in the plan");
		// as Overflow: only an item no planned chest of its category can take lands there
		List<Dest> only = List.of(fresh);
		helper.assertTrue(StoragePlan.targets(only, new ItemStack(Items.DIRT), data).size() == 1, "a new chest takes overflow");
		helper.succeed();
	}

	@GameTest
	public void shrinkReplansOnlyTheAffectedCategories(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> all = dests(helper, 3);
		sync(helper, data, all, true);
		Map<Long, Integer> before = new java.util.LinkedHashMap<>(data.storage.plan);
		// remove the last block: whichever categories lived there are re-planned, the others stay as they were
		List<Dest> left = all.subList(0, 36);
		Set<Integer> affected = new HashSet<>();
		for (Dest d : all.subList(36, 54)) affected.add(StoragePlanData.catOf(before.get(d.pos().asLong())));
		sync(helper, data, left, true);
		helper.assertTrue(data.storage.plan.size() == 36, "plan size " + data.storage.plan.size());
		for (Dest d : left) {
			int was = before.get(d.pos().asLong());
			int now = data.storage.plan.get(d.pos().asLong());
			if (!affected.contains(StoragePlanData.catOf(was))) helper.assertTrue(was == now, "unaffected chest changed from " + was + " to " + now);
			else helper.assertTrue(StoragePlanData.catOf(now) == StoragePlanData.catOf(was), "category of a remaining chest changed");
		}
		helper.succeed();
	}

	@GameTest
	public void emptiedCategoryTakesOverflowChests(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> all = dests(helper, 14);
		sync(helper, data, all, true);
		int cat = StoragePlanData.catOf(data.storage.plan.get(all.get(0).pos().asLong()));
		List<Dest> left = new ArrayList<>();
		for (Dest d : all) if (StoragePlanData.catOf(data.storage.plan.get(d.pos().asLong())) != cat) left.add(d);
		sync(helper, data, left, true);
		boolean has = false;
		for (int v : data.storage.plan.values()) has |= StoragePlanData.catOf(v) == cat;
		helper.assertTrue(has, "category " + cat + " got no chest from Overflow");
		helper.succeed();
	}

	@GameTest
	public void noReplanWhileTheAreaIsPartlyUnloaded(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> all = dests(helper, 3);
		sync(helper, data, all, true);
		Map<Long, Integer> before = new java.util.LinkedHashMap<>(data.storage.plan);
		sync(helper, data, all.subList(0, 36), false);
		helper.assertTrue(data.storage.plan.equals(before), "a plan must not shrink while part of the area is unloaded");
		GolemData none = new GolemData();
		sync(helper, none, all, false);
		helper.assertTrue(!none.storage.hasPlan(), "no plan is made while part of the area is unloaded");
		AABB box = new AABB(0, 0, 0, 40, 5, 10);
		helper.assertTrue(StoragePlan.allChunksLoaded(box, (x, z) -> true) && !StoragePlan.allChunksLoaded(box, (x, z) -> !(x == 1 && z == 0)), "chunk guard");
		helper.succeed();
	}

	// -- placement --------------------------------------------------------------------------------------------------

	private static final BlockPos INPUT = new BlockPos(1, 1, 5);
	private static final BlockPos A = new BlockPos(3, 1, 1);
	private static final BlockPos B = new BlockPos(6, 1, 3);
	private static final BlockPos C = new BlockPos(4, 1, 1);

	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
		for (int x = 0; x <= 7; x++) for (int y = 1; y <= 4; y++) for (int z = 0; z <= 7; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
	}

	private static ChestBlockEntity chest(GameTestHelper helper, BlockPos pos) {
		helper.setBlock(pos, Blocks.CHEST);
		return helper.getBlockEntity(pos, ChestBlockEntity.class);
	}

	private static int count(Container c, Item item) {
		int n = 0;
		for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(item)) n += c.getItem(i).getCount();
		return n;
	}

	private static int total(Container c) {
		int n = 0;
		for (int i = 0; i < c.getContainerSize(); i++) n += c.getItem(i).getCount();
		return n;
	}

	private static void fill(Container c, Item item) {
		for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, new ItemStack(item, item.getDefaultMaxStackSize()));
	}

	/** An Auto-sort golem with a hand-made plan: {@code plan} maps test-relative chest positions to (cat, sub) codes. */
	private static CopperGolem planned(GameTestHelper helper, Map<BlockPos, Integer> plan) {
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		data.autoSort = true;
		plan.forEach((p, code) -> data.storage.plan.put(helper.absolutePos(p).asLong(), code));
		GolemData.save(golem, data);
		return golem;
	}

	private static final int COBBLE = StoragePlanData.code(0, 1);
	private static final int STONE = StoragePlanData.code(0, 0);
	private static final int DIRT = StoragePlanData.code(3, 0);
	private static final int OVER = StoragePlanData.code(StorageCategories.OVERFLOW, 0);

	/** An item goes to the chest of its sub-category; an item with no category chest goes to an Overflow chest. */
	@GameTest(maxTicks = 1200)
	public void placementGoesToTheSubCategoryChest(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		input.setItem(1, new ItemStack(Items.DIAMOND, 10));
		planned(helper, Map.of(A, COBBLE, B, STONE, C, OVER));
		helper.succeedWhen(() -> {
			helper.assertTrue(input.isEmpty(), "input still holds " + total(input));
			helper.assertTrue(count(a, Items.COBBLESTONE) == 10 && b.isEmpty(), "cobblestone: A " + total(a) + ", B " + total(b));
			helper.assertTrue(count(c, Items.DIAMOND) == 10, "diamond (no Gems chest) goes to Overflow: C " + total(c));
		});
	}

	/** The chest of the sub-category is full: the item spills into another chest of the same category. */
	@GameTest(maxTicks = 1200)
	public void placementSpillsIntoTheCategory(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		fill(a, Items.COBBLESTONE);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		planned(helper, Map.of(A, COBBLE, B, STONE, C, OVER));
		helper.succeedWhen(() -> {
			helper.assertTrue(input.isEmpty() && count(b, Items.COBBLESTONE) == 20 && c.isEmpty(), "input " + total(input) + ", B " + total(b) + ", C " + total(c));
		});
	}

	/** The whole category is full: the overflow goes to an Overflow chest. */
	@GameTest(maxTicks = 1200)
	public void placementFallsBackToOverflow(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		fill(a, Items.COBBLESTONE);
		fill(b, Items.STONE);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		planned(helper, Map.of(A, COBBLE, B, STONE, C, OVER));
		helper.succeedWhen(() -> helper.assertTrue(input.isEmpty() && count(c, Items.COBBLESTONE) == 20, "input " + total(input) + ", C " + total(c)));
	}

	/** Nothing has room: the item is never picked up. */
	@GameTest(maxTicks = 500)
	public void placementKeepsItInTheInputWhenNothingHasRoom(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity c = chest(helper, C);
		fill(a, Items.COBBLESTONE);
		fill(c, Items.DIRT);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		CopperGolem golem = planned(helper, Map.of(A, COBBLE, C, OVER));
		helper.onEachTick(() -> {
			for (ItemStack s : GolemData.get(golem).items) helper.assertTrue(s.isEmpty(), "the golem picked something up");
		});
		helper.runAfterDelay(400, () -> {
			helper.assertTrue(count(input, Items.COBBLESTONE) == 20, "input " + total(input));
			helper.succeed();
		});
	}

	/** Keep layout (taking) leaves a marker of 1 in slot 0: that slot must not lock the other new types out. */
	@GameTest(maxTicks = 1200)
	public void autoSortLayoutMarkerDoesNotBlockOtherNewTypes(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		input.setItem(1, new ItemStack(Items.DIRT, 10));
		CopperGolem golem = planned(helper, Map.of(A, COBBLE, B, DIRT));
		GolemData d = GolemData.get(golem);
		d.keepLayoutTake = true;
		GolemData.save(golem, d);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(b, Items.DIRT) == 9 && count(input, Items.COBBLESTONE) == 1 && a.isEmpty(), "B dirt " + count(b, Items.DIRT) + ", input cobble " + count(input, Items.COBBLESTONE) + ", A " + total(a));
		});
	}

	/**
	 * Group similar: oak and birch saplings share the one empty slot of a chest (25 full dirt stacks, 1 oak sapling, 1 empty
	 * slot: room for 127 oak, but birch only in the empty slot). With 100 oak and 64 birch waiting the golem must not
	 * also promise that slot to the birch: it never carries more than 127 saplings.
	 */
	@GameTest(maxTicks = 1500)
	public void groupOnSharedSlotDoesNotOvertake(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		fill(a, Items.DIRT);
		a.setItem(0, new ItemStack(Items.OAK_SAPLING, 1));
		a.setItem(1, ItemStack.EMPTY);
		input.setItem(0, new ItemStack(Items.OAK_SAPLING, 64));
		input.setItem(2, new ItemStack(Items.OAK_SAPLING, 36));
		input.setItem(1, new ItemStack(Items.BIRCH_SAPLING, 64));
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		data.groupSimilar = true;
		GolemData.save(golem, data);
		helper.onEachTick(() -> {
			int held = 0;
			for (ItemStack s : GolemData.get(golem).items) held += s.getCount();
			helper.assertTrue(held <= 127, "the golem carries " + held + " saplings, the chest has room for 127");
		});
		helper.runAfterDelay(1200, () -> {
			helper.assertTrue(count(input, Items.BIRCH_SAPLING) == 64 && count(a, Items.OAK_SAPLING) == 101, "input birch " + count(input, Items.BIRCH_SAPLING) + ", input oak " + count(input, Items.OAK_SAPLING) + ", chest oak " + count(a, Items.OAK_SAPLING) + ", chest birch " + count(a, Items.BIRCH_SAPLING) + ", carry " + GolemData.get(golem).items);
			helper.succeed();
		});
	}

	/** With 250 planned chests and a full input chest one pick-up decision takes only a few milliseconds (hot). */
	@GameTest(maxTicks = 200)
	public void takePlaceableIsFastForBigHalls(GameTestHelper helper) {
		floor(helper);
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.autoSort = true;
		List<Dest> dests = new ArrayList<>();
		Item[] items = {Items.COBBLESTONE, Items.DIRT, Items.OAK_LOG, Items.IRON_INGOT, Items.DIAMOND, Items.SAND, Items.BREAD, Items.BONE, Items.STICK};
		for (int i = 0; i < 250; i++) {
			SimpleContainer c = new SimpleContainer(27);
			c.setItem(0, new ItemStack(items[i % items.length], 1));
			BlockPos p = helper.absolutePos(new BlockPos(i % 8, 1 + i / 64, i / 8 % 8));
			dests.add(new Dest(p, c, Set.of(), List.of(c), Set.of(items[i % items.length]), 0L));
			data.storage.plan.put(p.asLong(), StoragePlanData.code(StorageCategories.classify(new ItemStack(items[i % items.length])).cat(), 0));
		}
		long best = Long.MAX_VALUE;
		for (int round = 0; round < 4; round++) {
			SimpleContainer in = new SimpleContainer(27);
			for (int i = 0; i < 27; i++) in.setItem(i, new ItemStack(items[i % items.length], 64));
			List<ItemStack> carry = ChestSorterLogic.carry(data);
			for (int i = 0; i < carry.size(); i++) carry.set(i, ItemStack.EMPTY);
			long t = System.nanoTime();
			ChestSorterLogic.takePlaceable(helper.getLevel(), golem, in, carry, dests, data);
			best = Math.min(best, System.nanoTime() - t);
		}
		helper.assertTrue(best < 20_000_000L, "takePlaceable took " + best / 1_000_000.0 + " ms");
		helper.succeed();
	}

	// -- QC round: walking, anchors, double chests, codes, debounce, guards ---------------------------------------------

	@GameTest
	public void walkWatchResetsAfterAGiveUp(GameTestHelper helper) {
		WalkWatch w = new WalkWatch();
		w.walking = WalkWatch.GIVE_UP; // as if the golem had walked 900 ticks without arriving
		helper.assertTrue(w.failed(7L, true, 1000), "gives up on the 901st tick");
		helper.assertTrue(w.walking == 0 && w.isBlocked(7L, 1000) && !w.isBlocked(7L, 1000 + WalkWatch.BLOCK_TICKS), "blocked for 1200 ticks, counter reset");
		helper.assertTrue(!w.failed(8L, true, 1001) && !w.isBlocked(8L, 1001), "the next target is not blocked at once");
		w.walking = WalkWatch.GIVE_UP;
		helper.assertTrue(!w.failed(9L, false, 1002) && w.walking == 0 && !w.isBlocked(9L, 1002), "the input chest is retried, never blocked");
		helper.succeed();
	}

	@GameTest
	public void changingTheAreaStartsAFreshPlan(GameTestHelper helper) {
		GolemData data = new GolemData();
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(0, 0, 0)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 4, 7)));
		List<Dest> hall = dests(helper, 3);
		sync(helper, data, hall, true);
		helper.assertTrue(data.storage.plan.size() == 54, "planned " + data.storage.plan.size());
		// another area assigned: the plan is rebuilt for the destinations given, not shrunk
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 4, 6)));
		List<Dest> other = new ArrayList<>(hall.subList(0, 18));
		sync(helper, data, other, true);
		Set<Long> keys = new HashSet<>();
		for (Dest d : other) keys.add(d.pos().asLong());
		helper.assertTrue(data.storage.plan.size() == 18 && data.storage.plan.keySet().equals(keys), "plan after the area changed: " + data.storage.plan.size());
		helper.succeed();
	}

	@GameTest
	public void mostChestsGoneMakesANewPlan(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> hall = dests(helper, 3);
		sync(helper, data, hall, true);
		List<Dest> few = new ArrayList<>(hall.subList(0, 20)); // 34 of 54 gone
		sync(helper, data, few, true);
		helper.assertTrue(data.storage.plan.size() == 20, "plan size " + data.storage.plan.size());
		helper.assertTrue(data.storage.fresh.isEmpty(), "a new plan has no fresh chests");
		helper.succeed();
	}

	@GameTest
	public void aChestMissingForAWhileIsNotGoneYet(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> hall = dests(helper, 3);
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), hall, true, 0);
		long key = hall.get(5).pos().asLong();
		int code = data.storage.plan.get(key);
		data.storage.painted.put(key, StoragePlanData.catOf(code));
		List<Dest> without = new ArrayList<>(hall);
		without.remove(5);
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), without, true, 10);
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), without, true, 10 + StoragePlan.GONE_TICKS - 1);
		helper.assertTrue(data.storage.plan.containsKey(key) && data.storage.painted.containsKey(key), "entry dropped before the debounce");
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), hall, true, 10 + StoragePlan.GONE_TICKS); // it came back
		helper.assertTrue(data.storage.plan.get(key) == code && data.storage.painted.containsKey(key) && data.storage.missing.isEmpty(), "entry kept when the chest returns");
		helper.succeed();
	}

	@GameTest
	public void aSubThatLostItsLastChestTakesOneFromTheLargestSub(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> hall = dests(helper, 14);
		sync(helper, data, hall, true);
		Map<Long, Integer> before = new java.util.LinkedHashMap<>(data.storage.plan);
		// a chest that is the only one of its sub in a category that also has a sub with 2+ chests
		Dest victim = null;
		for (Dest d : hall) {
			int code = before.get(d.pos().asLong());
			int cat = StoragePlanData.catOf(code);
			if (cat == StorageCategories.OVERFLOW) continue;
			Map<Integer, Integer> per = new HashMap<>();
			for (int v : before.values()) if (StoragePlanData.catOf(v) == cat) per.merge(v, 1, Integer::sum);
			int big = 0;
			for (int n : per.values()) big = Math.max(big, n);
			if (per.get(code) == 1 && big >= 2) {
				victim = d;
				break;
			}
		}
		helper.assertTrue(victim != null, "no suitable chest in the plan");
		int vcode = before.get(victim.pos().asLong());
		List<Dest> left = new ArrayList<>(hall);
		left.remove(victim);
		sync(helper, data, left, true);
		boolean has = false;
		for (int v : data.storage.plan.values()) has |= v == vcode;
		helper.assertTrue(has, "the sub lost its only chest and got none back");
		int changed = 0;
		for (Dest d : left) if (!before.get(d.pos().asLong()).equals(data.storage.plan.get(d.pos().asLong()))) changed++;
		helper.assertTrue(changed == 1, "only one chest changes sub, " + changed + " did");
		helper.succeed();
	}

	/** A single chest becoming half of a double chest (listed at another position) keeps its plan and paint entries. */
	@GameTest
	public void doubleChestKeepsItsPlanEntry(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> hall = dests(helper, 3);
		sync(helper, data, hall, true);
		Dest old = hall.get(10);
		BlockPos p = old.pos();
		BlockPos halfOfD = p.above(5); // the new listed half, next to p's old position in the data only
		SimpleContainer c = new SimpleContainer(54);
		int code = data.storage.plan.get(p.asLong());
		data.storage.painted.put(p.asLong(), StoragePlanData.catOf(code));
		// p is now the other half of a double chest listed at halfOfD: p is no longer a destination
		List<Dest> merged = new ArrayList<>(hall);
		merged.remove(old);
		merged.add(new Dest(halfOfD, c, Set.of(), List.of(c), Set.of(), 0L));
		java.util.function.Function<BlockPos, BlockPos> other = q -> q.equals(halfOfD) ? p : null;
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), merged, true, 0, other);
		helper.assertTrue(data.storage.plan.containsKey(halfOfD.asLong()) && data.storage.plan.get(halfOfD.asLong()) == code && !data.storage.plan.containsKey(p.asLong()), "plan entry moved to the new key");
		helper.assertTrue(data.storage.painted.containsKey(halfOfD.asLong()) && !data.storage.painted.containsKey(p.asLong()), "paint moved with it");
		helper.assertTrue(data.storage.fresh.isEmpty() && data.storage.plan.size() == 54, "no new Overflow chest, plan size " + data.storage.plan.size());
		// the reverse: the listed half is gone, the other half is a single chest next to the old key
		BlockPos listed = hall.get(20).pos();
		Dest listedDest = hall.get(20);
		BlockPos neighbour = listed.south(); // free cell next to it (the hall's aisle)
		SimpleContainer c2 = new SimpleContainer(27);
		int code2 = data.storage.plan.get(listed.asLong());
		List<Dest> split = new ArrayList<>(merged);
		split.remove(listedDest);
		split.add(new Dest(neighbour, c2, Set.of(), List.of(c2), Set.of(), 0L));
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), split, true, 5, q -> null);
		helper.assertTrue(data.storage.plan.containsKey(neighbour.asLong()) && data.storage.plan.get(neighbour.asLong()) == code2 && !data.storage.plan.containsKey(listed.asLong()), "the single half took the entry");
		helper.succeed();
	}

	@GameTest
	public void badCodesAndAChangedTableDoNotCrashOrRemap(GameTestHelper helper) {
		GolemData d = new GolemData();
		d.storage.plan.put(1L, StoragePlanData.code(99, 0));
		d.storage.plan.put(2L, StoragePlanData.code(0, 200));
		d.storage.plan.put(3L, COBBLE);
		d.storage.painted.put(1L, 77);
		d.storage.painted.put(3L, 0);
		StoragePlanData s = roundTrip(d).storage;
		helper.assertTrue(s.plan.size() == 1 && s.plan.get(3L) == COBBLE && s.painted.size() == 1 && s.painted.containsKey(3L), "bad entries dropped: " + s.plan + " " + s.painted);
		// a plan written for another table is ignored, settings stay
		d.storage.spare = 0.2f;
		CompoundTag t = (CompoundTag) GolemData.CODEC.encodeStart(NbtOps.INSTANCE, d).getOrThrow();
		t.getCompoundOrEmpty("storage_plan").putInt("table", StorageCategories.signature() + 1);
		GolemData e = GolemData.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow();
		helper.assertTrue(!e.storage.hasPlan() && e.storage.painted.isEmpty() && e.storage.spare == 0.2f, "table mismatch: plan " + e.storage.plan);
		helper.succeed();
	}

	@GameTest
	public void guardBoxCoversTheMarginChunk(GameTestHelper helper) {
		AABB box = new AABB(0, 0, 0, 16, 5, 10); // ends exactly at the chunk border
		helper.assertTrue(StoragePlan.allChunksLoaded(box, (x, z) -> x == 0 && z == 0), "the box itself needs chunk 0 only");
		helper.assertTrue(!StoragePlan.allChunksLoaded(StoragePlan.guardBox(box), (x, z) -> x == 0 && z == 0), "with the margin chunk 1 is needed too");
		helper.succeed();
	}

	@GameTest(maxTicks = 100)
	public void autoSortKeepsTheAreaLoadedAndFarAreasRefusePaint(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		CopperGolem golem = planned(helper, Map.of(A, COBBLE));
		helper.runAfterDelay(5, () -> {
			helper.assertTrue(com.coppergolemsrevamped.chunk.GolemChunkLoader.areaChunks(golem) >= 1, "no area chunks held");
			GolemData d = GolemData.get(golem);
			d.autoSort = false;
			GolemData.save(golem, d);
		});
		helper.runAfterDelay(40, () -> {
			helper.assertTrue(com.coppergolemsrevamped.chunk.GolemChunkLoader.areaChunks(golem) == 0, "area chunks kept with Auto sort off");
			// an area in an unloaded part of the world: nothing is planned, painted or changed
			GolemData d = GolemData.get(golem);
			BlockPos far = helper.absolutePos(new BlockPos(20000, 1, 20000));
			d.assignments.put(ChestSorterProfession.INPUT, far);
			d.assignments.put("area_a", far.offset(1, -1, 1));
			d.assignments.put("area_b", far.offset(5, -1, 3));
			GolemData.save(golem, d);
			helper.assertTrue(!StoragePlan.paint(helper.getLevel(), golem, far.offset(2, 0, 2), 3) && !StoragePlan.replan(helper.getLevel(), golem) && !StoragePlan.unpaint(helper.getLevel(), golem, far.offset(2, 0, 2)), "refused while unloaded");
			helper.succeed();
		});
	}

	@GameTest
	public void rowsOfADeepBlockAreFacesNotLayers(GameTestHelper helper) {
		List<Chest> chests = new ArrayList<>();
		for (int y = 0; y < 3; y++) for (int z = 0; z < 2; z++) for (int x = 0; x < 6; x++) chests.add(new Chest(new BlockPos(x, 64 + y, z), null));
		Block b = StorageBlocks.detect(chests, FillOrder.ROWS, StoragePlanData.Direction.NORTH).get(0);
		helper.assertTrue(b.w() == 6 && b.h() == 3 && b.d() == 2 && b.chests().size() == 36, "size " + b.w() + "x" + b.h() + "x" + b.d());
		for (int row = 0; row < 6; row++) {
			BlockPos first = b.chests().get(row * 6);
			for (int k = 0; k < 6; k++) {
				BlockPos q = b.chests().get(row * 6 + k);
				helper.assertTrue(q.getY() == first.getY() && q.getZ() == first.getZ() && q.getX() == k, "row " + row + " chest " + k + " is " + q);
				helper.assertTrue(b.unit().get(row * 6 + k).equals(b.unit().get(row * 6)), "row number of " + q);
			}
		}
		helper.assertTrue(b.chests().get(0).getY() == 66 && b.chests().get(0).getZ() == 0, "starts at the top, near face");
		helper.succeed();
	}

	/** Room is booked in slots: a free slot promised to ender pearls (stack 16) is not promised again to cobblestone. */
	@GameTest
	public void promisedRoomIsInSlotsNotItems(GameTestHelper helper) {
		floor(helper);
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.autoSort = true;
		SimpleContainer chest = new SimpleContainer(27);
		for (int i = 0; i < 26; i++) chest.setItem(i, new ItemStack(Items.DIRT, 64));
		BlockPos pos = helper.absolutePos(A);
		Dest d = new Dest(pos, chest, Set.of(), List.of(chest), Set.of(), 0L);
		data.storage.plan.put(pos.asLong(), OVER);
		SimpleContainer in = new SimpleContainer(27);
		in.setItem(0, new ItemStack(Items.ENDER_PEARL, 16));
		in.setItem(1, new ItemStack(Items.COBBLESTONE, 64));
		int moved = ChestSorterLogic.takePlaceable(helper.getLevel(), golem, in, ChestSorterLogic.carry(data), List.of(d), data);
		helper.assertTrue(moved == 16 && in.getItem(1).getCount() == 64, "moved " + moved + ", cobblestone left " + in.getItem(1).getCount());
		helper.succeed();
	}

	/** The API: status of Overflow chests, fresh flag, by-position lookup, either half of a double chest, cached view. */
	@GameTest(maxTicks = 100)
	public void apiViewPaintAndDoubleChests(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		helper.setBlock(A, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.LEFT));
		helper.setBlock(A.east(), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.RIGHT));
		ChestBlockEntity over = chest(helper, B);
		over.setItem(0, new ItemStack(Items.DIAMOND, 3));
		chest(helper, new BlockPos(6, 1, 1));
		CopperGolem golem = planned(helper, Map.of(A, COBBLE, B, OVER));
		helper.runAfterDelay(3, () -> {
			StoragePlan.View v = StoragePlan.get(helper.getLevel(), golem);
			helper.assertTrue(v == StoragePlan.get(helper.getLevel(), golem), "view is cached within a few ticks");
			StoragePlan.ChestView o = v.find(helper.absolutePos(B));
			helper.assertTrue(o != null && o.status() == StoragePlan.Status.SORTED && !o.fresh(), "Overflow chest with items: " + o);
			StoragePlan.ChestView fresh = v.find(helper.absolutePos(new BlockPos(6, 1, 1)));
			helper.assertTrue(fresh != null && fresh.fresh() && v.newChestCount() == 1, "the unplanned chest is fresh: " + fresh + " count " + v.newChestCount());
			BlockPos canon = StoragePlan.canonical(helper.getLevel(), golem, helper.absolutePos(A.east()));
			helper.assertTrue(helper.absolutePos(A).equals(canon), "either half maps to the listed one: " + canon);
			helper.assertTrue(StoragePlan.paint(helper.getLevel(), golem, helper.absolutePos(A.east()), 9), "paint by the other half");
			helper.assertTrue(GolemData.get(golem).storage.painted.containsKey(helper.absolutePos(A).asLong()), "stored under the listed half");
			helper.assertTrue(StoragePlan.unpaint(helper.getLevel(), golem, helper.absolutePos(A.east())) && GolemData.get(golem).storage.painted.isEmpty(), "unpaint by the other half");
			helper.succeed();
		});
	}

	private static Item reg(String path) {
		return net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(path));
	}

	@GameTest
	public void commonSurvivalItemsAreNotOverflow(GameTestHelper helper) {
		Item[] items = {Items.CRAFTING_TABLE, Items.FURNACE, Items.LADDER, Items.TORCH, Items.CHEST, Items.BARREL, Items.IRON_BARS, Items.DRIPSTONE_BLOCK,
			Items.POINTED_DRIPSTONE, Items.SPONGE, Items.SCULK, Items.HONEYCOMB, Items.HONEY_BOTTLE, Items.RESIN_BLOCK, Items.RESIN_CLUMP, Items.TURTLE_EGG,
			Items.BREAD, Items.COOKED_BEEF, Items.ARROW, Items.BUCKET, Items.SHEARS, Items.BOW, Items.SADDLE, Items.IRON_HORSE_ARMOR, Items.LEATHER,
			Items.FEATHER, Items.EGG, Items.COBWEB, Items.SLIME_BALL, Items.GUNPOWDER, Items.ENDER_PEARL, Items.BLAZE_ROD, Items.BOOK, Items.PAPER,
			Items.GLASS_BOTTLE, Items.EXPERIENCE_BOTTLE, Items.ANVIL, Items.ENCHANTING_TABLE, Items.BOOKSHELF, Items.REDSTONE, Items.PISTON, Items.RAIL,
			Items.HOPPER, Items.TNT, Items.SUGAR_CANE, Items.CACTUS, Items.KELP, Items.VINE, Items.LILY_PAD, Items.COAL, Items.DIAMOND, Items.CLAY_BALL,
			Items.FLINT, Items.OBSIDIAN, Items.GRAVEL, Items.MELON_SLICE, Items.CARROT, Items.SCAFFOLDING, Items.LOOM, Items.COMPOSTER, Items.LODESTONE,
			reg("copper_torch"), reg("copper_bars"), Items.IRON_CHAIN, reg("copper_lantern"), Items.COPPER_PICKAXE, reg("copper_door"), Items.HONEY_BLOCK,
			Items.DISC_FRAGMENT_5, Items.SNIFFER_EGG, Items.WHEAT, Items.STICK, Items.SMITHING_TABLE, Items.CARTOGRAPHY_TABLE, Items.FLETCHING_TABLE, Items.STONECUTTER};
		StringBuilder bad = new StringBuilder();
		for (Item it : items) if (StorageCategories.classify(new ItemStack(it)).cat() == StorageCategories.OVERFLOW) bad.append(it).append(' ');
		helper.assertTrue(bad.length() == 0, "still Overflow: " + bad);
		slot(helper, Items.DRIPSTONE_BLOCK, "Stone", "Dripstone");
		slot(helper, Items.LADDER, "Wood", "Ladders & scaffolding");
		slot(helper, Items.HONEYCOMB, "Food", "Honey");
		slot(helper, Items.HONEY_BLOCK, "Food", "Honey");
		slot(helper, reg("copper_torch"), "Redstone", "Lamps & lights");
		slot(helper, reg("copper_bars"), "Ores & metals", "Metal building");
		slot(helper, Items.CRAFTING_TABLE, "Tools & weapons", "Workstations");
		slot(helper, Items.COPPER_PICKAXE, "Tools & weapons", "Tools");
		slot(helper, reg("copper_door"), "Ores & metals", "Copper blocks");
		slot(helper, Items.SPONGE, "Plants", "Water plants");
		slot(helper, Items.SCULK, "Earth", "Sculk");
		slot(helper, Items.SCULK_SENSOR, "Redstone", "Dust & components");
		slot(helper, net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_cushion")), "Colour", "Cushions");
		helper.succeed();
	}

	// -- housekeeping -----------------------------------------------------------------------------------------------

	@GameTest
	public void seenItemsOutsideTheAreaArePruned(GameTestHelper helper) {
		floor(helper);
		chest(helper, A);
		GolemData data = new GolemData();
		data.rememberItems = true;
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		Set<net.minecraft.resources.Identifier> ids = new HashSet<>(List.of(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(Items.DIRT)));
		data.seenItems.put(helper.absolutePos(new BlockPos(0, 1, 7)).asLong(), ids);
		data.seenItems.put(helper.absolutePos(new BlockPos(5, 1, 2)).asLong(), new HashSet<>(ids));
		ChestSorterLogic.destinations(helper.getLevel(), CleanerLogic.box(data), helper.absolutePos(INPUT), data);
		helper.assertTrue(!data.seenItems.containsKey(helper.absolutePos(new BlockPos(0, 1, 7)).asLong()), "the entry outside the area is still there");
		helper.succeed();
	}

	@GameTest
	public void leavingTheSorterClearsMemoryAndPlanButKeepsSlots(GameTestHelper helper) {
		CopperGolem golem = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(2, 1, 2));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData d = GolemData.get(golem);
		d.seenItems.put(5L, new HashSet<>());
		d.storage.plan.put(7L, COBBLE);
		d.storage.painted.put(7L, 0);
		d.storage.saveSlot(1);
		GolemData.save(golem, d);
		GolemService.changeProfession(helper.getLevel(), golem, CopperGolemsRevamped.id("transporter"));
		GolemData e = GolemData.get(golem);
		helper.assertTrue(e.seenItems.isEmpty() && !e.storage.hasPlan() && e.storage.painted.isEmpty() && e.storage.slotUsed(1), "memory " + e.seenItems + ", plan " + e.storage.plan);
		helper.succeed();
	}

	// -- codec ------------------------------------------------------------------------------------------------------

	private static GolemData roundTrip(GolemData d) {
		Tag t = GolemData.CODEC.encodeStart(NbtOps.INSTANCE, d).getOrThrow();
		return GolemData.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow();
	}

	@GameTest
	public void codecRoundTripKeepsPlanPaintedSettingsAndSlots(GameTestHelper helper) {
		GolemData d = new GolemData();
		d.storage.plan.put(11L, COBBLE);
		d.storage.plan.put(12L, OVER);
		d.storage.painted.put(11L, 0);
		d.storage.fillOrder = FillOrder.COLUMNS;
		d.storage.spare = 0.2f;
		d.storage.even = false;
		d.storage.setMultiplier(2, 4f);
		d.storage.saveSlot(0);
		d.storage.plan.put(13L, STONE);
		d.storage.saveSlot(2);
		StoragePlanData s = roundTrip(d).storage;
		helper.assertTrue(s.plan.equals(d.storage.plan) && s.painted.equals(d.storage.painted), "plan " + s.plan + ", painted " + s.painted);
		helper.assertTrue(s.fillOrder == FillOrder.COLUMNS && s.spare == 0.2f && !s.even && s.multiplier(2) == 4f && s.multiplier(0) == 1f, "settings");
		helper.assertTrue(s.slotUsed(0) && !s.slotUsed(1) && s.slotUsed(2), "slots used");
		s.loadSlot(0);
		helper.assertTrue(s.plan.size() == 2 && s.painted.size() == 1, "slot 0 holds the first layout: " + s.plan);
		helper.succeed();
	}

	/** Packing runs in importance order (Ores & metals first ... Overflow last), nearest the input first. */
	@GameTest
	public void plannerPacksCategoriesInImportanceOrder(GameTestHelper helper) {
		String[] want = {"Ores & metals", "Food", "Tools & weapons", "Stone", "Wood", "Earth", "Redstone", "Mob drops", "Armor & smithing", "Plants", "Colour", "Brewing & magic", "Overflow"};
		for (int r = 0; r < want.length; r++) helper.assertTrue(StorageCategories.catName(StorageCategories.ORDER[r]).equals(want[r]), "ORDER[" + r + "] is " + StorageCategories.catName(StorageCategories.ORDER[r]));
		List<Chest> chests = new ArrayList<>();
		for (int b = 0; b < 14; b++) for (int y = 0; y < 3; y++) for (int x = 0; x < 6; x++) chests.add(new Chest(new BlockPos(100 + 7 * b + x, 64 + y, 100), null));
		BlockPos input = new BlockPos(99, 64, 97); // at the end of the hall: one walk, no jump back
		for (boolean even : new boolean[] {true, false}) {
			List<Block> blocks = StorageBlocks.detect(chests, FillOrder.ROWS, StoragePlanData.Direction.WEST);
			float[] ones = new float[13];
			java.util.Arrays.fill(ones, 1f);
			StoragePlanner.Result r = StoragePlanner.plan(blocks, Map.of(), StoragePlanner.weights(ones, null), 0.1, even);
			int[] first = new int[13];
			java.util.Arrays.fill(first, -1);
			int i = 0;
			for (int code : r.plan().values()) {
				int c = StoragePlanData.catOf(code);
				if (first[c] < 0) first[c] = i;
				i++;
			}
			for (int k = 1; k < 13; k++) {
				int a = StorageCategories.ORDER[k - 1], b = StorageCategories.ORDER[k];
				helper.assertTrue(first[a] >= 0 && first[b] >= 0 && first[a] < first[b], "even=" + even + ": " + StorageCategories.catName(a) + " (" + first[a] + ") before " + StorageCategories.catName(b) + " (" + first[b] + ")");
			}
		}
		helper.succeed();
	}

	/** Saved category ids are the original table indexes (the order list is separate), so a save from before the reorder decodes to the same categories. */
	@GameTest
	public void saveFromBeforeTheReorderKeepsItsCategories(GameTestHelper helper) {
		// fixture written with the pre-change indexes: 0 Stone, 2 Colour, 5 Ores & metals, 9 Food, 12 Overflow
		GolemData old = new GolemData();
		old.storage.plan.put(1L, 5 << 8 | 0);
		old.storage.plan.put(2L, 9 << 8 | 1);
		old.storage.plan.put(3L, 0 << 8 | 0);
		old.storage.plan.put(4L, 12 << 8 | 0);
		old.storage.painted.put(3L, 0);
		old.storage.painted.put(5L, 2);
		old.storage.setMultiplier(5, 4f);
		old.storage.setMultiplier(9, 0.5f);
		GolemData d = roundTrip(old);
		String[] names = {"Ores & metals", "Food", "Stone", "Overflow"};
		for (int k = 0; k < 4; k++) {
			int cat = StoragePlanData.catOf(d.storage.plan.get(k + 1L));
			helper.assertTrue(StorageCategories.catName(cat).equals(names[k]), "plan entry " + (k + 1) + " is " + StorageCategories.catName(cat) + ", was " + names[k]);
		}
		helper.assertTrue(StorageCategories.catName(d.storage.painted.get(3L)).equals("Stone") && StorageCategories.catName(d.storage.painted.get(5L)).equals("Colour"), "painted " + d.storage.painted);
		helper.assertTrue(d.storage.multiplier(5) == 4f && d.storage.multiplier(9) == 0.5f && d.storage.multiplier(0) == 1f, "multipliers stay with their category");
		// a pre-change highlight filter: category 9 meant Food
		CompoundTag hl = new CompoundTag();
		hl.putString("show", "categories");
		hl.putInt("category", 9);
		var hs = com.coppergolemsrevamped.highlight.HighlightSettings.CODEC.parse(NbtOps.INSTANCE, hl).getOrThrow();
		helper.assertTrue(StorageCategories.catName(hs.category()).equals("Food"), "highlight filter is " + hs.category());
		helper.succeed();
	}

	@GameTest
	public void oldSavesHaveNoPlanAndRememberMigrates(GameTestHelper helper) {
		CompoundTag old = new CompoundTag();
		GolemData fresh = GolemData.CODEC.parse(NbtOps.INSTANCE, old).getOrThrow();
		helper.assertTrue(!fresh.storage.hasPlan() && fresh.storage.even && fresh.storage.spare == 0.1f && !fresh.rememberItems, "defaults");
		// 0.2.2 always remembered: seen items without the setting turn it on
		CompoundTag legacy = new CompoundTag();
		CompoundTag seen = new CompoundTag();
		ListTag ids = new ListTag();
		ids.add(StringTag.valueOf("minecraft:dirt"));
		seen.put("5", ids);
		legacy.put("seen_items", seen);
		helper.assertTrue(GolemData.CODEC.parse(NbtOps.INSTANCE, legacy).getOrThrow().rememberItems, "legacy save keeps remembering");
		legacy.putBoolean("remember_items", false);
		helper.assertTrue(!GolemData.CODEC.parse(NbtOps.INSTANCE, legacy).getOrThrow().rememberItems, "an explicit off stays off");
		// a bad key does not fail the whole save
		CompoundTag bad = new CompoundTag();
		CompoundTag badSeen = new CompoundTag();
		badSeen.put("not-a-number", ids.copy());
		bad.put("seen_items", badSeen);
		bad.putBoolean("auto_sort", true);
		DataResult<GolemData> r = GolemData.CODEC.parse(NbtOps.INSTANCE, bad);
		helper.assertTrue(r.isSuccess() && r.getOrThrow().autoSort, "a bad seen_items key fails the save: " + r);
		helper.succeed();
	}

	// -- one item per chest (ItemAssign, storage-plan.md "One item per chest") -------------------------------------------

	private static ItemAssign.Entry entry(String key, double units, int group) {
		return new ItemAssign.Entry(key, units, group);
	}

	private static List<Long> chestIds(int n) {
		List<Long> l = new ArrayList<>();
		for (long i = 0; i < n; i++) l.add(i);
		return l;
	}

	private static List<Long> ownChests(Map<Long, List<String>> a, String key) {
		List<Long> l = new ArrayList<>();
		a.forEach((c, e) -> {
			if (e.contains(key)) l.add(c);
		});
		return l;
	}

	/** Big stocks get their own chests sized by stock, biggest at the front; small ones share a chest; related ones stay together when they do not all fit. */
	@GameTest
	public void bigStocksGetOwnChestsAndSmallOnesShare(GameTestHelper helper) {
		List<ItemAssign.Entry> items = List.of(entry("lapis", 4.0, 1), entry("iron", 3.0, 2), entry("diamond", 0.1, 1), entry("emerald", 0.1, 1),
			entry("gold", 0.1, 2), entry("copper", 0.1, 2), entry("netherite", 0.05, 2));
		Map<Long, List<String>> a = ItemAssign.assign(chestIds(10), items, Map.of());
		List<Long> lapis = ownChests(a, "lapis");
		List<Long> iron = ownChests(a, "iron");
		helper.assertTrue(lapis.size() >= 4 && iron.size() >= 3 && lapis.size() > iron.size(), "own chests by stock: lapis " + lapis + ", iron " + iron);
		helper.assertTrue(lapis.get(0) == 0L, "the biggest stock is at the front: " + lapis);
		for (Long c : lapis) helper.assertTrue(a.get(c).size() == 1, "an own chest holds one item: " + a.get(c));
		Long shared = null;
		for (String k : List.of("diamond", "emerald", "gold", "copper", "netherite")) {
			List<Long> c = ownChests(a, "~" + k);
			helper.assertTrue(c.size() == 1, k + " is in one shared chest: " + c);
			if (shared == null) shared = c.get(0);
			helper.assertTrue(c.get(0).equals(shared), "small items that fit together share one chest: " + a);
		}
		helper.assertTrue(!lapis.contains(shared) && !iron.contains(shared), "the shared chest is not an own chest");
		// small items that do not all fit into one chest: related ones (same group) stay together
		List<ItemAssign.Entry> many = List.of(entry("a1", 0.4, 1), entry("a2", 0.4, 1), entry("b1", 0.4, 2), entry("b2", 0.4, 2));
		Map<Long, List<String>> m = ItemAssign.assign(chestIds(4), many, Map.of());
		helper.assertTrue(ownChests(m, "~a1").equals(ownChests(m, "~a2")) && ownChests(m, "~b1").equals(ownChests(m, "~b2")), "related small items share: " + m);
		helper.assertTrue(!ownChests(m, "~a1").equals(ownChests(m, "~b1")), "unrelated ones go to another chest when full: " + m);
		helper.succeed();
	}

	/** Few chests: the smallest big items give way to the shared chest; one chest takes everything. */
	@GameTest
	public void tooFewChestsDemoteTheSmallestBigItems(GameTestHelper helper) {
		List<ItemAssign.Entry> items = List.of(entry("a", 3.0, 1), entry("b", 2.0, 1), entry("c", 0.9, 1), entry("d", 0.05, 1));
		Map<Long, List<String>> a = ItemAssign.assign(chestIds(3), items, Map.of());
		helper.assertTrue(ownChests(a, "a").size() + ownChests(a, "b").size() == 2, "a and b own one chest each: " + a);
		helper.assertTrue(!ownChests(a, "~c").isEmpty() && !ownChests(a, "~d").isEmpty(), "c and d share the last chest: " + a);
		Map<Long, List<String>> one = ItemAssign.assign(chestIds(1), items, Map.of());
		helper.assertTrue(one.size() == 1 && one.get(0L).size() == 4 && one.get(0L).stream().allMatch(ItemAssign::shared), "one chest is one shared chest: " + one);
		helper.assertTrue(ItemAssign.assign(chestIds(5), List.of(), Map.of()).isEmpty() && ItemAssign.assign(List.of(), items, Map.of()).isEmpty(), "nothing measured or no chest: no assignment");
		helper.succeed();
	}

	/** An item at the threshold does not flip between own and shared: it gains a chest at 0.5, keeps it down to 0.35. */
	@GameTest
	public void thresholdHasHysteresis(GameTestHelper helper) {
		List<Long> chests = chestIds(6);
		Map<Long, List<String>> cur = Map.of();
		double[] amounts = {0.49, 0.51, 0.45, 0.50, 0.40, 0.36, 0.49, 0.34, 0.45, 0.5};
		boolean[] wantOwn = {false, true, true, true, true, true, true, false, false, true};
		for (int i = 0; i < amounts.length; i++) {
			cur = ItemAssign.assign(chests, List.of(entry("x", amounts[i], 1), entry("y", 3.0, 2)), cur);
			helper.assertTrue(!ownChests(cur, "x").isEmpty() == wantOwn[i], "x at " + amounts[i] + " owns a chest: " + wantOwn[i] + ", assignment " + cur);
		}
		// the number of own chests stays while the share moves a little
		Map<Long, List<String>> a = ItemAssign.assign(chestIds(8), List.of(entry("p", 4.0, 1), entry("q", 4.0, 2)), Map.of());
		List<Long> pBefore = ownChests(a, "p");
		Map<Long, List<String>> b = ItemAssign.assign(chestIds(8), List.of(entry("p", 4.4, 1), entry("q", 3.8, 2)), a);
		helper.assertTrue(ownChests(b, "p").equals(pBefore), "a small change moves no chest: " + pBefore + " -> " + ownChests(b, "p"));
		helper.succeed();
	}

	/**
	 * Through the planner (syncCore over fabricated chests): lots of lapis and iron get own chests, the few diamonds, emeralds, gold,
	 * copper and netherite share; a non-ore sub-category (wool) works the same way. Placement then follows the assignment.
	 */
	@GameTest
	public void plannerAssignsOwnChestsPerItemAndPlacementFollows(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> all = dests(helper, 20);
		int k = 0;
		Item[] bigs = {Items.LAPIS_LAZULI, Items.IRON_INGOT, Items.WOOL.white()};
		for (Item big : bigs) {
			int chests = big == Items.LAPIS_LAZULI ? 4 : 3;
			for (int c = 0; c < chests; c++) {
				for (int i = 0; i < 20; i++) all.get(k).container().setItem(i, new ItemStack(big, 64));
				k++;
			}
		}
		Item[] small = {Items.DIAMOND, Items.EMERALD, Items.GOLD_INGOT, Items.COPPER_INGOT, Items.NETHERITE_INGOT, Items.WOOL.red(), Items.WOOL.blue()};
		for (int i = 0; i < small.length; i++) all.get(k).container().setItem(i, new ItemStack(small[i], 5));
		sync(helper, data, all, true);
		StoragePlanData sd = data.storage;
		helper.assertTrue(!sd.owners.isEmpty(), "the items are assigned");
		for (Item big : bigs) {
			List<Long> own = ownChests(sd.owners, StoragePlan.itemKey(big));
			helper.assertTrue(own.size() >= (big == Items.LAPIS_LAZULI ? 3 : 2), big + " has its own chests: " + own.size());
			StorageCategories.Slot s = StorageCategories.classify(new ItemStack(big));
			for (Long c : own) {
				helper.assertTrue(sd.owners.get(c).size() == 1, "own chest holds one item");
				int code = sd.plan.get(c);
				helper.assertTrue(StoragePlanData.catOf(code) == s.cat() && StoragePlanData.subOf(code) == s.sub(), "own chest of " + big + " is in its sub-category");
			}
			helper.assertTrue(StoragePlan.targets(all, new ItemStack(big), data).stream().allMatch(d -> own.contains(d.pos().asLong())), "an incoming " + big + " goes to its own chest");
		}
		// the small ones share a chest with their sub-category's other small items
		for (Item[] group : new Item[][] {{Items.GOLD_INGOT, Items.COPPER_INGOT, Items.NETHERITE_INGOT}, {Items.WOOL.red(), Items.WOOL.blue()}, {Items.DIAMOND, Items.EMERALD}}) {
			Long first = null;
			for (Item it : group) {
				List<Long> c = ownChests(sd.owners, "~" + StoragePlan.itemKey(it));
				helper.assertTrue(c.size() == 1, it + " is in one shared chest: " + c);
				if (first == null) first = c.get(0);
				helper.assertTrue(c.get(0).equals(first), "the small " + it + " shares with its group");
				helper.assertTrue(sd.owners.get(c.get(0)).stream().allMatch(ItemAssign::shared), "a shared chest holds no own item");
			}
		}
		List<Long> gold = ownChests(sd.owners, "~minecraft:gold_ingot");
		helper.assertTrue(StoragePlan.targets(all, new ItemStack(Items.GOLD_INGOT), data).stream().allMatch(d -> gold.contains(d.pos().asLong())), "gold goes to the shared chest");
		helper.succeed();
	}

	/** Amounts changing later re-balance only when due, and an item keeps its chests while another grows. */
	@GameTest
	public void rebalanceIsPeriodicAndStable(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> all = dests(helper, 20);
		for (int c = 0; c < 3; c++) for (int i = 0; i < 20; i++) all.get(c).container().setItem(i, new ItemStack(Items.IRON_INGOT, 64));
		all.get(3).container().setItem(0, new ItemStack(Items.GOLD_INGOT, 64));
		sync(helper, data, all, true);
		Map<Long, List<String>> before = new java.util.LinkedHashMap<>(data.storage.owners);
		helper.assertTrue(!ownChests(before, "minecraft:iron_ingot").isEmpty() && !ownChests(before, "~minecraft:gold_ingot").isEmpty(), "iron own, gold shared: " + before);
		// gold grows to a big stock, but the re-balance is not due yet
		for (int i = 0; i < 20; i++) all.get(3).container().setItem(i, new ItemStack(Items.GOLD_INGOT, 64));
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), all, true, 300);
		helper.assertTrue(data.storage.owners.equals(before), "not due yet: nothing changes");
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), all, true, 2000);
		helper.assertTrue(!ownChests(data.storage.owners, "minecraft:gold_ingot").isEmpty(), "gold now has its own chest: " + data.storage.owners);
		helper.assertTrue(data.storage.owners.entrySet().containsAll(before.entrySet().stream().filter(e -> e.getValue().contains("minecraft:iron_ingot")).toList()), "iron keeps its chests");
		helper.succeed();
	}

	/** Across the wall: the end of the wall the chests of a block are filled from. */
	@GameTest
	public void acrossTheWallPicksTheWithinBlockStartSide(GameTestHelper helper) {
		for (StoragePlanData.Direction side : new StoragePlanData.Direction[] {StoragePlanData.Direction.NORTH, StoragePlanData.Direction.SOUTH}) {
			// a wall along x: the first chest is at the west end for West, the east end for East
			List<Chest> wall = List.of(new Chest(new BlockPos(0, 64, 0), null), new Chest(new BlockPos(1, 64, 0), null), new Chest(new BlockPos(2, 64, 0), null));
			Block west = StorageBlocks.detect(wall, FillOrder.ROWS, side, StoragePlanData.Direction.WEST).get(0);
			Block east = StorageBlocks.detect(wall, FillOrder.ROWS, side, StoragePlanData.Direction.EAST).get(0);
			helper.assertTrue(west.chests().get(0).getX() == 0 && west.longSign() == 1, side + " / West starts at the west end");
			helper.assertTrue(east.chests().get(0).getX() == 2 && east.longSign() == -1, side + " / East starts at the east end");
		}
		for (StoragePlanData.Direction side : new StoragePlanData.Direction[] {StoragePlanData.Direction.EAST, StoragePlanData.Direction.WEST}) {
			List<Chest> wall = List.of(new Chest(new BlockPos(0, 64, 0), null), new Chest(new BlockPos(0, 64, 1), null), new Chest(new BlockPos(0, 64, 2), null));
			Block north = StorageBlocks.detect(wall, FillOrder.ROWS, side, StoragePlanData.Direction.NORTH).get(0);
			Block south = StorageBlocks.detect(wall, FillOrder.ROWS, side, StoragePlanData.Direction.SOUTH).get(0);
			helper.assertTrue(north.chests().get(0).getZ() == 0, side + " / North starts at the north end");
			helper.assertTrue(south.chests().get(0).getZ() == 2, side + " / South starts at the south end");
		}
		// the default is the low side, so the earlier layouts are unchanged
		List<Chest> wall = List.of(new Chest(new BlockPos(0, 64, 0), null), new Chest(new BlockPos(1, 64, 0), null));
		helper.assertTrue(StorageBlocks.detect(wall, FillOrder.ROWS, StoragePlanData.Direction.NORTH).get(0).chests().equals(
			StorageBlocks.detect(wall, FillOrder.ROWS, StoragePlanData.Direction.NORTH, StoragePlanData.Direction.WEST).get(0).chests()), "default = low side");
		// the compass side that follows the start side
		helper.assertTrue(StoragePlanData.acrossFor(StoragePlanData.Direction.NORTH, StoragePlanData.Direction.WEST) == StoragePlanData.Direction.WEST
			&& StoragePlanData.acrossFor(StoragePlanData.Direction.EAST, StoragePlanData.Direction.WEST) == StoragePlanData.Direction.NORTH
			&& StoragePlanData.acrossFor(StoragePlanData.Direction.SOUTH, StoragePlanData.Direction.EAST) == StoragePlanData.Direction.EAST
			&& StoragePlanData.acrossFor(StoragePlanData.Direction.WEST, StoragePlanData.Direction.EAST) == StoragePlanData.Direction.SOUTH, "perpendicular compass side");
		helper.succeed();
	}

	/** across and the item assignment are saved; saves without them read the low side and no assignment; junk is tolerated. */
	@GameTest
	public void acrossAndOwnersAreSavedLeniently(GameTestHelper helper) {
		GolemData d = new GolemData();
		helper.assertTrue(d.storage.across == StoragePlanData.Direction.WEST && d.storage.owners.isEmpty(), "defaults");
		d.storage.across = StoragePlanData.Direction.SOUTH;
		d.storage.owners.put(5L, new ArrayList<>(List.of("minecraft:iron_ingot")));
		d.storage.owners.put(6L, new ArrayList<>(List.of("~minecraft:gold_ingot", "~minecraft:copper_ingot")));
		GolemData r = roundTrip(d);
		helper.assertTrue(r.storage.across == StoragePlanData.Direction.SOUTH && r.storage.owners.equals(d.storage.owners), "round trip");
		StoragePlanData c = d.storage.copy();
		c.owners.get(5L).add("x");
		helper.assertTrue(d.storage.owners.get(5L).size() == 1 && c.across == StoragePlanData.Direction.SOUTH, "copy is deep");
		CompoundTag t = (CompoundTag) GolemData.CODEC.encodeStart(NbtOps.INSTANCE, d).getOrThrow();
		CompoundTag st = t.getCompound("storage_plan").orElseThrow();
		st.remove("across");
		st.remove("owners");
		GolemData old = GolemData.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow();
		helper.assertTrue(old.storage.across == StoragePlanData.Direction.WEST && old.storage.owners.isEmpty(), "missing fields read the low side and no assignment");
		st.putString("across", "sideways");
		st.putString("owners", "junk");
		GolemData bad = GolemData.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow();
		helper.assertTrue(bad.storage.across == StoragePlanData.Direction.WEST && bad.storage.owners.isEmpty(), "junk reads the low side and no assignment");
		helper.succeed();
	}

	private static int ingots() {
		StorageCategories.Slot s = StorageCategories.classify(new ItemStack(Items.IRON_INGOT));
		return StoragePlanData.code(s.cat(), s.sub());
	}

	/** A golem with owners set by hand (the periodic re-balance is switched off so they stay). */
	private static CopperGolem owned(GameTestHelper helper, Map<BlockPos, Integer> plan, Map<BlockPos, List<String>> owners) {
		CopperGolem g = planned(helper, plan);
		GolemData d = GolemData.get(g);
		owners.forEach((p, e) -> d.storage.owners.put(helper.absolutePos(p).asLong(), new ArrayList<>(e)));
		d.storage.rebalanceAt = Long.MAX_VALUE;
		GolemData.save(g, d);
		return g;
	}

	/** An incoming iron ingot goes to iron's own chest, not to the chest of another item or the shared one. */
	@GameTest(maxTicks = 1200)
	public void incomingItemGoesToItsOwnChest(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		input.setItem(0, new ItemStack(Items.IRON_INGOT, 10));
		owned(helper, Map.of(A, ingots(), B, ingots(), C, ingots()), Map.of(A, List.of("minecraft:copper_ingot"), B, List.of("minecraft:iron_ingot"), C, List.of("~minecraft:gold_ingot")));
		helper.succeedWhen(() -> {
			helper.assertTrue(input.isEmpty(), "input still holds " + total(input));
			helper.assertTrue(count(b, Items.IRON_INGOT) == 10 && a.isEmpty() && c.isEmpty(), "iron in its own chest B: A " + total(a) + ", B " + total(b) + ", C " + total(c));
		});
	}

	/** The own chest is full: the item goes to a shared or free chest of its sub-category first, and is never lost. */
	@GameTest(maxTicks = 1200)
	public void fullOwnChestSpillsWithoutLoss(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		fill(b, Items.IRON_INGOT);
		input.setItem(0, new ItemStack(Items.IRON_INGOT, 30));
		owned(helper, Map.of(A, ingots(), B, ingots(), C, ingots()), Map.of(A, List.of("minecraft:copper_ingot"), B, List.of("minecraft:iron_ingot"), C, List.of("~minecraft:gold_ingot")));
		helper.succeedWhen(() -> {
			helper.assertTrue(input.isEmpty(), "input still holds " + total(input));
			helper.assertTrue(count(c, Items.IRON_INGOT) == 30 && a.isEmpty(), "spilled into the shared chest before another item's chest: A " + total(a) + ", C " + total(c));
			helper.assertTrue(count(b, Items.IRON_INGOT) == 27 * 64, "own chest untouched");
		});
	}

	/** Every chest of the sub-category belongs to an item: an item nobody owns still goes there (last resort), nothing is lost. */
	@GameTest(maxTicks = 1200)
	public void unknownItemTakesAnOwnedChestAsLastResort(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		input.setItem(0, new ItemStack(Items.GOLD_INGOT, 10));
		owned(helper, Map.of(A, ingots(), B, ingots()), Map.of(A, List.of("minecraft:copper_ingot"), B, List.of("minecraft:iron_ingot")));
		helper.succeedWhen(() -> {
			helper.assertTrue(input.isEmpty() && count(a, Items.GOLD_INGOT) + count(b, Items.GOLD_INGOT) == 10, "nothing lost: A " + total(a) + ", B " + total(b));
		});
	}

	/** Stock a golem carries counts as stock: items in flight do not make the assignment lose a chest. */
	@GameTest
	public void carryInFlightDoesNotChangeTheAssignment(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> all = dests(helper, 20);
		for (int c = 0; c < 3; c++) for (int i = 0; i < 20; i++) all.get(c).container().setItem(i, new ItemStack(Items.IRON_INGOT, 64));
		sync(helper, data, all, true);
		Map<Long, List<String>> before = new java.util.LinkedHashMap<>(data.storage.owners);
		helper.assertTrue(ownChests(before, "minecraft:iron_ingot").size() >= 2, "iron owns chests: " + before);
		// the golem picks all of it up: the chests are empty, 60 stacks are in the carry
		for (int c = 0; c < 3; c++) all.get(c).container().clearContent();
		List<ItemStack> carried = new ArrayList<>();
		for (int i = 0; i < 60; i++) carried.add(new ItemStack(Items.IRON_INGOT, 64));
		StoragePlan.rebalance(helper.getLevel(), data.storage, input(helper), all, 5000, carried);
		helper.assertTrue(data.storage.owners.equals(before), "a carry in flight keeps the assignment: " + data.storage.owners);
		StoragePlan.rebalance(helper.getLevel(), data.storage, input(helper), all, 10000, List.of());
		helper.assertTrue(!data.storage.owners.equals(before), "the same stock really gone does change it");
		helper.succeed();
	}

	/** At a tie the item that owns a chest stays; a stray small item coming and going does not move the big items' chests; entry matching. */
	@GameTest
	public void demotionTiesAndStraySmallItemsDoNotFlip(GameTestHelper helper) {
		// n = 2: only one of two big items fits next to the shared chest; x owns, then y grows past x: x stays
		Map<Long, List<String>> cur = ItemAssign.assign(chestIds(2), List.of(entry("x", 0.6, 1), entry("y", 0.59, 2), entry("z", 0.1, 3)), Map.of());
		helper.assertTrue(!ownChests(cur, "x").isEmpty() && ownChests(cur, "y").isEmpty(), "x owns: " + cur);
		for (double[] a : new double[][] {{0.59, 0.6}, {0.6, 0.6}, {0.58, 0.62}}) {
			cur = ItemAssign.assign(chestIds(2), List.of(entry("x", a[0], 1), entry("y", a[1], 2), entry("z", 0.1, 3)), cur);
			helper.assertTrue(!ownChests(cur, "x").isEmpty() && ownChests(cur, "y").isEmpty(), "x keeps its chest at " + a[0] + " / " + a[1] + ": " + cur);
		}
		// a stray small item appears and disappears: the big items keep their chests
		List<ItemAssign.Entry> two = List.of(entry("a", 3.0, 1), entry("b", 3.0, 2));
		List<ItemAssign.Entry> withStray = List.of(entry("a", 3.0, 1), entry("b", 3.0, 2), entry("s", 0.05, 3));
		Map<Long, List<String>> base = ItemAssign.assign(chestIds(6), withStray, Map.of());
		List<Long> aChests = ownChests(base, "a");
		List<Long> bChests = ownChests(base, "b");
		cur = base;
		for (int i = 0; i < 4; i++) {
			cur = ItemAssign.assign(chestIds(6), i % 2 == 0 ? two : withStray, cur);
			helper.assertTrue(ownChests(cur, "a").equals(aChests) && ownChests(cur, "b").equals(bChests), "round " + i + " keeps the big items' chests: " + cur);
		}
		// the reserved chest is released once the small items stay away
		for (int i = 0; i < ItemAssign.RESERVE_ROUNDS + 2; i++) cur = ItemAssign.assign(chestIds(6), two, cur);
		helper.assertTrue(ownChests(cur, "a").size() + ownChests(cur, "b").size() == 6, "released after a while: " + cur);
		helper.assertTrue(ItemAssign.match("minecraft:a", "minecraft:a") == 1 && ItemAssign.match("~minecraft:a", "minecraft:a") == 2
			&& ItemAssign.match("minecraft:ab", "minecraft:a") == 0 && ItemAssign.match("~minecraft:ab", "minecraft:a") == 0 && ItemAssign.match("~minecraft:b", "minecraft:a") == 0, "entry matching");
		helper.succeed();
	}
}

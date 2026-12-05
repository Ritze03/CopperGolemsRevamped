package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.core.StoragePlanData.FillOrder;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic.Dest;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Block;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Chest;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlanner;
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
		List<Block> blocks = StorageBlocks.detect(chests, new BlockPos(98, 64, 104), FillOrder.ROWS); // near block 3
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
		List<Block> blocks = StorageBlocks.detect(chests, new BlockPos(-5, 64, 0), FillOrder.ROWS);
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
		// rows, input at the low end: top layer first, low x first
		Block r = StorageBlocks.detect(small(), new BlockPos(-5, 64, 0), FillOrder.ROWS).get(0);
		helper.assertTrue(r.chests().get(0).equals(new BlockPos(0, 65, 0)) && r.chests().get(2).equals(new BlockPos(2, 65, 0)) && r.chests().get(3).equals(new BlockPos(0, 64, 0)), "rows " + r.chests());
		helper.assertTrue(r.unit().get(0).equals(r.unit().get(2)) && !r.unit().get(2).equals(r.unit().get(3)), "row numbers " + r.unit());
		// rows, input at the high end: starts at the near end
		Block rr = StorageBlocks.detect(small(), new BlockPos(9, 64, 0), FillOrder.ROWS).get(0);
		helper.assertTrue(rr.chests().get(0).equals(new BlockPos(2, 65, 0)) && rr.chests().get(3).equals(new BlockPos(2, 64, 0)), "rows from the high end " + rr.chests());
		// columns: along the long axis first, then top down
		Block c = StorageBlocks.detect(small(), new BlockPos(-5, 64, 0), FillOrder.COLUMNS).get(0);
		helper.assertTrue(c.chests().get(0).equals(new BlockPos(0, 65, 0)) && c.chests().get(1).equals(new BlockPos(0, 64, 0)) && c.chests().get(2).equals(new BlockPos(1, 65, 0)), "columns " + c.chests());
		helper.assertTrue(c.unit().get(0).equals(c.unit().get(1)) && !c.unit().get(1).equals(c.unit().get(2)), "column numbers " + c.unit());
		helper.succeed();
	}

	// -- plan -------------------------------------------------------------------------------------------------------

	private static StoragePlanner.Result plan(List<Chest> chests, Map<Long, Integer> painted, double spare, boolean even) {
		List<Block> blocks = StorageBlocks.detect(chests, NEAR, FillOrder.ROWS);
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
			for (Set<Integer> s : rows.values()) if (s.size() > 1) mixed++;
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

	@GameTest
	public void tooFewChestsPlacesWhatFits(GameTestHelper helper) {
		StoragePlanner.Result r = plan(hall(2), Map.of(), 0.1, true);
		helper.assertTrue(r.plan().size() == 36 && !r.unplaced().isEmpty(), "36 chests cannot hold every sub: unplaced " + r.unplaced().size());
		helper.assertTrue(StoragePlanData.catOf(r.plan().values().iterator().next()) == 0, "the first chests are Stone");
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

	private static BlockPos input(GameTestHelper helper) {
		return helper.absolutePos(new BlockPos(0, 1, 0));
	}

	@GameTest
	public void growthLeavesNewChestsAsOverflow(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> three = dests(helper, 3);
		List<Dest> two = three.subList(0, 36);
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), two, true);
		Map<Long, Integer> before = new java.util.LinkedHashMap<>(data.storage.plan);
		helper.assertTrue(before.size() == 36, "planned " + before.size());
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), three, true);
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
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), all, true);
		Map<Long, Integer> before = new java.util.LinkedHashMap<>(data.storage.plan);
		// remove the last block: whichever categories lived there are re-planned, the others stay as they were
		List<Dest> left = all.subList(0, 36);
		Set<Integer> affected = new HashSet<>();
		for (Dest d : all.subList(36, 54)) affected.add(StoragePlanData.catOf(before.get(d.pos().asLong())));
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), left, true);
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
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), all, true);
		int cat = StoragePlanData.catOf(data.storage.plan.get(all.get(0).pos().asLong()));
		List<Dest> left = new ArrayList<>();
		for (Dest d : all) if (StoragePlanData.catOf(data.storage.plan.get(d.pos().asLong())) != cat) left.add(d);
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), left, true);
		boolean has = false;
		for (int v : data.storage.plan.values()) has |= StoragePlanData.catOf(v) == cat;
		helper.assertTrue(has, "category " + cat + " got no chest from Overflow");
		helper.succeed();
	}

	@GameTest
	public void noReplanWhileTheAreaIsPartlyUnloaded(GameTestHelper helper) {
		GolemData data = new GolemData();
		List<Dest> all = dests(helper, 3);
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), all, true);
		Map<Long, Integer> before = new java.util.LinkedHashMap<>(data.storage.plan);
		StoragePlan.syncCore(helper.getLevel(), data, input(helper), all.subList(0, 36), false);
		helper.assertTrue(data.storage.plan.equals(before), "a plan must not shrink while part of the area is unloaded");
		GolemData none = new GolemData();
		StoragePlan.syncCore(helper.getLevel(), none, input(helper), all, false);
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
}

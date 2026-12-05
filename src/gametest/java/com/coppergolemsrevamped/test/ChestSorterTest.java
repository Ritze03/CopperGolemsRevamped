package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.ai.Interact;
import com.coppergolemsrevamped.ai.TransferBudget;
import com.coppergolemsrevamped.assign.AssignMode;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.profession.Profession;
import com.coppergolemsrevamped.profession.ProfessionStatus;
import com.coppergolemsrevamped.profession.Professions;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.transporter.TransporterProfession;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

/** Chest Sorter (superdoc/features/chest-sorter.md): input chest -> chests of the area, only what can be placed. */
public class ChestSorterTest {
	/** Area x 2..7, z 1..3 (clicks on the floor, y 0); the input chest sits outside it at (1,1,5). */
	private static final BlockPos INPUT = new BlockPos(1, 1, 5);
	private static final BlockPos A = new BlockPos(3, 1, 1);
	private static final BlockPos B = new BlockPos(6, 1, 3);

	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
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

	private static int carried(CopperGolem golem, Item item) {
		int n = 0;
		for (ItemStack s : GolemData.get(golem).items) if (s.is(item)) n += s.getCount();
		return n;
	}

	private static CopperGolem sorter(GameTestHelper helper, boolean take, boolean store) {
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		data.keepLayoutTake = take;
		data.keepLayoutStore = store;
		GolemData.save(golem, data);
		return golem;
	}

	private static CopperGolem sorter(GameTestHelper helper) {
		return sorter(helper, false, false);
	}

	/**
	 * Only chests and barrels are destinations (user decision): a hopper holding the item and a furnace with it in the input
	 * slot are never filled, while barrel, trapped chest and copper chest are.
	 */
	@GameTest(maxTicks = 1200)
	public void onlyChestsAndBarrelsAreDestinations(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		input.setItem(1, new ItemStack(Items.DIRT, 10));
		input.setItem(2, new ItemStack(Items.SAND, 10));
		helper.setBlock(new BlockPos(4, 1, 2), Blocks.HOPPER);
		HopperBlockEntity hopper = helper.getBlockEntity(new BlockPos(4, 1, 2), HopperBlockEntity.class);
		hopper.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		helper.setBlock(new BlockPos(5, 1, 1), Blocks.FURNACE);
		FurnaceBlockEntity furnace = helper.getBlockEntity(new BlockPos(5, 1, 1), FurnaceBlockEntity.class);
		furnace.setItem(0, new ItemStack(Items.DIRT, 1));
		helper.setBlock(new BlockPos(6, 1, 2), Blocks.BARREL);
		BarrelBlockEntity barrel = helper.getBlockEntity(new BlockPos(6, 1, 2), BarrelBlockEntity.class);
		barrel.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		helper.setBlock(new BlockPos(7, 1, 1), Blocks.TRAPPED_CHEST);
		ChestBlockEntity trapped = helper.getBlockEntity(new BlockPos(7, 1, 1), ChestBlockEntity.class);
		trapped.setItem(0, new ItemStack(Items.SAND, 1));
		helper.setBlock(new BlockPos(3, 1, 3), Blocks.COPPER_CHEST.waxed().oxidized());
		ChestBlockEntity copper = helper.getBlockEntity(new BlockPos(3, 1, 3), ChestBlockEntity.class);
		copper.setItem(0, new ItemStack(Items.DIRT, 1));
		sorter(helper);
		helper.succeedWhen(() -> {
			helper.assertTrue(input.isEmpty(), "input still holds items");
			helper.assertTrue(total(barrel) > 0 && total(trapped) > 0 && total(copper) > 0, "barrel " + total(barrel) + ", trapped " + total(trapped) + ", copper " + total(copper));
			helper.assertTrue(total(barrel) + total(trapped) + total(copper) == 33, "chests and barrels hold everything");
			helper.assertTrue(hopper.getItem(0).is(Items.COBBLESTONE) && hopper.getItem(0).getCount() == 1 && total(hopper) == 1, "hopper was filled");
			helper.assertTrue(furnace.getItem(0).is(Items.DIRT) && furnace.getItem(0).getCount() == 1 && total(furnace) == 1, "furnace was filled");
		});
	}

	/** The sorter's carry group is three rows of nine (27 slots, 64 each, from row 3, shown in hand); the Transporter keeps 9. */
	@GameTest
	public void carryHas27Slots(GameTestHelper helper) {
		Profession s = Professions.get(ChestSorterProfession.ID);
		Profession t = Professions.get(TransporterProfession.ID);
		Profession.SlotGroup sc = s.group("carry"), tc = t.group("carry");
		helper.assertTrue(s.slots().size() == 1 && sc != null && tc != null, "sorter has just the carry group");
		helper.assertTrue(sc.count() == 27 && sc.maxStack() == 64 && sc.row() == 3 && sc.col() == 0 && sc.width() == 9 && sc.inHand(), "sorter carry group: " + sc);
		helper.assertTrue(tc.count() == 9, "the Transporter keeps 9 carry slots");
		helper.assertTrue(s.inventorySize() == 27, "sorter inventory size " + s.inventorySize());
		helper.succeed();
	}

	/** An old save with 9 carry slots is padded to 27 on access; the stacks keep their slots. */
	@GameTest
	public void oldNineSlotSavePadsTo27(GameTestHelper helper) {
		CopperGolem golem = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(2, 1, 2));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData d = GolemData.get(golem);
		d.items = net.minecraft.core.NonNullList.withSize(9, ItemStack.EMPTY);
		d.items.set(4, new ItemStack(Items.DIRT, 33));
		GolemData.save(golem, d);
		GolemData again = GolemData.get(golem);
		helper.assertTrue(again.items.size() == 27, "items size " + again.items.size());
		helper.assertTrue(again.items.get(4).is(Items.DIRT) && again.items.get(4).getCount() == 33, "slot 4: " + again.items.get(4));
		helper.succeed();
	}

	/** The reach predicate: adjacent (also diagonal) column, up to 6 above or below the feet; further out or higher is not reached. */
	@GameTest
	public void tallReachPredicate(GameTestHelper helper) {
		floor(helper);
		CopperGolem golem = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 3));
		BlockPos at = golem.blockPosition();
		helper.assertTrue(Interact.tallReach(golem, at.offset(1, 6, 0), 6) && Interact.tallReach(golem, at.offset(0, 6, 1), 6), "6 above, adjacent");
		helper.assertTrue(Interact.tallReach(golem, at.offset(-1, -6, 1), 6), "6 below, diagonal");
		helper.assertTrue(!Interact.tallReach(golem, at.offset(1, 7, 0), 6), "7 above is out");
		helper.assertTrue(!Interact.tallReach(golem, at.offset(2, 0, 0), 6), "2 blocks away is out");
		helper.assertTrue(!Interact.tallReach(golem, at.offset(1, 2, 0), 1), "without the reach 2 above is out");
		helper.succeed();
	}

	/** A tower of chests, golem on the floor: the sorter delivers into the chest 5 blocks above the floor (and fills nothing else). */
	@GameTest(maxTicks = 1200)
	public void deliversIntoChestFiveBlocksUp(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 30));
		ChestBlockEntity[] tower = new ChestBlockEntity[6];
		for (int y = 1; y <= 6; y++) tower[y - 1] = chest(helper, new BlockPos(6, y, 2));
		tower[5].setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		CopperGolem golem = sorter(helper);
		GolemData data = GolemData.get(golem);
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 4, 3)));
		GolemData.save(golem, data);
		helper.succeedWhen(() -> {
			helper.assertTrue(input.isEmpty(), "input still holds " + total(input));
			helper.assertTrue(count(tower[5], Items.COBBLESTONE) == 31, "top chest holds " + count(tower[5], Items.COBBLESTONE));
			for (int i = 0; i < 5; i++) helper.assertTrue(total(tower[i]) == 0, "lower chest " + i + " holds " + total(tower[i]));
			helper.assertTrue(carried(golem, Items.COBBLESTONE) == 0, "carry not empty");
			for (int y = 1; y <= 6; y++) helper.setBlock(new BlockPos(6, y, 2), Blocks.AIR); // the structure space is reused by later tests
		});
	}

	/**
	 * The sorter moves up to 32 items per 5-tick window (twice the Transporter): 256 items out of the input chest and into
	 * the destination are counted per window at both possible tick offsets; none exceeds 32 and some exceeds 16.
	 */
	@GameTest(maxTicks = 1500)
	public void movesAtDoubleTheTransporterLimit(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		for (int i = 0; i < 4; i++) input.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
		ChestBlockEntity dest = chest(helper, B);
		dest.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		sorter(helper);
		java.util.List<long[]> moves = new java.util.ArrayList<>();
		int[] prev = {256, 1};
		helper.onEachTick(() -> {
			int ti = total(input), td = total(dest);
			int n = (prev[0] - ti) + (td - prev[1]);
			prev[0] = ti;
			prev[1] = td;
			if (n > 0) moves.add(new long[] {helper.getLevel().getGameTime(), n});
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(total(input) == 0 && total(dest) == 257, "input " + total(input) + ", dest " + total(dest));
			int worst = 999, best = 0;
			for (int off = 0; off < 2; off++) {
				java.util.Map<Long, Integer> perWindow = new java.util.HashMap<>();
				for (long[] m : moves) perWindow.merge((m[0] - off) / TransferBudget.WINDOW_TICKS, (int) m[1], Integer::sum);
				int max = perWindow.values().stream().max(Integer::compare).orElse(0);
				worst = Math.min(worst, max);
				best = Math.max(best, max);
			}
			helper.assertTrue(worst <= TransferBudget.SORTER_ITEMS_PER_WINDOW, "most items in one window: " + worst);
			helper.assertTrue(best > TransferBudget.ITEMS_PER_WINDOW, "never above the Transporter's limit: " + best);
		});
	}

	/** The sorter's area is capped to 64x64 (its declaration says 64); the other area professions keep 16. */
	@GameTest
	public void areaLimit64(GameTestHelper helper) {
		Profession p = Professions.get(ChestSorterProfession.ID);
		Profession.AssignSpec area = p.assigns().stream().filter(a -> a.key().equals("area")).findFirst().orElseThrow();
		helper.assertTrue(area.kind() == Profession.Kind.AREA && area.maxSize() == 64, "area spec " + area);
		BlockPos o = new BlockPos(0, 5, 0);
		helper.assertTrue(AssignMode.areaFits(o, new BlockPos(63, 5, 63), 64), "64x64 must fit");
		helper.assertTrue(!AssignMode.areaFits(o, new BlockPos(64, 5, 63), 64), "65x64 must not fit");
		helper.assertTrue(AssignMode.areaFits(o, AssignMode.clampCorner(o, new BlockPos(100, 5, 100), 64), 64), "a larger request is capped to 64x64");
		for (String id : new String[] {"cleaner", "collector", "distributor", "smelter", "butcher"}) {
			Profession other = Professions.get(com.coppergolemsrevamped.CopperGolemsRevamped.id(id));
			helper.assertTrue(other.assigns().stream().filter(x -> x.kind() == Profession.Kind.AREA).allMatch(x -> x.maxSize() == 16), id + " keeps 16");
		}
		helper.succeed();
	}

	/** The scan walks the block entities of the chunks under a box wider than one chunk and finds every chest in it, across chunk borders. */
	@GameTest
	public void scanFindsChestsAcrossChunkBorders(GameTestHelper helper) {
		BlockPos input = helper.absolutePos(new BlockPos(0, 1, 7));
		for (int k = 0; k < 6; k++) chest(helper, new BlockPos(-20 + 10 * k, 1, 2));
		chest(helper, new BlockPos(40, 1, 2)); // outside the box
		BlockPos lo = helper.absolutePos(new BlockPos(-21, 0, 0));
		BlockPos hi = helper.absolutePos(new BlockPos(30, 4, 5));
		for (int cx = lo.getX() >> 4; cx <= hi.getX() >> 4; cx++) helper.getLevel().getChunk(cx, lo.getZ() >> 4);
		net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(lo.getX(), lo.getY(), lo.getZ(), hi.getX() + 1, hi.getY() + 1, hi.getZ() + 1);
		int n = ChestSorterLogic.destinations(helper.getLevel(), box, input, new GolemData()).size();
		helper.assertTrue(n == 6, "found " + n + " chests, wanted 6 across " + ((hi.getX() >> 4) - (lo.getX() >> 4) + 1) + " chunk columns");
		helper.succeed();
	}

	/** Reading order: along the longer axis from area_a, then the other axis, then y top to bottom (a 3-high stack reads top, middle, bottom). */
	@GameTest
	public void readingOrderIsLongAxisThenOtherAxisThenTopDown(GameTestHelper helper) {
		BlockPos input = helper.absolutePos(new BlockPos(0, 1, 7));
		// a chest left in this cell by an earlier test (cleanup is not perfect) would be counted: start from an empty area
		for (int x = 0; x <= 7; x++) for (int y = 1; y <= 6; y++) for (int z = 0; z <= 4; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
		BlockPos[] want = {new BlockPos(2, 1, 3), new BlockPos(3, 3, 1), new BlockPos(3, 2, 1), new BlockPos(3, 1, 1), new BlockPos(3, 1, 3), new BlockPos(6, 1, 1)};
		for (BlockPos p : want) chest(helper, p);
		GolemData data = new GolemData();
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 4, 3)));
		var dests = ChestSorterLogic.destinations(helper.getLevel(), com.coppergolemsrevamped.profession.cleaner.CleanerLogic.box(data), input, data);
		helper.assertTrue(dests.size() == want.length, "found " + dests.size());
		for (int i = 0; i < want.length; i++) helper.assertTrue(dests.get(i).pos().equals(helper.absolutePos(want[i])), "index " + i + " is " + dests.get(i).pos() + ", wanted " + helper.absolutePos(want[i]));
		helper.succeed();
	}

	private static CopperGolem autoSorter(GameTestHelper helper) {
		CopperGolem golem = sorter(helper);
		GolemData data = GolemData.get(golem);
		data.autoSort = true;
		GolemData.save(golem, data);
		return golem;
	}

	/** Auto sort on, empty area: a type no chest holds goes into the first chest in reading order (all of it, into one chest). */
	@GameTest(maxTicks = 1200)
	public void autoSortEmptyAreaUsesTheFirstChest(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		input.setItem(0, new ItemStack(Items.DIRT, 10));
		autoSorter(helper);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(input, Items.DIRT) == 0, "input still has " + count(input, Items.DIRT));
			helper.assertTrue(count(a, Items.DIRT) == 10 && b.isEmpty(), "A " + total(a) + ", B " + total(b));
		});
	}

	/** Auto sort off: a new type with only empty chests around stays in the input. */
	@GameTest(maxTicks = 400)
	public void autoSortOffNewTypeStays(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		input.setItem(0, new ItemStack(Items.DIRT, 10));
		sorter(helper);
		helper.runAfterDelay(300, () -> {
			helper.assertTrue(count(input, Items.DIRT) == 10 && a.isEmpty(), "input " + total(input) + ", A " + total(a));
			helper.succeed();
		});
	}

	/** Auto sort: a new type lands in the first empty chest between its creative-order neighbours (oak log < diamond < iron ingot; different groups). */
	@GameTest(maxTicks = 1200)
	public void autoSortNewTypeLandsBetweenItsNeighbours(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity oak = chest(helper, new BlockPos(2, 1, 1));
		ChestBlockEntity e1 = chest(helper, new BlockPos(3, 1, 1));
		ChestBlockEntity e2 = chest(helper, new BlockPos(4, 1, 1));
		ChestBlockEntity diamond = chest(helper, new BlockPos(5, 1, 1));
		ChestBlockEntity e3 = chest(helper, new BlockPos(6, 1, 1));
		oak.setItem(0, new ItemStack(Items.OAK_LOG, 5));
		diamond.setItem(0, new ItemStack(Items.IRON_INGOT, 5));
		input.setItem(0, new ItemStack(Items.DIAMOND, 10));
		autoSorter(helper);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(input, Items.DIAMOND) == 0 && count(e1, Items.DIAMOND) == 10, "input " + total(input) + ", first gap " + total(e1));
			helper.assertTrue(e2.isEmpty() && e3.isEmpty(), "other empties " + total(e2) + ", " + total(e3));
		});
	}

	/** Auto sort: the overflow of a type goes to the next empty chest in reading order (occupied chests are skipped). */
	@GameTest(maxTicks = 1200)
	public void autoSortOverflowGoesToTheNextEmptyChest(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity full = chest(helper, new BlockPos(2, 1, 1));
		ChestBlockEntity other = chest(helper, new BlockPos(3, 1, 1));
		ChestBlockEntity next = chest(helper, new BlockPos(4, 1, 1));
		ChestBlockEntity far = chest(helper, new BlockPos(7, 1, 3));
		for (int i = 0; i < full.getContainerSize(); i++) full.setItem(i, new ItemStack(Items.ECHO_SHARD, 64));
		other.setItem(0, new ItemStack(Items.DIRT, 1));
		input.setItem(0, new ItemStack(Items.ECHO_SHARD, 20));
		autoSorter(helper);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(input, Items.ECHO_SHARD) == 0 && count(next, Items.ECHO_SHARD) == 20, "input " + total(input) + ", next " + total(next));
			helper.assertTrue(far.isEmpty() && total(other) == 1, "far " + total(far) + ", other " + total(other));
		});
	}

	/** Auto sort: two new types and one empty chest: only one type moves, the other stays in the input. */
	@GameTest(maxTicks = 700)
	public void autoSortOneNewTypePerEmptyChest(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		input.setItem(0, new ItemStack(Items.ECHO_SHARD, 10));
		input.setItem(1, new ItemStack(Items.DIRT, 10));
		CopperGolem golem = autoSorter(helper);
		helper.onEachTick(() -> {
			int held = 0;
			for (ItemStack s : GolemData.get(golem).items) if (!s.isEmpty()) held++;
			helper.assertTrue(held <= 1, "the golem carries two types");
			boolean mixed = count(a, Items.ECHO_SHARD) > 0 && count(a, Items.DIRT) > 0;
			helper.assertTrue(!mixed, "the chest holds both types");
		});
		helper.runAfterDelay(600, () -> {
			boolean shard = count(a, Items.ECHO_SHARD) == 10 && count(input, Items.DIRT) == 10;
			boolean dirt = count(a, Items.DIRT) == 10 && count(input, Items.ECHO_SHARD) == 10;
			helper.assertTrue(shard || dirt, "A shards " + count(a, Items.ECHO_SHARD) + " dirt " + count(a, Items.DIRT) + ", input shards " + count(input, Items.ECHO_SHARD) + " dirt " + count(input, Items.DIRT));
			helper.succeed();
		});
	}

	/** Auto sort: a chest is one group: red dye joins the chest holding blue dye, not a new empty chest. */
	@GameTest(maxTicks = 1200)
	public void autoSortGroupSharesTheChest(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity blue = chest(helper, new BlockPos(6, 1, 1));
		ChestBlockEntity empty = chest(helper, A);
		blue.setItem(0, new ItemStack(Items.DYE.blue(), 5));
		input.setItem(0, new ItemStack(Items.DYE.red(), 10));
		autoSorter(helper);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(input, Items.DYE.red()) == 0 && count(blue, Items.DYE.red()) == 10, "input " + total(input) + ", blue chest " + total(blue));
			helper.assertTrue(empty.isEmpty(), "empty chest got " + total(empty));
		});
	}

	/** Auto sort: two new items of one group and one empty chest: both go into it in one go. */
	@GameTest(maxTicks = 1200)
	public void autoSortNewGroupMovesTogether(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		input.setItem(0, new ItemStack(Items.OAK_SAPLING, 10));
		input.setItem(1, new ItemStack(Items.BIRCH_SAPLING, 10));
		autoSorter(helper);
		helper.succeedWhen(() -> {
			helper.assertTrue(total(input) == 0, "input still has " + total(input));
			helper.assertTrue(count(a, Items.OAK_SAPLING) == 10 && count(a, Items.BIRCH_SAPLING) == 10, "A " + total(a));
		});
	}

	/** Auto sort: an ungrouped new type (dirt) does not enter a chest holding an item of another group (cobblestone). */
	@GameTest(maxTicks = 400)
	public void autoSortUngroupedTypeStaysOut(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity cobble = chest(helper, A);
		cobble.setItem(0, new ItemStack(Items.COBBLESTONE, 5));
		input.setItem(0, new ItemStack(Items.DIRT, 10));
		autoSorter(helper);
		helper.runAfterDelay(300, () -> {
			helper.assertTrue(count(input, Items.DIRT) == 10 && total(cobble) == 5, "input " + total(input) + ", cobble chest " + total(cobble));
			helper.succeed();
		});
	}

	/** Auto sort: when the group's chest is full, the overflow goes to the first empty chest after the group's last chest. */
	@GameTest(maxTicks = 1200)
	public void autoSortGroupOverflowGoesToTheNextEmptyChest(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity full = chest(helper, new BlockPos(2, 1, 1));
		ChestBlockEntity other = chest(helper, new BlockPos(3, 1, 1));
		ChestBlockEntity next = chest(helper, new BlockPos(4, 1, 1));
		ChestBlockEntity far = chest(helper, new BlockPos(7, 1, 3));
		for (int i = 0; i < full.getContainerSize(); i++) full.setItem(i, new ItemStack(Items.DYE.blue(), 64));
		other.setItem(0, new ItemStack(Items.DIRT, 1));
		input.setItem(0, new ItemStack(Items.DYE.red(), 20));
		autoSorter(helper);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(input, Items.DYE.red()) == 0 && count(next, Items.DYE.red()) == 20, "input " + total(input) + ", next " + total(next));
			helper.assertTrue(far.isEmpty() && total(other) == 1, "far " + total(far) + ", other " + total(other));
		});
	}

	/** A sorter without assignments (also an old vanilla Chest Sorter save) idles with the usual "missing assignment" status. */
	@GameTest(maxTicks = 200)
	public void unassignedSorterIdles(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		Profession p = Professions.get(ChestSorterProfession.ID);
		helper.runAfterDelay(100, () -> {
			GolemData data = GolemData.get(golem);
			helper.assertTrue(ProfessionStatus.doing(helper.getLevel(), golem, data, p).equals("Waiting for targets"), ProfessionStatus.doing(helper.getLevel(), golem, data, p));
			helper.assertTrue(ProfessionStatus.next(golem, data, p).equals("Next: set Assign Input Chest"), ProfessionStatus.next(golem, data, p));
			helper.assertTrue(count(input, Items.COBBLESTONE) == 10 && golem.getMainHandItem().isEmpty(), "nothing moved");
			helper.succeed();
		});
	}

	/**
	 * Cobblestone goes to the chest that holds cobblestone; dirt (held nowhere) stays in the input and the empty chest
	 * stays empty. The golem may be a
	 * former Transporter (profession switch with navigation active).
	 */
	@GameTest(maxTicks = 1200)
	public void sortsOnlyIntoHoldingChests(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 30));
		input.setItem(1, new ItemStack(Items.DIRT, 20));
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 4));
		GolemService.changeProfession(helper.getLevel(), golem, TransporterProfession.ID);
		golem.getNavigation().moveTo(golem.getX(), golem.getY(), golem.getZ() + 1, 1.0);
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		GolemData.save(golem, data);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(input, Items.COBBLESTONE) == 0 && count(input, Items.DIRT) == 20, "input: " + count(input, Items.COBBLESTONE) + " cobblestone, " + count(input, Items.DIRT) + " dirt");
			helper.assertTrue(count(a, Items.COBBLESTONE) == 31 && count(a, Items.DIRT) == 0, "A: " + count(a, Items.COBBLESTONE) + " cobblestone, " + count(a, Items.DIRT) + " dirt");
			helper.assertTrue(b.isEmpty(), "B must stay empty: " + total(b));
			helper.assertTrue(golem.getMainHandItem().isEmpty() && carried(golem, Items.COBBLESTONE) == 0 && carried(golem, Items.DIRT) == 0, "golem still carries something");
		});
	}

	/**
	 * What no area chest can take stays in the input chest and is never picked up (checked every tick); the sticks that
	 * A holds are moved. B holds only another type and is skipped for both.
	 */
	@GameTest(maxTicks = 700)
	public void unplaceableItemsStayInTheInput(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		input.setItem(0, new ItemStack(Items.ECHO_SHARD, 10));
		input.setItem(1, new ItemStack(Items.STICK, 5));
		a.setItem(0, new ItemStack(Items.STICK, 1));
		b.setItem(0, new ItemStack(Items.APPLE, 1));
		CopperGolem golem = sorter(helper);
		helper.onEachTick(() -> {
			helper.assertTrue(carried(golem, Items.ECHO_SHARD) == 0 && !golem.getMainHandItem().is(Items.ECHO_SHARD), "the golem took an unplaceable item");
			helper.assertTrue(count(a, Items.ECHO_SHARD) == 0 && count(b, Items.ECHO_SHARD) == 0, "an unplaceable item was put somewhere");
		});
		helper.runAfterDelay(600, () -> {
			helper.assertTrue(count(a, Items.STICK) == 6 && count(input, Items.STICK) == 0, "sticks: A " + count(a, Items.STICK) + ", input " + count(input, Items.STICK));
			helper.assertTrue(count(input, Items.ECHO_SHARD) == 10, "echo shards in the input: " + count(input, Items.ECHO_SHARD));
			helper.assertTrue(b.getItem(0).is(Items.APPLE) && total(b) == 1, "B changed");
			helper.succeed();
		});
	}

	/** Takes at most what fits: A holds cobblestone with 4 slots of room, so only 4 leave the input; A is the only chest. */
	@GameTest(maxTicks = 700)
	public void takesOnlyWhatFits(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 60));
		for (int i = 1; i < a.getContainerSize(); i++) a.setItem(i, new ItemStack(Items.STONE, 64));
		CopperGolem golem = sorter(helper);
		helper.onEachTick(() -> helper.assertTrue(carried(golem, Items.COBBLESTONE) <= 4, "the golem carries " + carried(golem, Items.COBBLESTONE)));
		helper.runAfterDelay(500, () -> {
			helper.assertTrue(a.getItem(0).getCount() == 64 && input.getItem(0).getCount() == 16, "A " + a.getItem(0).getCount() + ", input " + input.getItem(0).getCount());
			helper.assertTrue(carried(golem, Items.COBBLESTONE) == 0, "carry not empty");
			helper.succeed();
		});
	}

	/** A full chest is skipped: the overflow stays in the input, an empty chest and one of other items are never used. */
	@GameTest(maxTicks = 700)
	public void overflowStaysInTheInput(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		BlockPos cPos = new BlockPos(4, 1, 2);
		ChestBlockEntity c = chest(helper, cPos);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 60));
		for (int i = 1; i < a.getContainerSize(); i++) a.setItem(i, new ItemStack(Items.STONE, 64));
		c.setItem(0, new ItemStack(Items.APPLE, 1));
		sorter(helper);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(input, Items.COBBLESTONE) == 16 && a.getItem(0).getCount() == 64 && b.isEmpty() && count(c, Items.COBBLESTONE) == 0,
				"input " + total(input) + ", A " + a.getItem(0).getCount() + ", B " + total(b) + ", C " + count(c, Items.COBBLESTONE));
		});
	}

	/** A chest that once held the item and was emptied still takes it; after the memory is cleared it no longer does. */
	@GameTest(maxTicks = 600)
	public void rememberedItemsKeepAnEmptiedChestATarget(GameTestHelper helper) {
		rememberedRun(helper, false);
	}

	@GameTest(maxTicks = 600)
	public void clearedMemoryForgetsTheEmptiedChest(GameTestHelper helper) {
		rememberedRun(helper, true);
	}

	private static void rememberedRun(GameTestHelper helper, boolean clear) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		CopperGolem golem = sorter(helper);
		GolemData on = GolemData.get(golem);
		on.rememberItems = true;
		GolemData.save(golem, on);
		helper.runAfterDelay(60, () -> {
			a.clearContent();
			if (clear) {
				GolemData data = GolemData.get(golem);
				data.seenItems.clear();
				GolemData.save(golem, data);
			}
			input.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		});
		if (clear) {
			helper.runAfterDelay(300, () -> {
				helper.assertTrue(count(input, Items.COBBLESTONE) == 10 && a.isEmpty(), "input " + count(input, Items.COBBLESTONE) + ", A " + total(a));
				helper.succeed();
			});
		} else {
			helper.succeedWhen(() -> helper.assertTrue(input.isEmpty() && count(a, Items.COBBLESTONE) == 10, "input " + total(input) + ", A " + count(a, Items.COBBLESTONE)));
		}
	}

	/** Remember items off (the default): an emptied chest is not a target and nothing is recorded. */
	@GameTest(maxTicks = 600)
	public void rememberOffRecordsAndUsesNothing(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		CopperGolem golem = sorter(helper);
		helper.runAfterDelay(60, () -> {
			a.clearContent();
			input.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		});
		helper.runAfterDelay(300, () -> {
			helper.assertTrue(count(input, Items.COBBLESTONE) == 10 && a.isEmpty(), "input " + count(input, Items.COBBLESTONE) + ", A " + total(a));
			helper.assertTrue(GolemData.get(golem).seenItems.isEmpty(), "recorded " + GolemData.get(golem).seenItems);
			helper.succeed();
		});
	}

	/** Chests outside the area are never used, even when they already hold the item. */
	@GameTest(maxTicks = 500)
	public void chestsOutsideTheAreaAreIgnored(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity outside = chest(helper, new BlockPos(6, 1, 6));
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		outside.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		sorter(helper);
		helper.runAfterDelay(300, () -> {
			helper.assertTrue(count(input, Items.COBBLESTONE) == 10 && count(outside, Items.COBBLESTONE) == 1, "input " + count(input, Items.COBBLESTONE) + ", outside " + count(outside, Items.COBBLESTONE));
			helper.succeed();
		});
	}

	/** Keep layout (taking): 1 stays in each input slot; (storing): merged into the existing stack, never an empty slot. */
	@GameTest(maxTicks = 1200)
	public void keepsLayout(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		input.setItem(1, new ItemStack(Items.COBBLESTONE, 10));
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		CopperGolem golem = sorter(helper, true, true);
		helper.succeedWhen(() -> {
			helper.assertTrue(carried(golem, Items.COBBLESTONE) == 0 && a.getItem(0).getCount() == 10 && input.getItem(0).getCount() == 1 && input.getItem(1).getCount() == 1,
				"A " + a.getItem(0) + ", input " + input.getItem(0) + "/" + input.getItem(1));
			for (int i = 1; i < a.getContainerSize(); i++) helper.assertTrue(a.getItem(i).isEmpty(), "A slot " + i + " must stay empty: " + a.getItem(i));
		});
	}

	/** Keep layout (storing): an empty chest is never filled for a stackable item, so it is not placeable and stays in the input. */
	@GameTest(maxTicks = 600)
	public void keepLayoutNeverFillsEmptyChest(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity b = chest(helper, B);
		input.setItem(0, new ItemStack(Items.ECHO_SHARD, 10));
		sorter(helper, false, true);
		helper.runAfterDelay(300, () -> {
			helper.assertTrue(count(input, Items.ECHO_SHARD) == 10 && b.isEmpty(), "input " + count(input, Items.ECHO_SHARD) + ", B " + total(b));
			helper.succeed();
		});
	}

	/** One input slot, chest A holding {@code held}; runs the sorter with grouping {@code group}. */
	private static void groupRun(GameTestHelper helper, boolean group, Item moved, Item held, boolean expectMoved) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		input.setItem(0, new ItemStack(moved, 10));
		a.setItem(0, new ItemStack(held, 1));
		CopperGolem golem = sorter(helper);
		GolemData data = GolemData.get(golem);
		data.groupSimilar = group;
		GolemData.save(golem, data);
		if (expectMoved) {
			helper.succeedWhen(() -> helper.assertTrue(input.isEmpty() && count(a, moved) == 10, "input " + total(input) + ", A " + count(a, moved)));
		} else {
			helper.runAfterDelay(300, () -> {
				helper.assertTrue(count(input, moved) == 10 && count(a, moved) == 0, "input " + count(input, moved) + ", A " + count(a, moved));
				helper.succeed();
			});
		}
	}

	/** Group similar items off (default): an oak sapling does not go into a chest holding only a birch sapling. */
	@GameTest(maxTicks = 600)
	public void groupOffKeepsTheExactItemRule(GameTestHelper helper) {
		groupRun(helper, false, Items.OAK_SAPLING, Items.BIRCH_SAPLING, false);
	}

	/** Group similar items on: the oak sapling goes into the chest holding a birch sapling. */
	@GameTest(maxTicks = 1200)
	public void groupOnPlacesSimilarItems(GameTestHelper helper) {
		groupRun(helper, true, Items.OAK_SAPLING, Items.BIRCH_SAPLING, true);
	}

	/** Grouping on, but dirt is in no group: the exact rule still applies (no move into a chest holding cobblestone). */
	@GameTest(maxTicks = 600)
	public void groupOnItemWithoutGroupUsesTheExactRule(GameTestHelper helper) {
		groupRun(helper, true, Items.DIRT, Items.COBBLESTONE, false);
	}

	/** A hand-list group: ancient debris goes into a chest holding an iron ingot. */
	@GameTest(maxTicks = 1200)
	public void groupOnHandListAncientDebrisWithIronIngot(GameTestHelper helper) {
		groupRun(helper, true, Items.ANCIENT_DEBRIS, Items.IRON_INGOT, true);
	}

	/** Path predicates have no false positives: the spyglass is no glass, every stained glass and pane is, and every music disc is. */
	@GameTest
	public void groupPathPredicatesHaveNoFalsePositives(GameTestHelper helper) {
		ItemStack glass = new ItemStack(Items.GLASS);
		helper.assertTrue(!com.coppergolemsrevamped.profession.chest_sorter.ItemGroups.similar(new ItemStack(Items.SPYGLASS), glass), "spyglass grouped with glass");
		helper.assertTrue(com.coppergolemsrevamped.profession.chest_sorter.ItemGroups.similar(new ItemStack(Items.TINTED_GLASS), glass), "tinted glass not glass");
		helper.assertTrue(com.coppergolemsrevamped.profession.chest_sorter.ItemGroups.similar(new ItemStack(Items.STAINED_GLASS.red()), glass), "stained glass not glass");
		helper.assertTrue(com.coppergolemsrevamped.profession.chest_sorter.ItemGroups.similar(new ItemStack(Items.STAINED_GLASS_PANE.red()), new ItemStack(Items.GLASS_PANE)), "panes not grouped");
		helper.assertTrue(!com.coppergolemsrevamped.profession.chest_sorter.ItemGroups.similar(new ItemStack(Items.GLASS_BOTTLE), glass), "bottle grouped with glass");
		helper.succeed();
	}

	/** Remembered items count for the group too: a chest that held a birch sapling and was emptied takes an oak sapling. */
	@GameTest(maxTicks = 1200)
	public void groupOnUsesRememberedItems(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		a.setItem(0, new ItemStack(Items.BIRCH_SAPLING, 1));
		CopperGolem golem = sorter(helper);
		GolemData data = GolemData.get(golem);
		data.groupSimilar = true;
		data.rememberItems = true;
		GolemData.save(golem, data);
		helper.runAfterDelay(60, () -> {
			a.clearContent();
			input.setItem(0, new ItemStack(Items.OAK_SAPLING, 10));
		});
		helper.succeedWhen(() -> helper.assertTrue(input.isEmpty() && count(a, Items.OAK_SAPLING) == 10, "input " + total(input) + ", A " + count(a, Items.OAK_SAPLING)));
	}

	/**
	 * Stack vertically: {@code lowPos} holds a full cobblestone chest, {@code otherPos} is an empty chest (never seen with
	 * cobblestone); 20 cobblestone wait in the input.
	 */
	private static void stackRun(GameTestHelper helper, boolean stack, BlockPos lowPos, BlockPos otherPos, boolean expectMoved) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity low = chest(helper, lowPos);
		ChestBlockEntity other = chest(helper, otherPos);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		for (int i = 0; i < low.getContainerSize(); i++) low.setItem(i, new ItemStack(i == 0 ? Items.COBBLESTONE : Items.STONE, 64));
		CopperGolem golem = sorter(helper);
		GolemData data = GolemData.get(golem);
		data.stackVertically = stack;
		GolemData.save(golem, data);
		if (expectMoved) {
			helper.succeedWhen(() -> helper.assertTrue(input.isEmpty() && count(other, Items.COBBLESTONE) == 20, "input " + total(input) + ", other " + count(other, Items.COBBLESTONE)));
		} else {
			helper.runAfterDelay(300, () -> {
				helper.assertTrue(count(input, Items.COBBLESTONE) == 20 && other.isEmpty(), "input " + count(input, Items.COBBLESTONE) + ", other " + total(other));
				helper.succeed();
			});
		}
	}

	/** Stack vertically off (default): the empty chest above a full cobblestone chest gets nothing; the cobblestone stays in the input. */
	@GameTest(maxTicks = 600)
	public void stackOffIgnoresTheChestAbove(GameTestHelper helper) {
		stackRun(helper, false, new BlockPos(4, 1, 2), new BlockPos(4, 2, 2), false);
	}

	/** Stack vertically on: the overflow of a full chest goes into the empty chest directly above. */
	@GameTest(maxTicks = 1200)
	public void stackOnOverflowGoesToTheChestAbove(GameTestHelper helper) {
		stackRun(helper, true, new BlockPos(4, 1, 2), new BlockPos(4, 2, 2), true);
	}

	/** Stack vertically on: and to the empty chest directly below. */
	@GameTest(maxTicks = 1200)
	public void stackOnOverflowGoesToTheChestBelow(GameTestHelper helper) {
		stackRun(helper, true, new BlockPos(4, 2, 2), new BlockPos(4, 1, 2), true);
	}

	/** Stack vertically on: a chest with a one-block gap (full one at y 2, empty one at y 0) is no part of the stack. */
	@GameTest(maxTicks = 600)
	public void stackOnGapBreaksTheStack(GameTestHelper helper) {
		stackRun(helper, true, new BlockPos(4, 2, 2), new BlockPos(4, 0, 2), false);
	}

	/** Stack vertically on: a chest that only remembers cobblestone makes its neighbour above a target. */
	@GameTest(maxTicks = 1200)
	public void stackOnSharesRememberedItems(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity low = chest(helper, new BlockPos(4, 1, 2));
		ChestBlockEntity high = chest(helper, new BlockPos(4, 2, 2));
		low.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		CopperGolem golem = sorter(helper);
		GolemData data = GolemData.get(golem);
		data.stackVertically = true;
		data.rememberItems = true;
		GolemData.save(golem, data);
		helper.runAfterDelay(60, () -> {
			low.clearContent(); // cobblestone is only remembered now
			for (int i = 0; i < low.getContainerSize(); i++) low.setItem(i, new ItemStack(Items.STONE, 64));
			input.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		});
		helper.succeedWhen(() -> helper.assertTrue(input.isEmpty() && count(high, Items.COBBLESTONE) == 10, "input " + total(input) + ", high " + count(high, Items.COBBLESTONE)));
	}

	/** Unstackable items keep the "holds the same item" rule under Keep layout: the axe goes to the chest with an axe, not the nearer one with free slots. */
	@GameTest(maxTicks = 1200)
	public void unstackableGoesToChestHoldingIt(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity other = chest(helper, A);
		ChestBlockEntity same = chest(helper, B);
		input.setItem(0, new ItemStack(Items.IRON_AXE));
		other.setItem(0, new ItemStack(Items.STICK, 1));
		same.setItem(0, new ItemStack(Items.IRON_AXE));
		sorter(helper, true, true);
		helper.onEachTick(() -> helper.assertTrue(count(other, Items.IRON_AXE) == 0, "axe put into the chest without an axe"));
		helper.succeedWhen(() -> helper.assertTrue(input.isEmpty() && count(same, Items.IRON_AXE) == 2, "input " + total(input) + ", axes " + count(same, Items.IRON_AXE)));
	}

	/**
	 * The sorter's transfer limit, twice the Transporter's (32 items per 5 ticks, take and insert together): no tick moves
	 * more than 32 items in or out of a chest, nothing is lost, and 256 items (512 counted moves) take at least 75 ticks.
	 */
	@GameTest(maxTicks = 1500)
	public void movesAtTheTransferLimit(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		for (int i = 0; i < 4; i++) input.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		CopperGolem golem = sorter(helper);
		long start = helper.getLevel().getGameTime();
		int[] prev = {total(input), total(a)};
		helper.onEachTick(() -> {
			int ti = total(input), ta = total(a);
			helper.assertTrue(prev[0] - ti <= 32 && ta - prev[1] <= 32, "a tick moved more than 32 items");
			prev[0] = ti;
			prev[1] = ta;
			helper.assertTrue(ti + ta + carried(golem, Items.COBBLESTONE) == 257, "items lost or duplicated");
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(count(a, Items.COBBLESTONE) == 257, "A holds " + count(a, Items.COBBLESTONE));
			helper.assertTrue(helper.getLevel().getGameTime() - start >= 75, "too fast: " + (helper.getLevel().getGameTime() - start));
		});
	}
}

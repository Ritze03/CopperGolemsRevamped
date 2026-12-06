package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;

import java.util.Map;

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
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/** Reordering (superdoc/features/storage-plan.md, Reorder): Auto sort moves items lying in the wrong planned chest when the input holds nothing placeable. */
public class ReorderTest {
	private static final BlockPos INPUT = new BlockPos(1, 1, 5);
	private static final BlockPos A = new BlockPos(3, 1, 1);
	private static final BlockPos B = new BlockPos(6, 1, 1);
	private static final BlockPos C = new BlockPos(4, 1, 3);
	private static final BlockPos D = new BlockPos(7, 1, 2);

	private static final int STONE = StoragePlanData.code(0, 0);
	private static final int COBBLE = StoragePlanData.code(0, 1);
	private static final int DIRT = StoragePlanData.code(3, 0);
	private static final int OVER = StoragePlanData.code(StorageCategories.OVERFLOW, 0);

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

	private static int carried(CopperGolem golem) {
		int n = 0;
		for (ItemStack s : GolemData.get(golem).items) n += s.getCount();
		return n;
	}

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

	/** A stack in a chest of another category moves to the chest the plan gives it, when the input is empty. */
	@GameTest(maxTicks = 1200)
	public void wrongCategoryStackMovesToItsChest(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		a.setItem(1, new ItemStack(Items.STONE, 5));
		planned(helper, Map.of(A, STONE, B, DIRT, C, OVER));
		helper.succeedWhen(() -> {
			helper.assertTrue(count(b, Items.DIRT) == 10 && count(a, Items.DIRT) == 0, "dirt: A " + count(a, Items.DIRT) + ", B " + count(b, Items.DIRT));
			helper.assertTrue(count(a, Items.STONE) == 5 && c.isEmpty(), "stone stays in A: " + count(a, Items.STONE) + ", C " + total(c));
		});
	}

	/** While the input holds something the golem can place, no reorder trip is made. */
	@GameTest(maxTicks = 1500)
	public void inputHasPriorityOverReordering(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		for (int i = 0; i < 4; i++) input.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
		planned(helper, Map.of(A, STONE, B, DIRT, C, COBBLE));
		helper.onEachTick(() -> {
			if (!input.isEmpty()) helper.assertTrue(count(a, Items.DIRT) == 10 && count(b, Items.DIRT) == 0, "reordered while the input still held items");
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(input.isEmpty() && count(c, Items.COBBLESTONE) == 256, "input sorted: C " + count(c, Items.COBBLESTONE));
			helper.assertTrue(count(b, Items.DIRT) == 10 && count(a, Items.DIRT) == 0, "then the dirt moved: B " + count(b, Items.DIRT));
		});
	}

	/** Right category, wrong sub-category: moves into its own sub chest when that has room. */
	@GameTest(maxTicks = 1200)
	public void wrongSubCategoryMovesWhenItsSubHasRoom(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		a.setItem(1, new ItemStack(Items.STONE, 20));
		planned(helper, Map.of(A, STONE, B, COBBLE));
		helper.succeedWhen(() -> {
			helper.assertTrue(count(b, Items.COBBLESTONE) == 20 && count(a, Items.COBBLESTONE) == 0, "cobblestone: A " + count(a, Items.COBBLESTONE) + ", B " + count(b, Items.COBBLESTONE));
			helper.assertTrue(count(a, Items.STONE) == 20, "stone stays in its sub chest");
		});
	}

	/** An item with no target with room stays put (also a wrong-sub one whose sub is full); nothing is carried, nothing pings between chests. */
	@GameTest(maxTicks = 700)
	public void itemWithoutTargetStaysAndDoesNotPingPong(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		ChestBlockEntity d = chest(helper, D);
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		a.setItem(1, new ItemStack(Items.COBBLESTONE, 10));
		fill(b, Items.GRAVEL);
		fill(c, Items.DIAMOND);
		fill(d, Items.COBBLESTONE);
		CopperGolem golem = planned(helper, Map.of(A, STONE, B, DIRT, C, OVER, D, COBBLE));
		helper.onEachTick(() -> helper.assertTrue(carried(golem) == 0, "the golem picked something up"));
		helper.runAfterDelay(600, () -> {
			helper.assertTrue(count(a, Items.DIRT) == 10 && count(a, Items.COBBLESTONE) == 10, "A: dirt " + count(a, Items.DIRT) + ", cobblestone " + count(a, Items.COBBLESTONE));
			helper.assertTrue(count(b, Items.DIRT) == 0 && count(c, Items.DIRT) == 0, "nothing moved elsewhere");
			helper.succeed();
		});
	}

	/** Overflow drains back: an item of a category that has room again leaves the Overflow chest. */
	@GameTest(maxTicks = 1200)
	public void overflowDrainsBackIntoItsCategory(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity c = chest(helper, C);
		c.setItem(0, new ItemStack(Items.COBBLESTONE, 12));
		c.setItem(1, new ItemStack(Items.DIAMOND, 3));
		planned(helper, Map.of(A, COBBLE, C, OVER));
		helper.succeedWhen(() -> {
			helper.assertTrue(count(a, Items.COBBLESTONE) == 12 && count(c, Items.COBBLESTONE) == 0, "cobblestone: A " + count(a, Items.COBBLESTONE) + ", C " + count(c, Items.COBBLESTONE));
			helper.assertTrue(count(c, Items.DIAMOND) == 3, "the diamonds stay in Overflow");
		});
	}

	/** The target fills while the golem walks: what it cannot deliver goes back to the source chest, nothing is lost. */
	@GameTest(maxTicks = 1500)
	public void noItemLossWhenTheTargetFillsMidTrip(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.DIRT, 30));
		CopperGolem golem = planned(helper, Map.of(A, STONE, B, DIRT, C, OVER));
		boolean[] filled = {false};
		helper.onEachTick(() -> {
			if (!filled[0] && carried(golem) > 0) {
				filled[0] = true;
				fill(b, Items.GRAVEL);
				fill(c, Items.DIAMOND);
			}
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(filled[0], "the golem never picked the dirt up");
			helper.assertTrue(count(a, Items.DIRT) == 30 && carried(golem) == 0, "dirt back in A: " + count(a, Items.DIRT) + ", carried " + carried(golem));
			helper.assertTrue(count(b, Items.DIRT) == 0 && count(c, Items.DIRT) == 0, "nothing dropped into the full chests");
		});
	}

	/** {@code misplacedStacks} counts the stacks that could move; those with nowhere to go are not counted. */
	@GameTest(maxTicks = 1200)
	public void counterCountsMovableStacks(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		a.setItem(1, new ItemStack(Items.OAK_PLANKS, 10));
		a.setItem(2, new ItemStack(Items.STONE, 10));
		CopperGolem golem = planned(helper, Map.of(A, STONE, B, DIRT));
		int first = StoragePlan.misplacedStacks(helper.getLevel(), golem);
		helper.assertTrue(first == 1, "count " + first);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(b, Items.DIRT) == 10, "dirt moved");
			helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), golem) == 0, "count after " + StoragePlan.misplacedStacks(helper.getLevel(), golem));
		});
	}

	/** A changed layout: the plan swaps two chests' categories and the golem swaps their contents. */
	@GameTest(maxTicks = 2000)
	public void changedLayoutMovesItemsToTheNewChests(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		b.setItem(0, new ItemStack(Items.STONE, 10));
		CopperGolem golem = planned(helper, Map.of(A, DIRT, B, STONE));
		boolean[] changed = {false};
		helper.runAfterDelay(100, () -> {
			helper.assertTrue(count(a, Items.DIRT) == 10 && count(b, Items.STONE) == 10, "all in place: nothing moves");
			GolemData data = GolemData.get(golem);
			data.storage.plan.put(helper.absolutePos(A).asLong(), STONE);
			data.storage.plan.put(helper.absolutePos(B).asLong(), DIRT);
			GolemData.save(golem, data);
			changed[0] = true;
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(changed[0], "waiting for the new layout");
			helper.assertTrue(count(b, Items.DIRT) == 10 && count(a, Items.STONE) == 10 && total(a) == 10 && total(b) == 10, "A " + total(a) + ", B " + total(b));
		});
	}

	/** H1: the picked target fills mid-trip and the only other chest is not better than the source: the carry goes back, no endless loop. */
	@GameTest(maxTicks = 1500)
	public void carryDoesNotLoopWhenTheTargetFills(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		a.setItem(1, new ItemStack(Items.STONE, 20));
		CopperGolem golem = planned(helper, Map.of(A, STONE, B, COBBLE, C, OVER));
		boolean[] filled = {false};
		helper.onEachTick(() -> {
			if (!filled[0] && carried(golem) > 0) {
				filled[0] = true;
				fill(b, Items.GRAVEL);
			}
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(filled[0], "the golem never picked the cobblestone up");
			helper.assertTrue(carried(golem) == 0 && count(a, Items.COBBLESTONE) == 20 && c.isEmpty(), "A " + count(a, Items.COBBLESTONE) + ", carried " + carried(golem) + ", C " + total(c));
		});
	}

	/** M1: the source is full again when the golem comes back: the input takes the carry instead of retrying forever. */
	@GameTest(maxTicks = 1500)
	public void fullSourceFallsBackToTheInput(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		CopperGolem golem = planned(helper, Map.of(A, STONE, B, COBBLE));
		boolean[] filled = {false};
		helper.onEachTick(() -> {
			if (!filled[0] && carried(golem) > 0) {
				filled[0] = true;
				fill(b, Items.GRAVEL);
				for (int i = 0; i < a.getContainerSize(); i++) if (a.getItem(i).isEmpty()) a.setItem(i, new ItemStack(Items.GRAVEL, 64));
			}
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(filled[0], "the golem never picked the cobblestone up");
			helper.assertTrue(carried(golem) == 0 && count(input, Items.COBBLESTONE) == 20, "input " + count(input, Items.COBBLESTONE) + ", carried " + carried(golem));
		});
	}

	/** M2: Keep layout (taking) leaves 1 per slot, so a stack of 1 cannot move: it is not counted and the golem does not go for it. */
	@GameTest(maxTicks = 500)
	public void untakeableStackIsNotReordered(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.DIRT, 1));
		CopperGolem golem = planned(helper, Map.of(A, STONE, B, DIRT));
		GolemData data = GolemData.get(golem);
		data.keepLayoutTake = true;
		GolemData.save(golem, data);
		helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), golem) == 0, "counted a stack that cannot be taken");
		helper.onEachTick(() -> helper.assertTrue(carried(golem) == 0, "the golem picked something up"));
		helper.runAfterDelay(300, () -> {
			helper.assertTrue(count(a, Items.DIRT) == 1 && b.isEmpty(), "dirt moved");
			helper.succeed();
		});
	}

	/** M4: chests inside another Auto-sort golem's area are not reordered (two plans would fight); the counter ignores them too. */
	@GameTest(maxTicks = 100)
	public void otherAutoSortAreasAreLeftAlone(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		chest(helper, B);
		chest(helper, new BlockPos(5, 1, 6));
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		CopperGolem golem = planned(helper, Map.of(A, STONE, B, DIRT));
		helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), golem) == 1, "without the other golem: " + StoragePlan.misplacedStacks(helper.getLevel(), golem));
		CopperGolem other = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(5, 1, 7));
		GolemService.changeProfession(helper.getLevel(), other, ChestSorterProfession.ID);
		GolemData od = GolemData.get(other);
		od.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(new BlockPos(5, 1, 6)));
		od.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 0)));
		od.assignments.put("area_b", helper.absolutePos(new BlockPos(6, 0, 2)));
		od.autoSort = true;
		GolemData.save(other, od);
		com.coppergolemsrevamped.profession.chest_sorter.AutoSorters.refresh(helper.getLevel(), other, od); // normally done by its tick
		StoragePlan.invalidate(golem);
		helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), golem) == 0, "with the other golem: " + StoragePlan.misplacedStacks(helper.getLevel(), golem));
		helper.succeed();
	}

	/** preview() gives the plan replan() would make and applies nothing; invalidate() drops the cached view. */
	@GameTest(maxTicks = 100)
	public void previewAppliesNothingAndInvalidateDropsTheCache(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		chest(helper, C);
		CopperGolem golem = planned(helper, Map.of(A, STONE, B, STONE, C, STONE));
		StoragePlan.View v = StoragePlan.get(helper.getLevel(), golem);
		Map<Long, Integer> before = new java.util.HashMap<>(GolemData.get(golem).storage.plan);
		StoragePlan.Preview p = StoragePlan.preview(helper.getLevel(), golem);
		helper.assertTrue(p != null && p.data().plan.size() == 3 && p.data().plan.containsKey(helper.absolutePos(A).asLong()) && p.data().plan.containsKey(helper.absolutePos(C).asLong()), "preview " + p);
		int sum = 0;
		for (int n : p.categoryChests()) sum += n;
		helper.assertTrue(sum == 3 && p.data() != GolemData.get(golem).storage, "category counts " + sum);
		helper.assertTrue(before.equals(GolemData.get(golem).storage.plan), "the stored plan changed");
		helper.assertTrue(v == StoragePlan.get(helper.getLevel(), golem), "view still cached");
		StoragePlan.invalidate(golem);
		helper.assertTrue(v != StoragePlan.get(helper.getLevel(), golem), "view rebuilt after invalidate");
		helper.succeed();
	}

	/** apply() installs a preview while the chests and anchor are unchanged, and refuses once a chest came or went. */
	@GameTest(maxTicks = 100)
	public void applyInstallsAPreviewOnlyWhileTheAreaIsUnchanged(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		CopperGolem golem = planned(helper, Map.of(A, OVER, B, OVER));
		StoragePlan.get(helper.getLevel(), golem);
		StoragePlan.Preview p = StoragePlan.preview(helper.getLevel(), golem);
		helper.assertTrue(p != null, "no preview");
		helper.assertTrue(StoragePlan.apply(helper.getLevel(), golem, p), "apply refused an unchanged area");
		helper.assertTrue(GolemData.get(golem).storage.plan.equals(p.data().plan), "plan not installed");
		chest(helper, C);
		helper.assertTrue(!StoragePlan.apply(helper.getLevel(), golem, p), "apply accepted a preview of another chest set");
		helper.succeed();
	}

	/** An edit (paint, setting) between preview and apply makes the preview stale: apply refuses. */
	@GameTest(maxTicks = 100)
	public void applyRefusesAfterAnEditSincePreview(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		CopperGolem golem = planned(helper, Map.of(A, OVER, B, OVER));
		StoragePlan.get(helper.getLevel(), golem);
		StoragePlan.Preview p = StoragePlan.preview(helper.getLevel(), golem);
		helper.assertTrue(p != null, "no preview");
		helper.assertTrue(StoragePlan.paint(helper.getLevel(), golem, helper.absolutePos(A), 3), "paint");
		helper.assertTrue(!StoragePlan.apply(helper.getLevel(), golem, p), "apply overwrote the paint");
		StoragePlan.Preview q = StoragePlan.preview(helper.getLevel(), golem);
		StoragePlan.setEven(helper.getLevel(), golem, false);
		helper.assertTrue(!StoragePlan.apply(helper.getLevel(), golem, q), "apply installed a plan from old settings");
		helper.assertTrue(StoragePlan.apply(helper.getLevel(), golem, StoragePlan.preview(helper.getLevel(), golem)), "a fresh preview applies");
		helper.succeed();
	}

	/** StoragePlanData.copy() is deep and keeps the runtime missing map. */
	@GameTest
	public void planDataCopyIsDeep(GameTestHelper helper) {
		StoragePlanData d = new StoragePlanData();
		d.plan.put(5L, STONE);
		d.painted.put(5L, 0);
		d.missing.put(7L, 99L);
		d.multipliers[2] = 4f;
		d.anchor = new long[] {1, 2, 3};
		StoragePlanData c = d.copy();
		d.plan.put(6L, DIRT);
		d.multipliers[2] = 1f;
		d.anchor[0] = 9;
		helper.assertTrue(c.plan.size() == 1 && c.painted.get(5L) == 0 && c.missing.get(7L) == 99L && c.multipliers[2] == 4f && c.anchor[0] == 1, "copy shares state");
		helper.succeed();
	}

	/** Batch paint/unpaint: one call, a result reason, all or nothing; countPresent counts chests of the area; BlockView carries the planner's geometry. */
	@GameTest(maxTicks = 100)
	public void batchPaintResultsCountPresentAndGeometry(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		chest(helper, C);
		CopperGolem golem = planned(helper, Map.of(A, OVER, B, OVER, C, OVER));
		var level = helper.getLevel();
		BlockPos a = helper.absolutePos(A), b = helper.absolutePos(B), outside = helper.absolutePos(new BlockPos(0, 1, 0));
		helper.assertTrue(StoragePlan.countPresent(level, golem, java.util.List.of(a, b, outside)) == 2, "countPresent");
		helper.assertTrue(StoragePlan.paint(level, golem, java.util.List.of(a, outside), 3) == StoragePlan.EditResult.NOT_IN_AREA, "outside chest not refused");
		helper.assertTrue(GolemData.get(golem).storage.painted.isEmpty(), "partial paint applied");
		helper.assertTrue(StoragePlan.paint(level, golem, java.util.List.of(a, b), 99) == StoragePlan.EditResult.BAD_CATEGORY, "bad category");
		helper.assertTrue(StoragePlan.paint(level, golem, java.util.List.of(a, b), 3) == StoragePlan.EditResult.OK, "batch paint");
		helper.assertTrue(GolemData.get(golem).storage.painted.size() == 2 && StoragePlanData.catOf(GolemData.get(golem).storage.plan.get(a.asLong())) == 3, "painted");
		StoragePlan.View v = StoragePlan.get(level, golem);
		helper.assertTrue(v.blocks().size() >= 1 && v.blocks().get(0).chests().get(0).unit() >= 0 && (v.blocks().get(0).longSign() == 1 || v.blocks().get(0).longSign() == -1), "geometry on the view");
		helper.assertTrue(StoragePlan.unpaint(level, golem, java.util.List.of(a, b)) == StoragePlan.EditResult.OK && GolemData.get(golem).storage.painted.isEmpty(), "batch unpaint");
		helper.succeed();
	}

	/** One item per chest: iron lying in another item's own chest moves into iron's own chest (same sub-category, strictly better tier); items already home stay. */
	@GameTest(maxTicks = 1200)
	public void itemInAnotherItemsOwnChestMovesToItsOwn(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.IRON_INGOT, 20));
		a.setItem(1, new ItemStack(Items.COPPER_INGOT, 20));
		StorageCategories.Slot s = StorageCategories.classify(new ItemStack(Items.IRON_INGOT));
		int ingots = StoragePlanData.code(s.cat(), s.sub());
		CopperGolem g = planned(helper, Map.of(A, ingots, B, ingots));
		GolemData d = GolemData.get(g);
		d.storage.owners.put(helper.absolutePos(A).asLong(), new java.util.ArrayList<>(java.util.List.of("minecraft:copper_ingot")));
		d.storage.owners.put(helper.absolutePos(B).asLong(), new java.util.ArrayList<>(java.util.List.of("minecraft:iron_ingot")));
		d.storage.rebalanceAt = Long.MAX_VALUE; // keep the hand-made assignment
		GolemData.save(g, d);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(b, Items.IRON_INGOT) == 20 && count(a, Items.IRON_INGOT) == 0, "iron: A " + count(a, Items.IRON_INGOT) + ", B " + count(b, Items.IRON_INGOT));
			helper.assertTrue(count(a, Items.COPPER_INGOT) == 20 && count(b, Items.COPPER_INGOT) == 0, "copper stays in its own chest");
		});
	}

	/** Two items locked in each other's full own chests (no other room): one steps out through Overflow, then everything ends up home. */
	@GameTest(maxTicks = 3000)
	public void itemsLockedInEachOthersChestsSwapThroughOverflow(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		fill(a, Items.IRON_INGOT);
		fill(b, Items.COPPER_INGOT);
		StorageCategories.Slot s = StorageCategories.classify(new ItemStack(Items.IRON_INGOT));
		int ingots = StoragePlanData.code(s.cat(), s.sub());
		CopperGolem g = planned(helper, Map.of(A, ingots, B, ingots, C, OVER));
		GolemData d = GolemData.get(g);
		d.storage.owners.put(helper.absolutePos(A).asLong(), new java.util.ArrayList<>(java.util.List.of("minecraft:copper_ingot")));
		d.storage.owners.put(helper.absolutePos(B).asLong(), new java.util.ArrayList<>(java.util.List.of("minecraft:iron_ingot")));
		d.storage.rebalanceAt = Long.MAX_VALUE;
		GolemData.save(g, d);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(b, Items.IRON_INGOT) == 27 * 64 && count(a, Items.COPPER_INGOT) == 27 * 64, "swapped: A iron " + count(a, Items.IRON_INGOT) + ", copper " + count(a, Items.COPPER_INGOT)
				+ "; B iron " + count(b, Items.IRON_INGOT) + ", copper " + count(b, Items.COPPER_INGOT) + "; C " + total(c));
			helper.assertTrue(c.isEmpty() && carried(g) == 0, "nothing left in Overflow or the carry");
		});
	}

	/** A cycle of three items, each in the next one's full own chest, with only an Overflow chest as room, resolves. */
	@GameTest(maxTicks = 6000)
	public void threeItemsLockedInACycleResolve(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		ChestBlockEntity d = chest(helper, D);
		fill(a, Items.IRON_INGOT);
		fill(b, Items.GOLD_INGOT);
		fill(c, Items.COPPER_INGOT);
		StorageCategories.Slot s = StorageCategories.classify(new ItemStack(Items.IRON_INGOT));
		int ingots = StoragePlanData.code(s.cat(), s.sub());
		CopperGolem g = planned(helper, Map.of(A, ingots, B, ingots, C, ingots, D, OVER));
		GolemData data = GolemData.get(g);
		data.storage.owners.put(helper.absolutePos(A).asLong(), new java.util.ArrayList<>(java.util.List.of("minecraft:copper_ingot")));
		data.storage.owners.put(helper.absolutePos(B).asLong(), new java.util.ArrayList<>(java.util.List.of("minecraft:iron_ingot")));
		data.storage.owners.put(helper.absolutePos(C).asLong(), new java.util.ArrayList<>(java.util.List.of("minecraft:gold_ingot")));
		data.storage.rebalanceAt = Long.MAX_VALUE;
		GolemData.save(g, data);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(a, Items.COPPER_INGOT) == 27 * 64 && count(b, Items.IRON_INGOT) == 27 * 64 && count(c, Items.GOLD_INGOT) == 27 * 64,
				"home: A copper " + count(a, Items.COPPER_INGOT) + ", B iron " + count(b, Items.IRON_INGOT) + ", C gold " + count(c, Items.GOLD_INGOT) + "; D " + total(d));
			helper.assertTrue(d.isEmpty() && carried(g) == 0, "nothing left in Overflow or the carry");
		});
	}
}

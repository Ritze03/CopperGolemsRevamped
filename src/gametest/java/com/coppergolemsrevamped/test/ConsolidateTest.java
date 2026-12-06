package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.profession.chest_sorter.ChestContents;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.ItemAssign;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/**
 * Consolidation and content sorting (superdoc/features/storage-plan.md "Consolidation", chest-sorter.md "Sorting chest contents"):
 * an item that fits in fewer chests is gathered, never gets more own chests than ceil(stock), and an idle golem puts a
 * chest's contents in order. The team claim case is in SorterTeamTest.
 */
public class ConsolidateTest {
	private static final BlockPos INPUT = new BlockPos(1, 1, 5);
	private static final BlockPos A = new BlockPos(3, 1, 1);
	private static final BlockPos C = new BlockPos(6, 1, 1);

	private static final int STONE = StoragePlanData.code(0, 0);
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

	/** Both chests are own chests of stone (tier 0) and the assignment is not re-balanced: only the same-tier consolidation can merge them. */
	private static void pinOwners(GameTestHelper helper, CopperGolem g) {
		GolemData d = GolemData.get(g);
		d.storage.owners.put(helper.absolutePos(A).asLong(), new ArrayList<>(List.of("minecraft:stone")));
		d.storage.owners.put(helper.absolutePos(C).asLong(), new ArrayList<>(List.of("minecraft:stone")));
		d.storage.rebalanceAt = Long.MAX_VALUE / 2;
		GolemData.save(g, d);
	}

	private static int carried(CopperGolem g, Item item) {
		int n = 0;
		for (ItemStack s : GolemData.get(g).items) if (s.is(item)) n += s.getCount();
		return n;
	}

	/** Partial amounts of one item in two chests of its sub-category end up in the chest that holds more; nothing is lost. */
	@GameTest(maxTicks = 1200)
	public void splitItemConsolidatesIntoOneChest(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.STONE, 5));
		c.setItem(3, new ItemStack(Items.STONE, 10));
		CopperGolem g = planned(helper, Map.of(A, STONE, C, STONE));
		pinOwners(helper, g);
		helper.onEachTick(() -> helper.assertTrue(count(a, Items.STONE) + count(c, Items.STONE) + carried(g, Items.STONE) == 15, "item lost or duplicated"));
		helper.succeedWhen(() -> helper.assertTrue(count(a, Items.STONE) == 0 && count(c, Items.STONE) == 15, "stone: A " + count(a, Items.STONE) + ", C " + count(c, Items.STONE)));
	}

	/** With the normal assignment (one shared chest for the small stock) a split item also ends up in one chest. */
	@GameTest(maxTicks = 1200)
	public void splitSmallItemEndsUpInOneChest(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.STONE, 5));
		c.setItem(3, new ItemStack(Items.STONE, 10));
		CopperGolem g = planned(helper, Map.of(A, STONE, C, STONE));
		helper.onEachTick(() -> helper.assertTrue(count(a, Items.STONE) + count(c, Items.STONE) + carried(g, Items.STONE) == 15, "item lost or duplicated"));
		helper.succeedWhen(() -> helper.assertTrue((count(a, Items.STONE) == 15) != (count(c, Items.STONE) == 15), "stone: A " + count(a, Items.STONE) + ", C " + count(c, Items.STONE)));
	}

	/** Two chests holding equal amounts merge once, into the earlier chest, and then nothing moves any more. */
	@GameTest(maxTicks = 1500)
	public void equalAmountsMergeOnceWithoutPingPong(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.STONE, 10));
		c.setItem(0, new ItemStack(Items.STONE, 10));
		CopperGolem g = planned(helper, Map.of(A, STONE, C, STONE));
		pinOwners(helper, g);
		AtomicInteger merged = new AtomicInteger(-1);
		AtomicInteger changes = new AtomicInteger();
		AtomicInteger last = new AtomicInteger(-1); // 0: A holds all, 1: C holds all
		helper.onEachTick(() -> {
			helper.assertTrue(count(a, Items.STONE) + count(c, Items.STONE) + carried(g, Items.STONE) == 20, "item lost or duplicated");
			int holder = count(a, Items.STONE) == 20 ? 0 : count(c, Items.STONE) == 20 ? 1 : -1;
			if (holder >= 0 && holder != last.get()) {
				last.set(holder);
				changes.incrementAndGet();
				merged.compareAndSet(-1, (int) helper.getTick());
			}
			helper.assertTrue(changes.get() <= 1, "the item moved back and forth: " + changes.get() + " times");
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(merged.get() >= 0 && helper.getTick() > merged.get() + 300, "not merged yet or not settled");
			helper.assertTrue(count(a, Items.STONE) == 20 && count(c, Items.STONE) == 0, "A takes it (earlier in plan order): A " + count(a, Items.STONE));
		});
	}

	/** The assignment never gives an item more own chests than its stock needs (ceil), however many chests are spare. */
	@GameTest
	public void itemAssignNeverGivesMoreChestsThanStockNeeds(GameTestHelper helper) {
		List<Long> chests = new ArrayList<>();
		for (long i = 0; i < 10; i++) chests.add(i);
		Map<Long, List<String>> a = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", 0.6, 1)), Map.of());
		helper.assertTrue(own(a, "iron") == 1, "0.6 chests of stock: " + own(a, "iron") + " own chests");
		a = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", 2.3, 1)), Map.of());
		helper.assertTrue(own(a, "iron") == 3, "2.3 chests of stock: " + own(a, "iron") + " own chests");
		a = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", 5.2, 1), new ItemAssign.Entry("gold", 0.9, 2), new ItemAssign.Entry("lapis", 1.0, 3)), Map.of());
		helper.assertTrue(own(a, "iron") <= 6 && own(a, "gold") == 1 && own(a, "lapis") == 1, "iron " + own(a, "iron") + ", gold " + own(a, "gold") + ", lapis " + own(a, "lapis"));
		Map<Long, List<String>> prev = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", 4.0, 1)), Map.of());
		a = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", 1.5, 1)), prev);
		helper.assertTrue(own(a, "iron") == 2, "stock fell to 1.5: " + own(a, "iron") + " own chests");
		helper.succeed();
	}

	private static int own(Map<Long, List<String>> a, String key) {
		int n = 0;
		for (List<String> e : a.values()) if (e.contains(key)) n++;
		return n;
	}

	/** An idle golem sorts a chest in place: identical partial stacks merged, slots by ascending item id, empties last; counts conserved. */
	@GameTest(maxTicks = 1200)
	public void idleGolemSortsAChestAndLeavesSortedOnesAlone(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 20));
		a.setItem(2, new ItemStack(Items.STONE, 40));
		a.setItem(5, new ItemStack(Items.DIRT, 7));
		a.setItem(9, new ItemStack(Items.STONE, 40));
		a.setItem(11, new ItemStack(Items.COBBLESTONE, 50));
		// C is already in canonical order: the golem must not touch it
		c.setItem(0, new ItemStack(Items.STONE, 64));
		c.setItem(1, new ItemStack(Items.STONE, 3));
		List<ItemStack> before = new ArrayList<>();
		for (int i = 0; i < c.getContainerSize(); i++) before.add(c.getItem(i).copy());
		planned(helper, Map.of(A, OVER, C, OVER));
		helper.succeedWhen(() -> {
			helper.assertTrue(ChestContents.sorted(a) && a.getItem(0).is(Items.STONE) && a.getItem(0).getCount() == 64, "A is not sorted yet");
			helper.assertTrue(count(a, Items.STONE) == 80 && count(a, Items.COBBLESTONE) == 70 && count(a, Items.DIRT) == 7, "items lost: " + count(a, Items.STONE) + "/" + count(a, Items.COBBLESTONE) + "/" + count(a, Items.DIRT));
			int prevId = -1;
			boolean empty = false;
			int stoneStacks = 0;
			for (int i = 0; i < a.getContainerSize(); i++) {
				ItemStack st = a.getItem(i);
				if (st.isEmpty()) {
					empty = true;
					continue;
				}
				helper.assertTrue(!empty, "an item after an empty slot at " + i);
				int id = BuiltInRegistries.ITEM.getId(st.getItem());
				helper.assertTrue(id >= prevId, "ids not ascending at slot " + i);
				prevId = id;
				if (st.is(Items.STONE)) stoneStacks++;
			}
			helper.assertTrue(stoneStacks == 2 && a.getItem(1).getCount() == 16, "stone merged to 64 + 16");
			for (int i = 0; i < c.getContainerSize(); i++) helper.assertTrue(ItemStack.matches(before.get(i), c.getItem(i)), "the sorted chest C was changed at slot " + i);
		});
	}

	// -- content sorting gaps ----------------------------------------------------------------------------------------

	private static ItemStack named(Item item, int count, String name) {
		ItemStack st = new ItemStack(item, count);
		st.set(DataComponents.CUSTOM_NAME, Component.literal(name));
		return st;
	}

	/** Merging respects components, unstackables stay apart, the order is by first occurrence of a variant (no hash), and sorting twice changes nothing. */
	@GameTest
	public void contentSortKeepsVariantsApartAndIsIdempotent(GameTestHelper helper) {
		SimpleContainer c = new SimpleContainer(27);
		c.setItem(0, named(Items.PAPER, 30, "b"));
		c.setItem(1, new ItemStack(Items.DIAMOND_PICKAXE));
		c.setItem(2, named(Items.PAPER, 40, "a"));
		c.setItem(3, new ItemStack(Items.DIAMOND_PICKAXE));
		c.setItem(4, named(Items.PAPER, 20, "b"));
		c.setItem(5, named(Items.SHULKER_BOX, 1, "x"));
		c.setItem(6, named(Items.SHULKER_BOX, 1, "y"));
		c.setItem(7, new ItemStack(Items.STONE, 3));
		helper.assertTrue(ChestContents.sort(c), "an unsorted chest is changed");
		helper.assertTrue(c.getItem(0).is(Items.STONE), "stone (lowest id) first");
		int paperB = 0;
		int paperA = 0;
		int picks = 0;
		int shulkers = 0;
		boolean bBeforeA = false;
		for (int i = 0; i < 27; i++) {
			ItemStack st = c.getItem(i);
			if (st.is(Items.PAPER) && "b".equals(st.getHoverName().getString())) {
				paperB += st.getCount();
				bBeforeA = paperA == 0;
			}
			if (st.is(Items.PAPER) && "a".equals(st.getHoverName().getString())) paperA += st.getCount();
			if (st.is(Items.DIAMOND_PICKAXE)) picks++;
			if (st.is(Items.SHULKER_BOX)) shulkers++;
		}
		helper.assertTrue(paperB == 50 && paperA == 40 && picks == 2 && shulkers == 2, "components kept apart: b " + paperB + ", a " + paperA + ", picks " + picks + ", shulkers " + shulkers);
		helper.assertTrue(bBeforeA, "the variant seen first stays first");
		helper.assertTrue(ChestContents.sorted(c) && !ChestContents.sort(c), "sorting a sorted chest is a no-op");
		helper.succeed();
	}

	/** A chest whose merged stacks would need more slots than it has (oversized stacks) is never touched. */
	@GameTest
	public void contentSortSkipsOversizedStacks(GameTestHelper helper) {
		SimpleContainer c = new SimpleContainer(27) { // lets stacks above their max size in (a modded chest)
			@Override
			public int getMaxStackSize(ItemStack st) {
				return 99;
			}
		};
		for (int i = 0; i < 27; i++) c.setItem(i, new ItemStack(Items.STONE, 99));
		helper.assertTrue(ChestContents.sorted(c) && !ChestContents.sort(c), "left alone");
		helper.assertTrue(c.getItem(0).getCount() == 99 && c.getItem(26).getCount() == 99, "unchanged");
		helper.succeed();
	}

	/** A double chest is sorted as one 54-slot container. */
	@GameTest(maxTicks = 800)
	public void idleGolemSortsADoubleChestAsOne(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		BlockPos right = new BlockPos(3, 1, 1); // the LEFT half connects clockwise (east for a north-facing chest)
		BlockPos left = new BlockPos(4, 1, 1);
		helper.setBlock(right, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.LEFT));
		helper.setBlock(left, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.RIGHT));
		Container both = com.coppergolemsrevamped.profession.transporter.TransporterLogic.containerAt(helper.getLevel(), helper.absolutePos(right));
		helper.assertTrue(both != null && both.getContainerSize() == 54, "a 54-slot double chest");
		both.setItem(0, new ItemStack(Items.STONE, 10));
		both.setItem(40, new ItemStack(Items.STONE, 5));
		both.setItem(41, new ItemStack(Items.DIRT, 2));
		planned(helper, Map.of(right, OVER));
		helper.succeedWhen(() -> {
			helper.assertTrue(both.getItem(0).is(Items.STONE) && both.getItem(0).getCount() == 15 && both.getItem(1).is(Items.DIRT) && both.getItem(40).isEmpty(), "sorted across both halves: " + both.getItem(0) + " / " + both.getItem(1));
		});
	}

	private static ChestBlockEntity unsortedChest(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		a.setItem(0, new ItemStack(Items.STONE, 10));
		a.setItem(1, new ItemStack(Items.STONE, 5));
		return a;
	}

	private static void untouched(GameTestHelper helper, Container a, String why) {
		helper.runAfterDelay(300, () -> {
			helper.assertTrue(a.getItem(0).getCount() == 10 && a.getItem(1).getCount() == 5, why);
			helper.succeed();
		});
	}

	/** Keep layout (either side) switches content sorting off. */
	@GameTest(maxTicks = 500)
	public void keepLayoutDisablesContentSorting(GameTestHelper helper) {
		ChestBlockEntity a = unsortedChest(helper);
		CopperGolem g = planned(helper, Map.of(A, OVER));
		GolemData d = GolemData.get(g);
		d.keepLayoutStore = true;
		GolemData.save(g, d);
		untouched(helper, a, "sorted under Keep layout");
	}

	/** Without Auto sort (no plan in use) nothing is sorted. */
	@GameTest(maxTicks = 500)
	public void unplannedModeNeverSortsContents(GameTestHelper helper) {
		ChestBlockEntity a = unsortedChest(helper);
		CopperGolem g = planned(helper, Map.of(A, OVER));
		GolemData d = GolemData.get(g);
		d.autoSort = false;
		GolemData.save(g, d);
		untouched(helper, a, "sorted without Auto sort");
	}

	/** A chest replaced by another container before the golem arrives is not touched. */
	@GameTest(maxTicks = 500)
	public void replacedBlockIsNeverSorted(GameTestHelper helper) {
		unsortedChest(helper);
		planned(helper, Map.of(A, OVER));
		helper.runAfterDelay(6, () -> {
			helper.setBlock(A, Blocks.DROPPER);
			Container dr = helper.getBlockEntity(A, net.minecraft.world.level.block.entity.DropperBlockEntity.class);
			dr.setItem(0, new ItemStack(Items.STONE, 10));
			dr.setItem(1, new ItemStack(Items.STONE, 5));
			untouched(helper, dr, "a dropper was sorted");
		});
	}

	/** Own chests do not flip between k and k+1 when the stock oscillates around an integer; a shrinking item keeps the chests holding most. */
	@GameTest
	public void ownChestCountHasHysteresisAndKeepsTheFullestChests(GameTestHelper helper) {
		List<Long> chests = new ArrayList<>();
		for (long i = 0; i < 10; i++) chests.add(i);
		Map<Long, List<String>> prev = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", 1.9, 1)), Map.of());
		int first = own(prev, "iron");
		helper.assertTrue(first == 2, "1.9 chests: " + first);
		int[] seen = new int[6];
		for (int i = 0; i < 6; i++) {
			prev = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", i % 2 == 0 ? 2.1 : 1.9, 1)), prev);
			seen[i] = own(prev, "iron");
		}
		helper.assertTrue(seen[0] == 3 && seen[1] == 3 && seen[2] == 3 && seen[3] == 3 && seen[4] == 3, "no flip around 2.0: " + java.util.Arrays.toString(seen));
		prev = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", 1.5, 1)), prev);
		helper.assertTrue(own(prev, "iron") == 2, "well below it gives one back: " + own(prev, "iron"));
		// four chests owned, stock fell to 1.5: the two that hold the most stay
		Map<Long, List<String>> four = new java.util.LinkedHashMap<>();
		for (long i = 0; i < 4; i++) four.put(i, new ArrayList<>(List.of("iron")));
		Map<Long, List<String>> now = ItemAssign.assign(chests, List.of(new ItemAssign.Entry("iron", 1.5, 1)), four, (c, k) -> c == 3L ? 50 : c == 1L ? 40 : 1);
		helper.assertTrue(now.containsKey(3L) && now.containsKey(1L) && own(now, "iron") == 2, "kept the fullest chests: " + now);
		helper.succeed();
	}
}

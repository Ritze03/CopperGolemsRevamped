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
}

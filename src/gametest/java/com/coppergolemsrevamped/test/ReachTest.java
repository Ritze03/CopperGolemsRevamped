package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.ai.Interact;
import com.coppergolemsrevamped.ai.TransferBudget;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.transporter.TransporterProfession;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

/** Vertical reach needs an open line (no reach through floors) and the transfer limits stay (superdoc/architecture/interaction.md). */
public class ReachTest {
	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
	}

	private static void slab(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 3, z), Blocks.STONE);
	}

	/** A chest above a solid slab, the only stand spots below it: the sorter never delivers through the slab. */
	@GameTest(maxTicks = 700)
	public void sorterDoesNotReachThroughACeiling(GameTestHelper helper) {
		floor(helper);
		slab(helper);
		helper.setBlock(new BlockPos(1, 1, 5), Blocks.CHEST);
		ChestBlockEntity input = helper.getBlockEntity(new BlockPos(1, 1, 5), ChestBlockEntity.class);
		input.setItem(0, new ItemStack(Items.COBBLESTONE, 30));
		helper.setBlock(new BlockPos(6, 4, 2), Blocks.CHEST);
		ChestBlockEntity top = helper.getBlockEntity(new BlockPos(6, 4, 2), ChestBlockEntity.class);
		top.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(new BlockPos(1, 1, 5)));
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(5, 4, 1)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 4, 3)));
		GolemData.save(golem, data);
		helper.runAfterDelay(500, () -> {
			helper.assertTrue(top.getItem(0).getCount() == 1, "the chest above the slab was filled: " + top.getItem(0).getCount());
			for (int i = 1; i < top.getContainerSize(); i++) helper.assertTrue(top.getItem(i).isEmpty(), "slot " + i + " filled");
			helper.succeed();
		});
	}

	/** Open tower of chests: a golem on the floor reaches the chest 5 up (vReach 6). */
	@GameTest(maxTicks = 600)
	public void reachesAChestFiveUpInAnOpenTower(GameTestHelper helper) {
		floor(helper);
		for (int y = 1; y <= 6; y++) helper.setBlock(new BlockPos(6, y, 2), Blocks.CHEST);
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		BlockPos target = helper.absolutePos(new BlockPos(6, 6, 2));
		Interact.Approach st = new Interact.Approach();
		helper.succeedWhen(() -> {
			helper.assertTrue(Interact.approach(helper.getLevel(), golem, target, st, 1.0, 6), "not in reach yet");
			helper.assertTrue(Interact.tallReach(golem, target, 6), "tallReach false on arrival");
		});
	}

	/** A 4-high barrel stack (full blocks): the sorter reaches the top barrel from the floor. */
	@GameTest(maxTicks = 600)
	public void reachesTheTopOfABarrelStack(GameTestHelper helper) {
		floor(helper);
		for (int y = 1; y <= 4; y++) helper.setBlock(new BlockPos(6, y, 2), Blocks.BARREL);
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		BlockPos target = helper.absolutePos(new BlockPos(6, 4, 2));
		Interact.Approach st = new Interact.Approach();
		helper.succeedWhen(() -> helper.assertTrue(Interact.approach(helper.getLevel(), golem, target, st, 1.0, 6), "not in reach yet"));
	}

	/** Golem on a 6-high isolated ledge, chest 6 below in the next column and walled in at its sides: only the tall path reaches it. */
	@GameTest(maxTicks = 300)
	public void reachesAChestBelowFromALedge(GameTestHelper helper) {
		floor(helper);
		for (int x = 2; x <= 4; x++) for (int z = 2; z <= 4; z++) for (int y = 1; y <= 6; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
		helper.setBlock(new BlockPos(5, 1, 3), Blocks.CHEST);
		helper.setBlock(new BlockPos(6, 1, 3), Blocks.STONE);
		helper.setBlock(new BlockPos(5, 1, 2), Blocks.STONE);
		helper.setBlock(new BlockPos(5, 1, 4), Blocks.STONE);
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(4, 7, 3));
		BlockPos target = helper.absolutePos(new BlockPos(5, 1, 3));
		Interact.Approach st = new Interact.Approach();
		helper.succeedWhen(() -> helper.assertTrue(Interact.approach(helper.getLevel(), golem, target, st, 1.0, 6), "not in reach yet"));
	}

	/** A chest boxed in by 2-high barrels on its four sides (no 1-block spot): the golem arrives on a diagonal at the same height without a stuck timeout. */
	@GameTest(maxTicks = 150)
	public void diagonalSpotAtSameHeightArrivesPromptly(GameTestHelper helper) {
		floor(helper);
		helper.setBlock(new BlockPos(6, 1, 2), Blocks.CHEST);
		for (int y = 1; y <= 2; y++) {
			helper.setBlock(new BlockPos(5, y, 2), Blocks.BARREL);
			helper.setBlock(new BlockPos(7, y, 2), Blocks.BARREL);
			helper.setBlock(new BlockPos(6, y, 1), Blocks.BARREL);
			helper.setBlock(new BlockPos(6, y, 3), Blocks.BARREL);
		}
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		BlockPos target = helper.absolutePos(new BlockPos(6, 1, 2));
		Interact.Approach st = new Interact.Approach();
		helper.succeedWhen(() -> {
			helper.assertTrue(Interact.approach(helper.getLevel(), golem, target, st, 1.0, 6), "not in reach yet");
			helper.assertTrue(usedTallPath(st), "arrived through the legacy fallback, not the tall spot");
		});
	}

	/** A chest above a slab is never "reached" from below by the default (container) reach: the open-line rule blocks the floor. */
	@GameTest(maxTicks = 400)
	public void defaultApproachNeverReachesThroughASlab(GameTestHelper helper) {
		floor(helper);
		slab(helper);
		helper.setBlock(new BlockPos(6, 4, 2), Blocks.CHEST);
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		BlockPos target = helper.absolutePos(new BlockPos(6, 4, 2));
		Interact.Approach st = new Interact.Approach();
		boolean[] arrived = {false};
		helper.onEachTick(() -> {
			if (Interact.approach(helper.getLevel(), golem, target, st, 1.0)) arrived[0] = true;
		});
		helper.runAfterDelay(300, () -> {
			helper.assertTrue(!arrived[0], "arrived at a chest above the slab");
			helper.succeed();
		});
	}

	/** Pillar of stone with a chest on top (y+5): not reachable from any adjacent spot, only the extended reach gets it. */
	private static ChestBlockEntity pillarChest(GameTestHelper helper, BlockPos col) {
		for (int y = 1; y <= 4; y++) helper.setBlock(col.atY(y), Blocks.STONE);
		helper.setBlock(col.atY(5), Blocks.CHEST);
		return helper.getBlockEntity(col.atY(5), ChestBlockEntity.class);
	}

	private static ChestBlockEntity transporter(GameTestHelper helper, BlockPos in, BlockPos out) {
		helper.setBlock(out, Blocks.CHEST);
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(4, 1, 4));
		GolemService.changeProfession(helper.getLevel(), golem, TransporterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.assignments.put("input", helper.absolutePos(in));
		data.assignments.put("output", helper.absolutePos(out));
		GolemData.save(golem, data);
		return helper.getBlockEntity(out, ChestBlockEntity.class);
	}

	/** Transporter, input chest on a 4-high pillar: it takes from it and delivers (every profession has the extended reach). */
	@GameTest(maxTicks = 900)
	public void transporterReachesAChestOnAPillar(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity in = pillarChest(helper, new BlockPos(6, 1, 2));
		in.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		ChestBlockEntity out = transporter(helper, new BlockPos(6, 5, 2), new BlockPos(1, 1, 1));
		helper.succeedWhen(() -> helper.assertTrue(SmelterTest.count(out, Items.COBBLESTONE) == 10, "delivered: " + SmelterTest.count(out, Items.COBBLESTONE)));
	}

	/** Transporter, input chest above a solid slab and the golem below: still no reach through the ceiling. */
	@GameTest(maxTicks = 700)
	public void transporterDoesNotReachThroughACeiling(GameTestHelper helper) {
		floor(helper);
		slab(helper);
		helper.setBlock(new BlockPos(6, 4, 2), Blocks.CHEST);
		ChestBlockEntity in = helper.getBlockEntity(new BlockPos(6, 4, 2), ChestBlockEntity.class);
		in.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		ChestBlockEntity out = transporter(helper, new BlockPos(6, 4, 2), new BlockPos(1, 1, 1));
		helper.runAfterDelay(500, () -> {
			helper.assertTrue(in.getItem(0).getCount() == 10, "took through the ceiling: " + in.getItem(0).getCount());
			helper.assertTrue(SmelterTest.total(out) == 0, "delivered " + SmelterTest.total(out));
			helper.succeed();
		});
	}

	/** Smelter, input chest on a 4-high pillar: the ore still gets smelted and delivered. */
	@GameTest(maxTicks = 1500)
	public void smelterReachesAChestOnAPillar(GameTestHelper helper) {
		ChestBlockEntity[] c = new ChestBlockEntity[3];
		CopperGolem golem = SmelterTest.base(helper, 1, c);
		ChestBlockEntity in = pillarChest(helper, new BlockPos(1, 1, 1));
		in.setItem(0, new ItemStack(Items.GOLD_ORE, 2));
		GolemData d = GolemData.get(golem);
		d.assignments.put("input", helper.absolutePos(new BlockPos(1, 5, 1)));
		GolemData.save(golem, d);
		SmelterTest.furnace(helper, new BlockPos(3, 1, 5), Blocks.FURNACE);
		SmelterTest.addFuel(c[1], 16);
		helper.succeedWhen(() -> helper.assertTrue(SmelterTest.count(c[2], Items.GOLD_INGOT) == 2, "ingots: " + SmelterTest.count(c[2], Items.GOLD_INGOT)));
	}

	/** Smelter, input chest above a slab: the ore stays where it is. */
	@GameTest(maxTicks = 700)
	public void smelterDoesNotReachThroughACeiling(GameTestHelper helper) {
		ChestBlockEntity[] c = new ChestBlockEntity[3];
		CopperGolem golem = SmelterTest.base(helper, 1, c);
		slab(helper);
		helper.setBlock(new BlockPos(1, 4, 1), Blocks.CHEST);
		ChestBlockEntity in = helper.getBlockEntity(new BlockPos(1, 4, 1), ChestBlockEntity.class);
		in.setItem(0, new ItemStack(Items.GOLD_ORE, 2));
		GolemData d = GolemData.get(golem);
		d.assignments.put("input", helper.absolutePos(new BlockPos(1, 4, 1)));
		GolemData.save(golem, d);
		SmelterTest.furnace(helper, new BlockPos(3, 1, 5), Blocks.FURNACE);
		SmelterTest.addFuel(c[1], 16);
		helper.runAfterDelay(500, () -> {
			helper.assertTrue(in.getItem(0).getCount() == 2, "took through the ceiling: " + in.getItem(0).getCount());
			helper.succeed();
		});
	}

	/** The limits stay: sorter 32 per window, every other profession (and a golem without one) 16. */
	@GameTest
	public void perWindowLimitsStay(GameTestHelper helper) {
		CopperGolem sorter = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(2, 1, 2));
		GolemService.changeProfession(helper.getLevel(), sorter, ChestSorterProfession.ID);
		CopperGolem transporter = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(4, 1, 2));
		GolemService.changeProfession(helper.getLevel(), transporter, TransporterProfession.ID);
		CopperGolem plain = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(5, 1, 2));
		helper.assertTrue(TransferBudget.perWindow(sorter) == 32, "sorter " + TransferBudget.perWindow(sorter));
		helper.assertTrue(TransferBudget.perWindow(transporter) == 16, "transporter " + TransferBudget.perWindow(transporter));
		helper.assertTrue(TransferBudget.perWindow(plain) == 16, "plain " + TransferBudget.perWindow(plain));
		helper.assertTrue(TransferBudget.remaining(helper.getLevel(), sorter) == 32, "remaining");
		helper.succeed();
	}

	/** Whether the approach arrived through the tall-reach spot (package-private state, read reflectively). */
	private static boolean usedTallPath(Interact.Approach st) {
		try {
			java.lang.reflect.Field f = Interact.Approach.class.getDeclaredField("tall");
			f.setAccessible(true);
			return f.getBoolean(st);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}
}

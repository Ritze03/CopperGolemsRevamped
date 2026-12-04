package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.assign.AssignMode;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.profession.Profession;
import com.coppergolemsrevamped.profession.Professions;
import com.coppergolemsrevamped.profession.collector.CollectorProfession;
import com.coppergolemsrevamped.profession.transporter.TransporterProfession;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;

/** Collector (superdoc/features/collector.md): the inventories of an area -> one output chest. */
public class CollectorTest {
	/** Area x 2..7, z 1..3 at y 1 (the chests' layer: the Distributor scan uses the exact y range); the output chest sits outside it at (1,1,5). */
	private static final BlockPos OUTPUT = new BlockPos(1, 1, 5);
	private static final BlockPos A = new BlockPos(3, 1, 1);
	private static final BlockPos B = new BlockPos(5, 1, 3);
	private static final BlockPos C = new BlockPos(7, 1, 2);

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

	private static int carriedTotal(CopperGolem golem) {
		int n = 0;
		for (ItemStack s : GolemData.get(golem).items) n += s.getCount();
		return n;
	}

	private static CopperGolem collector(GameTestHelper helper, boolean take, boolean store) {
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, CollectorProfession.ID);
		GolemData data = GolemData.get(golem);
		data.assignments.put(CollectorProfession.OUTPUT, helper.absolutePos(OUTPUT));
		data.assignments.put("targets_a", helper.absolutePos(new BlockPos(2, 1, 1)));
		data.assignments.put("targets_b", helper.absolutePos(new BlockPos(7, 1, 3)));
		data.keepLayoutTake = take;
		data.keepLayoutStore = store;
		GolemData.save(golem, data);
		return golem;
	}

	/** Three area chests with mixed items end up in the output chest, the area chests are empty. */
	@GameTest(maxTicks = 2400)
	public void collectsEverythingIntoTheOutput(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity out = chest(helper, OUTPUT);
		ChestBlockEntity a = chest(helper, A), b = chest(helper, B), c = chest(helper, C);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 40));
		a.setItem(1, new ItemStack(Items.DIRT, 7));
		b.setItem(0, new ItemStack(Items.COBBLESTONE, 30));
		b.setItem(3, new ItemStack(Items.SAND, 64));
		c.setItem(0, new ItemStack(Items.DIAMOND, 3));
		c.setItem(5, new ItemStack(Items.DIRT, 20));
		collector(helper, false, false);
		helper.succeedWhen(() -> {
			helper.assertTrue(a.isEmpty() && b.isEmpty() && c.isEmpty(), "area chests still hold items");
			helper.assertTrue(count(out, Items.COBBLESTONE) == 70 && count(out, Items.DIRT) == 27 && count(out, Items.SAND) == 64 && count(out, Items.DIAMOND) == 3,
				"output holds " + total(out));
		});
	}

	/** A full output: the golem stops taking, nothing is lost, the rest stays in the area chests. */
	@GameTest(maxTicks = 1200)
	public void fullOutputStopsTakingAndLosesNothing(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity out = chest(helper, OUTPUT);
		// 26 of 27 slots hold a full stack of gravel; room for exactly one more stack
		for (int i = 0; i < 26; i++) out.setItem(i, new ItemStack(Items.GRAVEL, 64));
		ChestBlockEntity a = chest(helper, A), b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 64));
		a.setItem(1, new ItemStack(Items.DIRT, 64));
		b.setItem(0, new ItemStack(Items.SAND, 64));
		int before = 26 * 64 + 64 * 3;
		CopperGolem golem = collector(helper, false, false);
		helper.runAfterDelay(500, () -> {
			helper.assertTrue(total(out) == 27 * 64, "output should be full, holds " + total(out));
			helper.assertTrue(total(out) + total(a) + total(b) + carriedTotal(golem) == before, "items lost or created");
			helper.assertTrue(carriedTotal(golem) == 0, "carry should be empty, holds " + carriedTotal(golem));
			helper.assertTrue(total(a) + total(b) == 128, "the remainder stays in the area chests, left " + (total(a) + total(b)));
			helper.assertTrue(helper.getLevel().getEntities((Entity) null, golem.getBoundingBox().inflate(40), e -> e instanceof ItemEntity).isEmpty(), "items were dropped");
			helper.succeed();
		});
	}

	/** Machines in the area (a furnace) are not collected from. */
	@GameTest(maxTicks = 1200)
	public void machinesAreUntouched(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity out = chest(helper, OUTPUT);
		ChestBlockEntity a = chest(helper, A);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		helper.setBlock(B, Blocks.FURNACE);
		FurnaceBlockEntity furnace = helper.getBlockEntity(B, FurnaceBlockEntity.class);
		furnace.setItem(0, new ItemStack(Items.RAW_IRON, 5));
		furnace.setItem(2, new ItemStack(Items.IRON_INGOT, 3));
		collector(helper, false, false);
		helper.runAfterDelay(400, () -> {
			helper.assertTrue(count(out, Items.COBBLESTONE) == 10 && total(out) == 10, "chest not collected, output " + total(out));
			helper.assertTrue(furnace.getItem(0).getCount() == 5 && furnace.getItem(2).getCount() == 3, "furnace was touched");
			helper.succeed();
		});
	}

	/** The area is capped to 16x16 like the Cleaner's: the declaration says 16 and the shared footprint check refuses 17. */
	@GameTest
	public void areaLimit16(GameTestHelper helper) {
		Profession p = Professions.get(CollectorProfession.ID);
		Profession.AssignSpec area = p.assigns().stream().filter(a -> a.key().equals("targets")).findFirst().orElseThrow();
		helper.assertTrue(area.kind() == Profession.Kind.AREA && area.maxSize() == 16, "area spec " + area);
		Profession.AssignSpec output = p.assigns().stream().filter(a -> a.key().equals("output")).findFirst().orElseThrow();
		helper.assertTrue(output.kind() == Profession.Kind.CHEST, "output spec " + output);
		BlockPos o = new BlockPos(0, 5, 0);
		helper.assertTrue(AssignMode.areaFits(o, new BlockPos(15, 5, 15), 16), "16x16 must fit");
		helper.assertTrue(!AssignMode.areaFits(o, new BlockPos(16, 5, 15), 16), "17x16 must not fit");
		helper.assertTrue(!AssignMode.areaFits(o, new BlockPos(15, 5, 16), 16), "16x17 must not fit");
		helper.assertTrue(AssignMode.areaFits(o, AssignMode.clampCorner(o, new BlockPos(40, 5, 40), 16), 16), "a larger request is capped to 16x16");
		Profession t = Professions.get(TransporterProfession.ID);
		helper.assertTrue(p.group("carry").count() == t.group("carry").count() && p.slots().size() == 1, "carry group differs from the Transporter's");
		helper.succeed();
	}

	/** Keep layout (taking) leaves 1 per slot in the area chests. */
	@GameTest(maxTicks = 1200)
	public void keepLayoutTakeLeavesOnePerSlot(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity out = chest(helper, OUTPUT);
		ChestBlockEntity a = chest(helper, A), b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.COBBLESTONE, 10));
		a.setItem(1, new ItemStack(Items.DIRT, 1));
		b.setItem(4, new ItemStack(Items.SAND, 64));
		collector(helper, true, false);
		helper.succeedWhen(() -> {
			helper.assertTrue(count(out, Items.COBBLESTONE) == 9 && count(out, Items.SAND) == 63 && count(out, Items.DIRT) == 0, "output holds " + total(out));
			helper.assertTrue(a.getItem(0).getCount() == 1 && a.getItem(1).getCount() == 1 && b.getItem(4).getCount() == 1, "one per slot must stay");
		});
	}
}

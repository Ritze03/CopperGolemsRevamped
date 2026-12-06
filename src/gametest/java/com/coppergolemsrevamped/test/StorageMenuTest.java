package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.highlight.Highlights;
import com.coppergolemsrevamped.menu.GolemMenu;
import com.coppergolemsrevamped.menu.Tab;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.View;

import java.util.LinkedHashMap;
import java.util.Map;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

/** The Chest Sorter's Storage plan menu pages (superdoc/features/storage-menu.md). Hall: block 1 = 2 chests (z=3), block 2 = 4 chests (z=1). */
public class StorageMenuTest {
	private static final BlockPos INPUT = new BlockPos(1, 1, 5);
	private static final int PICKUP = 0, SHIFT = 1;

	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
		for (int x = 0; x <= 7; x++) for (int y = 1; y <= 5; y++) for (int z = 0; z <= 7; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
	}

	/** Auto-sort Chest Sorter, start side South, with block 1 = chests (2,3)..(3,3) and block 2 = chests (2,1)..(5,1); the plan exists (replanned once). */
	private static CopperGolem hall(GameTestHelper helper) {
		floor(helper);
		helper.setBlock(INPUT, Blocks.CHEST);
		for (int x = 2; x <= 3; x++) helper.setBlock(new BlockPos(x, 1, 3), Blocks.CHEST);
		for (int x = 2; x <= 5; x++) helper.setBlock(new BlockPos(x, 1, 1), Blocks.CHEST);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		d.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		d.storage.direction = StoragePlanData.Direction.SOUTH; // block 1 (z = 3) is the southern one, so it is first
		d.autoSort = true;
		GolemData.save(g, d);
		helper.assertTrue(StoragePlan.replan(helper.getLevel(), g), "the plan is made");
		return g;
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper, CopperGolem golem) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		p.setPos(golem.position());
		return p;
	}

	private static void click(GolemMenu menu, ServerPlayer p, int row, int col, int button, int mode) {
		menu.clicked(row * 9 + col, button, mode == SHIFT ? ContainerInput.QUICK_MOVE : ContainerInput.PICKUP, p);
	}

	private static ItemStack at(GolemMenu menu, int row, int col) {
		return menu.slots.get(row * 9 + col).getItem();
	}

	private static String name(ItemStack s) {
		return s.getHoverName().getString();
	}

	private static boolean glows(ItemStack s) {
		return Boolean.TRUE.equals(s.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE));
	}

	/** Opens the menu on Settings and clicks the Storage plan button. */
	private static GolemMenu open(GameTestHelper helper, CopperGolem g, ServerPlayer p) {
		GolemMenu menu = new GolemMenu(1, p.getInventory(), g, Tab.SETTINGS);
		click(menu, p, 3, 4, 0, PICKUP);
		helper.assertTrue(menu.inStorage(), "Storage plan opens");
		return menu;
	}

	private static View view(GameTestHelper helper, CopperGolem g) {
		return StoragePlan.get(helper.getLevel(), g);
	}

	private static ChestView chest(GameTestHelper helper, CopperGolem g, int block, int i) {
		return view(helper, g).blocks().get(block).chests().get(i);
	}

	private static int painted(GameTestHelper helper, CopperGolem g, int block) {
		int n = 0;
		for (ChestView c : view(helper, g).blocks().get(block).chests()) if (c.painted()) n++;
		return n;
	}

	/** Opens block 2 (the 4-chest row) and selects brush {@code cat}: the legend cell of category id c is at its importance rank r (StorageCategories.rank): (4 + r / 9, r % 9). */
	private static GolemMenu blockPage(GameTestHelper helper, CopperGolem g, ServerPlayer p, int cat) {
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 1, 1, 0, PICKUP);
		helper.assertTrue(name(at(menu, 1, 0)).contains("›"), "block page shows chest cells, got " + name(at(menu, 1, 0)));
		if (cat >= 0) {
			int r = StorageCategories.rank(cat);
			click(menu, p, 4 + r / 9, r % 9, 0, PICKUP);
		}
		return menu;
	}

	@GameTest
	public void overviewShowsOneCellPerBlock(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		helper.assertTrue(name(at(menu, 1, 0)).equals("Block 1") && at(menu, 1, 0).getCount() == 2, "block 1 has 2 chests: " + name(at(menu, 1, 0)) + " x" + at(menu, 1, 0).getCount());
		helper.assertTrue(name(at(menu, 1, 1)).equals("Block 2") && at(menu, 1, 1).getCount() == 4, "block 2 has 4 chests");
		helper.assertTrue(!name(at(menu, 1, 2)).startsWith("Block"), "no third block cell");
		helper.assertTrue(at(menu, 1, 0).getItem().toString().contains("wool"), "a block is wool: " + at(menu, 1, 0).getItem());
		helper.succeed();
	}

	@GameTest
	public void menuNeedsNoResourcePack(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		for (int pass = 0; pass < 2; pass++) {
			for (int i = 0; i < 54; i++) {
				helper.assertTrue(menu.slots.get(i).getItem().get(DataComponents.CUSTOM_MODEL_DATA) == null,
					"cell " + i + " (" + name(menu.slots.get(i).getItem()) + ") needs the resource pack");
			}
			click(menu, p, 1, 1, 0, PICKUP);
		}
		helper.succeed();
	}

	@GameTest
	public void leftClickPaintsOneChest(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = blockPage(helper, g, p, 3);
		click(menu, p, 1, 1, 0, PICKUP);
		ChestView c = chest(helper, g, 1, 1);
		helper.assertTrue(c.painted() && c.cat() == 3, "chest 2 painted with category 3: " + c);
		helper.assertTrue(painted(helper, g, 1) == 1 && painted(helper, g, 0) == 0, "only that chest is painted");
		helper.succeed();
	}

	@GameTest
	public void shiftLeftPaintsTheRow(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = blockPage(helper, g, p, 3);
		click(menu, p, 1, 2, 0, SHIFT);
		helper.assertTrue(painted(helper, g, 1) == 4, "all four chests of the row painted, got " + painted(helper, g, 1));
		helper.assertTrue(painted(helper, g, 0) == 0, "the other block is untouched");
		helper.succeed();
	}

	@GameTest
	public void rightClickHandsBack(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = blockPage(helper, g, p, 3);
		click(menu, p, 1, 0, 0, SHIFT);
		click(menu, p, 1, 1, 1, PICKUP);
		helper.assertTrue(painted(helper, g, 1) == 3 && !chest(helper, g, 1, 1).painted(), "one chest handed back, three stay painted");
		click(menu, p, 1, 2, 1, SHIFT);
		helper.assertTrue(painted(helper, g, 1) == 0, "shift+right hands the whole row back, " + painted(helper, g, 1) + " painted");
		helper.succeed();
	}

	@GameTest
	public void legendSelectsBrushAndEraserUnpaints(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = blockPage(helper, g, p, 2);
		helper.assertTrue(glows(at(menu, 5, 1)), "selected brush glows (Colour is rank 10)");
		helper.assertTrue(!glows(at(menu, 4, 3)) && !glows(at(menu, 5, 8)), "others do not glow");
		click(menu, p, 1, 0, 0, PICKUP);
		helper.assertTrue(chest(helper, g, 1, 0).painted() && chest(helper, g, 1, 0).cat() == 2, "painted with brush 2");
		click(menu, p, 5, 8, 0, PICKUP);
		helper.assertTrue(glows(at(menu, 5, 8)), "the eraser glows once selected");
		click(menu, p, 1, 0, 0, PICKUP);
		helper.assertTrue(!chest(helper, g, 1, 0).painted(), "left click with the eraser hands the chest back");
		helper.succeed();
	}

	@GameTest
	public void overviewShiftLeftPaintsBlockAndRightFlashes(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 1, 0, 0, SHIFT); // eraser brush: nothing painted
		helper.assertTrue(painted(helper, g, 0) == 0, "eraser brush paints nothing");
		GolemMenu paintMenu = blockPage(helper, g, p, 5);
		click(paintMenu, p, 0, 0, 0, PICKUP); // Overview
		click(paintMenu, p, 1, 0, 0, SHIFT);
		helper.assertTrue(painted(helper, g, 0) == 2 && painted(helper, g, 1) == 0, "shift+left on a block paints that whole block");
		int before = Highlights.wanted(p).size();
		click(paintMenu, p, 1, 1, 1, PICKUP);
		helper.assertTrue(Highlights.wanted(p).size() >= before + 4, "right click flashes the block's 4 chests, wanted " + Highlights.wanted(p).size());
		helper.succeed();
	}

	@GameTest
	public void evenToggleCallsSetEven(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		helper.assertTrue(GolemData.get(g).storage.even, "even by default");
		click(menu, p, 0, 5, 0, PICKUP);
		helper.assertTrue(!GolemData.get(g).storage.even, "toggle turned even sorting off");
		helper.assertTrue(name(at(menu, 0, 5)).contains("off"), "the button shows off");
		helper.succeed();
	}

	@GameTest
	public void startSideCyclesOnTheSettingsPage(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		helper.assertTrue(new GolemData().storage.direction == StoragePlanData.Direction.NORTH, "north by default");
		helper.assertTrue(StoragePlan.setDirection(helper.getLevel(), g, StoragePlanData.Direction.NORTH), "set north");
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 0, 4, 0, PICKUP); // Plan settings
		helper.assertTrue(name(at(menu, 2, 4)).equals("Starts at: North"), "the button shows north: " + name(at(menu, 2, 4)));
		StoragePlanData.Direction[] want = {StoragePlanData.Direction.EAST, StoragePlanData.Direction.SOUTH, StoragePlanData.Direction.WEST, StoragePlanData.Direction.NORTH};
		for (int i = 0; i < want.length; i++) {
			StoragePlanData.Direction d = want[i];
			helper.runAfterDelay(5L * (i + 1) - 1, () -> { // 5 ticks apart: past the double-click debounce
				click(menu, p, 2, 4, 0, PICKUP);
				helper.assertTrue(GolemData.get(g).storage.direction == d, "the click turned to " + d);
				helper.assertTrue(name(at(menu, 2, 4)).toLowerCase().contains(d.id), "the button shows " + d.id);
				if (d == StoragePlanData.Direction.NORTH) helper.succeed();
			});
		}
	}

	@GameTest
	public void replanComparesThenKeepsOrApplies(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemData d = GolemData.get(g);
		int over = StoragePlanData.code(StorageCategories.OVERFLOW, 0);
		d.storage.plan.replaceAll((k, v) -> over);
		GolemData.save(g, d);
		Map<Long, Integer> before = new LinkedHashMap<>(GolemData.get(g).storage.plan);
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 0, 6, 0, PICKUP);
		// category 12 (Overflow) sits at the 4th cell of the second legend row: row 2 + 12 / 9 = 3, col 3
		helper.assertTrue(name(at(menu, 3, 3)).startsWith("Overflow: 6 → "), "the comparison lists Overflow 6 -> n, got " + name(at(menu, 3, 3)));
		helper.assertTrue(name(at(menu, 5, 2)).contains("Apply") && name(at(menu, 5, 6)).contains("Keep"), "Apply and Keep buttons");
		helper.assertTrue(GolemData.get(g).storage.plan.equals(before), "showing the comparison changes nothing");
		click(menu, p, 5, 6, 0, PICKUP);
		helper.assertTrue(GolemData.get(g).storage.plan.equals(before), "Keep leaves the plan");
		click(menu, p, 0, 6, 0, PICKUP);
		click(menu, p, 5, 2, 0, PICKUP);
		helper.assertTrue(!GolemData.get(g).storage.plan.equals(before), "Apply re-plans");
		helper.assertTrue(StoragePlan.get(helper.getLevel(), g).blocks().size() == 2, "plan is usable");
		helper.succeed();
	}

	@GameTest
	public void layoutSlotsSaveLoadClear(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = blockPage(helper, g, p, 4);
		click(menu, p, 0, 7, 0, PICKUP);
		click(menu, p, 3, 2, 0, PICKUP); // save slot 1 (unpainted layout)
		helper.assertTrue(GolemData.get(g).storage.slotUsed(0), "slot 1 saved");
		helper.assertTrue(name(at(menu, 2, 2)).startsWith("Slot 1: 6 chests"), "slot shows its chest count, got " + name(at(menu, 2, 2)));
		click(menu, p, 0, 0, 0, PICKUP);
		click(menu, p, 1, 1, 0, PICKUP);
		click(menu, p, 1, 0, 0, SHIFT);
		helper.assertTrue(painted(helper, g, 1) == 4, "painted");
		click(menu, p, 0, 7, 0, PICKUP);
		click(menu, p, 4, 2, 0, PICKUP); // load slot 1
		helper.assertTrue(painted(helper, g, 1) == 0, "load restored the unpainted layout, painted " + painted(helper, g, 1));
		click(menu, p, 5, 2, 0, PICKUP); // clear
		helper.assertTrue(!GolemData.get(g).storage.slotUsed(0), "slot cleared");
		helper.succeed();
	}

	@GameTest
	public void bannerAndHints(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		helper.setBlock(new BlockPos(6, 1, 3), Blocks.CHEST);
		GolemMenu menu = open(helper, g, p);
		helper.assertTrue(name(at(menu, 0, 2)).contains("1 new chest is Overflow. Re-plan to use them."), "banner, got " + name(at(menu, 0, 2)));
		helper.assertTrue(glows(at(menu, 0, 6)), "Re-plan is highlighted");
		GolemData d = GolemData.get(g);
		d.autoSort = false;
		GolemData.save(g, d);
		click(menu, p, 0, 0, 0, PICKUP); // Back (Overview -> Settings)
		helper.assertTrue(!menu.inStorage() && menu.tab() == Tab.SETTINGS, "Back leaves the storage pages");
		click(menu, p, 3, 4, 0, PICKUP);
		helper.assertTrue(name(at(menu, 3, 4)).equals("Auto sort is off"), "hint without Auto sort");
		click(menu, p, 3, 4, 0, PICKUP);
		helper.assertTrue(GolemData.get(g).autoSort && menu.inStorage(), "the hint turns Auto sort on");
		helper.succeed();
	}

	@GameTest
	public void tallBlockPagesThroughParts(GameTestHelper helper) {
		floor(helper);
		helper.setBlock(INPUT, Blocks.CHEST);
		for (int y = 1; y <= 4; y++) helper.setBlock(new BlockPos(4, y, 2), Blocks.CHEST);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		d.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 4, 3)));
		d.autoSort = true;
		GolemData.save(g, d);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 1, 0, 0, PICKUP);
		helper.assertTrue(name(at(menu, 0, 4)).equals("Next part"), "4 layers need 2 parts, button: " + name(at(menu, 0, 4)));
		int first = 0;
		for (int r = 1; r <= 3; r++) if (name(at(menu, r, 0)).contains("›")) first++;
		helper.assertTrue(first == 3, "first part has 3 rows of chests, got " + first);
		click(menu, p, 0, 4, 0, PICKUP);
		int second = 0;
		for (int r = 1; r <= 3; r++) if (name(at(menu, r, 0)).contains("›")) second++;
		helper.assertTrue(second == 1, "second part has the remaining chest, got " + second);
		helper.succeed();
	}

	@GameTest
	public void storageButtonIsChestSorterOnly(GameTestHelper helper) {
		floor(helper);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 3));
		GolemService.changeProfession(helper.getLevel(), g, CopperGolemsRevamped.id("cleaner"));
		ServerPlayer p = player(helper, g);
		GolemMenu menu = new GolemMenu(1, p.getInventory(), g, Tab.SETTINGS);
		helper.assertTrue(!name(at(menu, 3, 4)).equals("Storage plan"), "no Storage plan button for the Cleaner");
		click(menu, p, 3, 4, 0, PICKUP);
		helper.assertTrue(!menu.inStorage(), "not in storage");
		helper.succeed();
	}

	@GameTest
	public void otherClickTypesChangeNothing(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = blockPage(helper, g, p, 3);
		String[] names = new String[54];
		for (int i = 0; i < 54; i++) names[i] = name(menu.slots.get(i).getItem());
		ContainerInput[] others = {ContainerInput.SWAP, ContainerInput.THROW, ContainerInput.PICKUP_ALL, ContainerInput.CLONE, ContainerInput.QUICK_CRAFT};
		for (ContainerInput in : others) {
			for (int slot : new int[] {1, 9, 36, 40, 45, 53}) {
				menu.clicked(slot, 0, in, p);
				menu.clicked(slot, 1, in, p);
			}
		}
		helper.assertTrue(menu.getCarried().isEmpty(), "nothing on the cursor");
		for (int i = 0; i < p.getInventory().getContainerSize(); i++) helper.assertTrue(p.getInventory().getItem(i).isEmpty(), "inventory slot " + i + " stays empty");
		for (int i = 0; i < 54; i++) helper.assertTrue(name(menu.slots.get(i).getItem()).equals(names[i]), "cell " + i + " changed to " + name(menu.slots.get(i).getItem()));
		helper.assertTrue(painted(helper, g, 1) == 0, "nothing painted");
		helper.succeed();
	}

	@GameTest
	public void doubleClickIsDebounced(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 0, 5, 0, PICKUP);
		click(menu, p, 0, 5, 0, PICKUP);
		helper.assertTrue(!GolemData.get(g).storage.even, "two clicks in one tick toggle once");
		helper.succeed();
	}

	@GameTest
	public void overviewPagesBeyond45Blocks(GameTestHelper helper) {
		floor(helper);
		var level = helper.getLevel();
		// The structure is 8x8x8; chests beyond it sit in neighbouring tests' boxes (their floor/clear calls dropped one). So 4x4x3 = 48
		// chests stay inside the box on a spacing-2 lattice (x, z even; y odd), never face-adjacent to each other or to the input.
		BlockPos in = helper.absolutePos(new BlockPos(1, 1, 7));
		level.setBlockAndUpdate(in, Blocks.CHEST.defaultBlockState());
		for (int y = 1; y <= 5; y += 2) for (int x = 0; x <= 6; x += 2) for (int z = 0; z <= 6; z += 2) level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)), Blocks.CHEST.defaultBlockState());
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 6));
		GolemService.changeProfession(level, g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, in);
		d.assignments.put("area_a", helper.absolutePos(new BlockPos(0, 0, 0)));
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 6, 6)));
		d.autoSort = true;
		GolemData.save(g, d);
		helper.assertTrue(StoragePlan.replan(level, g), "plan made");
		helper.assertTrue(view(helper, g).blocks().size() == 48, "48 single-chest blocks, got " + view(helper, g).blocks().size());
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		helper.assertTrue(name(at(menu, 5, 8)).equals("Block 45") && name(at(menu, 0, 3)).equals("Next page"), "page 1 holds 45 blocks, got " + name(at(menu, 5, 8)));
		click(menu, p, 0, 3, 0, PICKUP);
		helper.assertTrue(name(at(menu, 1, 0)).equals("Block 46") && name(at(menu, 1, 2)).equals("Block 48") && !name(at(menu, 1, 3)).startsWith("Block"), "page 2 holds blocks 46..48");
		click(menu, p, 1, 0, 0, PICKUP);
		helper.assertTrue(name(at(menu, 0, 2)).contains("Block 46 of 48"), "opened block 46, got " + name(at(menu, 0, 2)));
		helper.succeed();
	}

	@GameTest
	public void columnsShiftClickPaintsTheColumn(GameTestHelper helper) {
		floor(helper);
		helper.setBlock(INPUT, Blocks.CHEST);
		for (int x = 4; x <= 5; x++) for (int y = 1; y <= 2; y++) helper.setBlock(new BlockPos(x, y, 2), Blocks.CHEST);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		d.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 4, 3)));
		d.autoSort = true;
		GolemData.save(g, d);
		helper.assertTrue(StoragePlan.setFillOrder(helper.getLevel(), g, StoragePlanData.FillOrder.COLUMNS), "columns plan");
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 1, 0, 0, PICKUP);
		click(menu, p, 4, 3, 0, PICKUP);
		click(menu, p, 1, 0, 0, SHIFT);
		int n = 0, xs = 0;
		for (ChestView c : view(helper, g).blocks().get(0).chests()) if (c.painted()) {
			n++;
			xs += c.pos().getX();
		}
		helper.assertTrue(n == 2 && xs == 2 * helper.absolutePos(new BlockPos(4, 1, 2)).getX(), "shift+left paints the two chests of one column, painted " + n);
		helper.succeed();
	}

	@GameTest
	public void pagesRefreshAfterExternalChange(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = blockPage(helper, g, p, -1);
		BlockPos pos = chest(helper, g, 1, 0).pos();
		helper.assertTrue(StoragePlan.paint(helper.getLevel(), g, pos, 3), "painted from outside");
		for (int i = 0; i < 20; i++) menu.broadcastChanges();
		var lore = at(menu, 1, 0).get(DataComponents.LORE);
		boolean found = false;
		for (var line : lore.lines()) found |= line.getString().contains("painted by you");
		helper.assertTrue(found, "the page shows the outside paint after 20 ticks of refresh");
		helper.succeed();
	}

	private static CopperGolem plain(GameTestHelper helper, int maxY) {
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		d.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, maxY, 3)));
		d.autoSort = true;
		GolemData.save(g, d);
		helper.assertTrue(StoragePlan.replan(helper.getLevel(), g), "plan made");
		return g;
	}

	private static boolean isChestCell(GolemMenu menu, int row, int col) {
		return name(at(menu, row, col)).contains("\u203A");
	}

	@GameTest
	public void doubleChestsAlongXAreOneColumnTwoRows(GameTestHelper helper) {
		floor(helper);
		helper.setBlock(INPUT, Blocks.CHEST);
		for (int z = 1; z <= 2; z++) {
			helper.setBlock(new BlockPos(2, 1, z), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.LEFT));
			helper.setBlock(new BlockPos(3, 1, z), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH).setValue(ChestBlock.TYPE, ChestType.RIGHT));
		}
		CopperGolem g = plain(helper, 0);
		helper.assertTrue(view(helper, g).blocks().size() == 1 && view(helper, g).blocks().get(0).chests().size() == 2, "one block of two double chests");
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 1, 0, 0, PICKUP);
		helper.assertTrue(isChestCell(menu, 1, 0) && isChestCell(menu, 2, 0) && !isChestCell(menu, 1, 1),
			"two doubles side by side along X (1 wide, 2 deep) are one column of two rows, not one row of two");
		helper.succeed();
	}

	@GameTest
	public void shiftRowsEqualPlannerUnitsInADeepBlock(GameTestHelper helper) {
		floor(helper);
		helper.setBlock(INPUT, Blocks.CHEST);
		for (int x = 2; x <= 4; x++) for (int z = 1; z <= 2; z++) helper.setBlock(new BlockPos(x, 1, z), Blocks.CHEST);
		CopperGolem g = plain(helper, 0);
		helper.assertTrue(view(helper, g).blocks().size() == 1 && view(helper, g).blocks().get(0).d() == 2, "one block, 2 deep");
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 1, 0, 0, PICKUP);
		click(menu, p, 4, 3, 0, PICKUP);
		for (int row = 1; row <= 2; row++) {
			click(menu, p, row, 1, 0, SHIFT);
			java.util.List<ChestView> painted = new java.util.ArrayList<>();
			for (ChestView c : view(helper, g).blocks().get(0).chests()) if (c.painted()) painted.add(c);
			helper.assertTrue(painted.size() == 3, "a whole row of 3 painted, got " + painted.size());
			int unit = painted.get(0).unit();
			for (ChestView c : view(helper, g).blocks().get(0).chests()) helper.assertTrue(c.painted() == (c.unit() == unit), "painted chests are exactly one planner unit");
			click(menu, p, row, 1, 1, SHIFT);
			helper.assertTrue(painted(helper, g, 0) == 0, "shift+right hands the same row back");
		}
		helper.succeed();
	}

	@GameTest
	public void applyAfterChangeShowsNewComparison(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 0, 6, 0, PICKUP);
		helper.assertTrue(StoragePlan.paint(helper.getLevel(), g, chest(helper, g, 1, 0).pos(), 3), "outside paint");
		click(menu, p, 5, 2, 0, PICKUP);
		helper.assertTrue(name(at(menu, 5, 2)).contains("Apply"), "still on the comparison after a changed hall");
		helper.runAfterDelay(6, () -> { // past the double-click debounce
			click(menu, p, 5, 2, 0, PICKUP);
			helper.assertTrue(!name(at(menu, 5, 2)).contains("Apply"), "the second Apply installs the new preview and leaves the page");
			helper.succeed();
		});
	}

	@GameTest
	public void loadMakesAnotherPlayersPreviewStale(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer a = player(helper, g);
		ServerPlayer b = player(helper, g);
		GolemMenu menuA = open(helper, g, a);
		GolemMenu menuB = open(helper, g, b);
		GolemData d = GolemData.get(g);
		d.storage.saveSlot(0);
		GolemData.save(g, d);
		click(menuA, a, 0, 6, 0, PICKUP); // A previews
		click(menuB, b, 0, 7, 0, PICKUP);
		click(menuB, b, 4, 2, 0, PICKUP); // B loads slot 1
		click(menuA, a, 5, 2, 0, PICKUP); // A applies the old preview: refused, shows a new comparison
		helper.assertTrue(name(at(menuA, 5, 2)).contains("Apply"), "A's stale preview was not installed; A sees a new comparison");
		helper.succeed();
	}

	@GameTest
	public void openBlockStaysTheSameBlock(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = blockPage(helper, g, p, -1);
		helper.assertTrue(name(at(menu, 0, 2)).contains("Block 2 of 2"), "block 2 open");
		// the nearer block disappears: the open block is now block 1 of 1 and stays open
		for (int x = 2; x <= 3; x++) helper.setBlock(new BlockPos(x, 1, 3), Blocks.AIR);
		StoragePlan.invalidate(g);
		for (int i = 0; i < 20; i++) menu.broadcastChanges();
		helper.assertTrue(menu.inStorage() && isChestCell(menu, 1, 3) && !isChestCell(menu, 1, 4), "the 4-chest block is still shown, got " + name(at(menu, 0, 2)));
		helper.succeed();
	}

	/**
	 * A real hall with the input in the middle: four walls of 6 x 6 chests (x = 0, 2, 4, 6; z 0..5; y 1..6), the input at
	 * the aisle end between the two middle walls. The block order ignores the input: the overview lists the walls from the
	 * default start side (North: all walls tie on z, the lowest x first, x = 0) to the other end, each cell's lore matches the planned categories of that wall, every
	 * category lies in one run of walls, and moving the input chest changes no chest's category.
	 */
	@GameTest
	public void overviewFollowsTheAreaCornersNotTheInput(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
		for (int x = 0; x < 8; x++) for (int y = 1; y < 8; y++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
		BlockPos input = new BlockPos(3, 1, 7);
		helper.setBlock(input, Blocks.CHEST);
		for (int x = 0; x <= 6; x += 2) for (int y = 1; y <= 6; y++) for (int z = 0; z <= 5; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.CHEST);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 6));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(input));
		d.assignments.put("area_a", helper.absolutePos(new BlockPos(0, 0, 0)));
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(6, 4, 5)));
		d.autoSort = true;
		GolemData.save(g, d);
		helper.assertTrue(StoragePlan.replan(helper.getLevel(), g), "the plan is made");
		Map<Long, Integer> plan = GolemData.get(g).storage.plan;
		helper.assertTrue(plan.size() == 144, "planned chests " + plan.size());
		// categories per physical wall (index x / 2)
		int[][] per = new int[4][StorageCategories.ALL.size()];
		for (int x = 0; x <= 6; x += 2) for (int y = 1; y <= 6; y++) for (int z = 0; z <= 5; z++) {
			per[x / 2][StoragePlanData.catOf(plan.get(helper.absolutePos(new BlockPos(x, y, z)).asLong()))]++;
		}
		for (int cat = 0; cat < StorageCategories.ALL.size(); cat++) {
			int lo = -1, hi = -1;
			for (int w = 0; w < 4; w++) if (per[w][cat] > 0) {
				if (lo < 0) lo = w;
				hi = w;
			}
			for (int w = lo; w >= 0 && w <= hi; w++) helper.assertTrue(per[w][cat] > 0, StorageCategories.catName(cat) + " is split across the walls: " + java.util.Arrays.deepToString(per));
		}
		// the overview: cell i shows the wall at walk position i
		GolemMenu menu = open(helper, g, player(helper, g));
		java.util.List<String> shown = new java.util.ArrayList<>();
		for (int i = 0; i < 4; i++) {
			StringBuilder sb = new StringBuilder();
			for (var line : at(menu, 1, i).get(DataComponents.LORE).lines()) if (line.getString().contains(": ") && line.getString().matches(".*chests?")) sb.append(line.getString()).append("; ");
			shown.add(sb.toString());
		}
		java.util.List<String> byWall = new java.util.ArrayList<>();
		for (int w = 0; w < 4; w++) {
			StringBuilder sb = new StringBuilder();
			for (int r = 0; r < per[w].length; r++) if (per[w][StorageCategories.ORDER[r]] > 0) sb.append(StorageCategories.catName(StorageCategories.ORDER[r])).append(": ").append(per[w][StorageCategories.ORDER[r]]).append(per[w][StorageCategories.ORDER[r]] == 1 ? " chest" : " chests").append("; ");
			byWall.add(sb.toString());
		}
		helper.assertTrue(shown.equals(byWall), "overview " + shown + " vs walls by x " + byWall);
		helper.assertTrue(!name(at(menu, 1, 4)).startsWith("Block"), "four blocks");
		// the input is only a pickup point: other input chests give the same plan
		Map<Long, Integer> before = new java.util.HashMap<>(plan);
		for (BlockPos other : new BlockPos[] {new BlockPos(1, 1, 7), new BlockPos(7, 1, 3)}) {
			helper.setBlock(other, Blocks.CHEST);
			GolemData d2 = GolemData.get(g);
			d2.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(other));
			GolemData.save(g, d2);
			helper.assertTrue(StoragePlan.replan(helper.getLevel(), g), "re-planned");
			helper.assertTrue(GolemData.get(g).storage.plan.equals(before), "the plan does not depend on the input at " + other);
		}
		helper.succeed();
	}

	/** The Plan settings page has "Across the wall" next to Start side: it toggles West/East (for a North/South start side) and re-plans. */
	@GameTest
	public void acrossTheWallToggleOnTheSettingsPage(GameTestHelper helper) {
		CopperGolem g = hall(helper);
		ServerPlayer p = player(helper, g);
		helper.assertTrue(StoragePlan.setDirection(helper.getLevel(), g, StoragePlanData.Direction.NORTH), "set north");
		helper.assertTrue(StoragePlan.setAcross(helper.getLevel(), g, StoragePlanData.Direction.WEST), "set west");
		GolemMenu menu = open(helper, g, p);
		click(menu, p, 0, 4, 0, PICKUP); // Plan settings
		helper.assertTrue(name(at(menu, 2, 6)).equals("Across the wall: West"), "shows west: " + name(at(menu, 2, 6)));
		click(menu, p, 2, 6, 0, PICKUP);
		helper.assertTrue(GolemData.get(g).storage.across == StoragePlanData.Direction.EAST, "the click turned to east");
		helper.assertTrue(name(at(menu, 2, 6)).equals("Across the wall: East"), "shows east: " + name(at(menu, 2, 6)));
		helper.succeed();
	}
}

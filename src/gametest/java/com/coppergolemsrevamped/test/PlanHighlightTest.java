package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.highlight.Highlight;
import com.coppergolemsrevamped.highlight.HighlightCommand;
import com.coppergolemsrevamped.highlight.HighlightSettings;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;
import com.coppergolemsrevamped.highlight.Highlights;
import com.coppergolemsrevamped.highlight.PlanHighlights;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.mojang.serialization.JsonOps;

import java.util.List;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;

/** The storage plan's highlight source (Show: Categories / Sorting status) and the category setting. */
public class PlanHighlightTest {
	private static final BlockPos INPUT = new BlockPos(1, 1, 5);
	private static final BlockPos STONE_CHEST = new BlockPos(3, 1, 1);   // Stone, holds stone: sorted
	private static final BlockPos DIRT_CHEST = new BlockPos(6, 1, 3);    // Earth, holds stone: wrong
	private static final BlockPos EMPTY_CHEST = new BlockPos(4, 1, 1);   // Wood, empty
	private static final BlockPos FRESH_CHEST = new BlockPos(5, 1, 1);   // not in the plan: fresh Overflow

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper, Vec3 at) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		Highlights.forget(p);
		p.setPos(helper.absoluteVec(at));
		return p;
	}

	private static void chest(GameTestHelper helper, BlockPos pos, Item content) {
		helper.setBlock(pos, Blocks.CHEST);
		ChestBlockEntity c = helper.getBlockEntity(pos, ChestBlockEntity.class);
		if (content != null) c.setItem(0, new ItemStack(content, 5));
	}

	private static void hall(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
		for (int x = 0; x <= 7; x++) for (int y = 1; y <= 4; y++) for (int z = 0; z <= 7; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
		chest(helper, INPUT, null);
		chest(helper, STONE_CHEST, Items.STONE);
		chest(helper, DIRT_CHEST, Items.STONE);
		chest(helper, EMPTY_CHEST, null);
		chest(helper, FRESH_CHEST, null);
		CopperGolem golem = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 5));
		GolemService.changeProfession(helper.getLevel(), golem, ChestSorterProfession.ID);
		GolemData data = GolemData.get(golem);
		data.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		data.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		data.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		data.autoSort = true;
		data.storage.plan.put(helper.absolutePos(STONE_CHEST).asLong(), StoragePlanData.code(0, 0));
		data.storage.plan.put(helper.absolutePos(DIRT_CHEST).asLong(), StoragePlanData.code(3, 0));
		data.storage.plan.put(helper.absolutePos(EMPTY_CHEST).asLong(), StoragePlanData.code(1, 0));
		GolemData.save(golem, data);
	}

	private static int colorAt(List<Highlight> hs, GameTestHelper helper, BlockPos rel) {
		for (Highlight h : hs) if (h.a().equals(helper.absolutePos(rel))) return h.argb();
		return 0;
	}

	private static List<Highlight> collect(ServerPlayer p, Show show, int range, int category) {
		HighlightSettings s = new HighlightSettings(show, range, true, false, category);
		HighlightSettings.set(p, s);
		return new PlanHighlights().collect(p, s);
	}

	private static int dye(int cat) {
		return 0xFF000000 | StorageCategories.color(cat).getTextureDiffuseColor();
	}

	@GameTest
	public void categoriesShowOneHighlightPerChestInRangeInTheCategoryColour(GameTestHelper helper) {
		hall(helper);
		List<Highlight> hs = collect(player(helper, new Vec3(4, 1, 3)), Show.CATEGORIES, 16, -1);
		helper.assertTrue(hs.size() == 4, "four chests (the input chest is not part of the plan): " + hs.size());
		helper.assertTrue(colorAt(hs, helper, STONE_CHEST) == dye(0), "stone colour");
		helper.assertTrue(colorAt(hs, helper, DIRT_CHEST) == dye(3), "earth colour");
		helper.assertTrue(colorAt(hs, helper, EMPTY_CHEST) == dye(1), "wood colour");
		helper.assertTrue(colorAt(hs, helper, FRESH_CHEST) == dye(StorageCategories.OVERFLOW), "fresh chests are Overflow");
		helper.succeed();
	}

	@GameTest
	public void statusColoursPerStatus(GameTestHelper helper) {
		hall(helper);
		List<Highlight> hs = collect(player(helper, new Vec3(4, 1, 3)), Show.STATUS, 16, -1);
		helper.assertTrue(colorAt(hs, helper, STONE_CHEST) == PlanHighlights.SORTED, "sorted green");
		helper.assertTrue(colorAt(hs, helper, DIRT_CHEST) == PlanHighlights.WRONG, "wrong red");
		helper.assertTrue(colorAt(hs, helper, EMPTY_CHEST) == PlanHighlights.EMPTY, "empty grey");
		helper.assertTrue(colorAt(hs, helper, FRESH_CHEST) == PlanHighlights.FRESH, "fresh yellow");
		helper.succeed();
	}

	@GameTest
	public void categoryFilterKeepsOnlyThatCategory(GameTestHelper helper) {
		hall(helper);
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		for (Show show : new Show[] {Show.CATEGORIES, Show.STATUS}) {
			List<Highlight> hs = collect(p, show, 16, 3);
			helper.assertTrue(hs.size() == 1 && colorAt(hs, helper, DIRT_CHEST) != 0, show + " filter Earth: " + hs.size());
		}
		helper.assertTrue(collect(p, Show.CATEGORIES, 16, 5).isEmpty(), "a category with no chest shows nothing");
		helper.succeed();
	}

	@GameTest
	public void rangeExcludesFarChests(GameTestHelper helper) {
		hall(helper);
		// the player stands left of the hall (the area inflated by the range still contains it); the dirt chest is 5.5 blocks away
		List<Highlight> hs = collect(player(helper, new Vec3(0.5, 1, 3)), Show.CATEGORIES, 4, -1);
		helper.assertTrue(colorAt(hs, helper, DIRT_CHEST) == 0, "far chest excluded");
		helper.assertTrue(colorAt(hs, helper, STONE_CHEST) != 0 && colorAt(hs, helper, EMPTY_CHEST) != 0, "near chests kept");
		helper.succeed();
	}

	@GameTest
	public void playerOutsideTheAreaGetsNothing(GameTestHelper helper) {
		hall(helper);
		helper.assertTrue(collect(player(helper, new Vec3(40, 1, 3)), Show.CATEGORIES, 8, -1).isEmpty(), "far from the area");
		helper.succeed();
	}

	@GameTest
	public void offShowsNothingAndNoAutoSortShowsNothing(GameTestHelper helper) {
		hall(helper);
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		helper.assertTrue(collect(p, Show.OFF, 16, -1).isEmpty(), "off");
		helper.assertTrue(!collect(p, Show.CATEGORIES, 16, -1).isEmpty(), "on");
		for (CopperGolem g : helper.getLevel().getEntitiesOfClass(CopperGolem.class, p.getBoundingBox().inflate(96))) {
			GolemData d = GolemData.get(g);
			d.autoSort = false;
			GolemData.save(g, d);
		}
		helper.assertTrue(collect(p, Show.CATEGORIES, 16, -1).isEmpty(), "auto sort off");
		helper.succeed();
	}

	@GameTest
	public void theDialogHasTheCategoryOptionAndSetCategoryWorks(GameTestHelper helper) {
		Dialog dialog = HighlightCommand.dialog(new HighlightSettings(Show.CATEGORIES, 8, true, false, 2));
		String text = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow().toString();
		helper.assertTrue(text.contains("\"Category\"") && text.contains("Brewing & magic") && text.contains("$(category)"), "dialog has the option and the template");
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		var server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set category 4");
		helper.assertTrue(HighlightSettings.get(p).category() == 4, "set category 4: " + HighlightSettings.get(p));
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set category all");
		helper.assertTrue(HighlightSettings.get(p).category() == -1, "set category all");
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set category 99");
		helper.assertTrue(HighlightSettings.get(p).category() == -1, "a bad index changes nothing");
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set all status range 10 walls true debug false category 7");
		HighlightSettings s = HighlightSettings.get(p);
		helper.assertTrue(s.show() == Show.STATUS && s.category() == 7 && s.range() == 10, "set all with category " + s);
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set all off range 6 walls true debug false");
		s = HighlightSettings.get(p);
		helper.assertTrue(s.show() == Show.OFF && s.category() == 7 && s.range() == 6, "the old template keeps the category " + s);
		helper.succeed();
	}

	@GameTest
	public void doubleChestOutlinesBothHalves(GameTestHelper helper) {
		hall(helper);
		for (int i = 0; i < 2; i++) {
			helper.setBlock(new BlockPos(4 + i, 1, 3), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
				.setValue(ChestBlock.TYPE, i == 0 ? ChestType.LEFT : ChestType.RIGHT));
		}
		List<Highlight> hs = collect(player(helper, new Vec3(4, 1, 3)), Show.CATEGORIES, 16, -1);
		int a = colorAt(hs, helper, new BlockPos(4, 1, 3)), b = colorAt(hs, helper, new BlockPos(5, 1, 3));
		helper.assertTrue(a != 0 && a == b, "both halves in one colour: " + a + " / " + b);
		long n = hs.stream().filter(h -> h.a().equals(helper.absolutePos(new BlockPos(4, 1, 3)))).count();
		helper.assertTrue(n == 1, "no duplicate positions: " + n);
		helper.succeed();
	}

	@GameTest
	public void outOfRangeCategoryIsClampedAndLabelled(GameTestHelper helper) {
		var obj = new com.google.gson.JsonObject();
		obj.addProperty("category", 99);
		helper.assertTrue(HighlightSettings.CODEC.parse(JsonOps.INSTANCE, obj).getOrThrow().category() == -1, "99 decodes to all");
		helper.assertTrue(HighlightCommand.describe(new HighlightSettings(Show.STATUS, 8, true, false, 99)).contains("category all"), "describe is bounds-safe");
		helper.succeed();
	}
}

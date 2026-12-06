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
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters;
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
		AutoSorters.refresh(helper.getLevel(), golem, data); // normally done by the golem's tick
	}

	private static int colorAt(List<Highlight> hs, GameTestHelper helper, BlockPos rel) {
		for (Highlight h : hs) if (h.a().equals(helper.absolutePos(rel))) return h.argb();
		return 0;
	}

	private static List<Highlight> collect(ServerPlayer p, Show show, int range, int category) {
		HighlightSettings s = new HighlightSettings(show, range, true, false, category, false); // labels have their own tests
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
		// neighbouring tests' halls (registered golems of finished tests) may lie within the range of the player: count this test's own
		long own = hs.stream().filter(h -> helper.getBounds().contains(h.a().getX(), h.a().getY(), h.a().getZ())).count();
		helper.assertTrue(own == 4, "four chests (the input chest is not part of the plan): " + own);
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

	/** The range decides how close the player must be to the area; then every chest shows, however far from the player. */
	@GameTest
	public void withinRangeOfTheAreaEveryChestShowsBeyondNone(GameTestHelper helper) {
		hall(helper);
		// the player stands left of the hall (3 blocks from the area box); the dirt chest is 5.5 blocks away, beyond the range of 4
		List<Highlight> hs = collect(player(helper, new Vec3(-0.5, 1, 3)), Show.CATEGORIES, 4, -1);
		helper.assertTrue(colorAt(hs, helper, DIRT_CHEST) != 0, "far chest shown too");
		helper.assertTrue(colorAt(hs, helper, STONE_CHEST) != 0 && colorAt(hs, helper, EMPTY_CHEST) != 0, "near chests shown");
		List<Highlight> none = collect(player(helper, new Vec3(-5.5, 1, 3)), Show.CATEGORIES, 4, -1);
		helper.assertTrue(colorAt(none, helper, DIRT_CHEST) == 0 && colorAt(none, helper, STONE_CHEST) == 0, "beyond the range of the area: nothing");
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

	/**
	 * The halls come from the registry, not from an entity scan around the player: a golem far above its hall (assignments have
	 * no range limit) still gets its hall highlighted, and an entry that was not refreshed for EXPIRY ticks no longer counts.
	 */
	@GameTest
	public void hallIsFoundWhereverItsGolemIsAndEntriesExpire(GameTestHelper helper) {
		hall(helper);
		CopperGolem golem = helper.getLevel().getEntitiesOfClass(CopperGolem.class, helper.getBounds().inflate(2)).get(0);
		golem.setPos(golem.getX(), golem.getY() + 150, golem.getZ());
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		helper.assertTrue(!collect(p, Show.CATEGORIES, 16, -1).isEmpty(), "hall found with its golem 150 blocks away");
		AutoSorters.remove(golem);
		helper.assertTrue(collect(p, Show.CATEGORIES, 16, -1).isEmpty(), "a removed entry gives nothing");
		AutoSorters.refresh(helper.getLevel(), golem, GolemData.get(golem));
		helper.assertTrue(AutoSorters.near(helper.getLevel(), helper.getBounds().inflate(2), null).size() >= 1, "re-registered");
		helper.succeed();
	}

	private static List<Highlight> collectLabels(GameTestHelper helper, ServerPlayer p, Show show, int category, boolean labels) {
		HighlightSettings s = new HighlightSettings(show, 16, true, false, category, labels);
		HighlightSettings.set(p, s);
		return new PlanHighlights().collect(p, s).stream().filter(h -> h.kind() == Highlight.Kind.TEXT && helper.getBounds().inflate(1).contains(h.a().getX(), h.a().getY(), h.a().getZ())).toList(); // own hall only: finished neighbours stay registered a while
	}

	private static String textAt(List<Highlight> ls, GameTestHelper helper, BlockPos chestRel) {
		BlockPos above = helper.absolutePos(chestRel).above();
		for (Highlight h : ls) if (h.a().equals(above)) return h.text();
		return null;
	}

	/** One label per category run above the chests, in the category name and colour; fresh chests say New; status adds the wrong count. */
	@GameTest
	public void labelsNameEachRunAndStatusAddsTheWrongCount(GameTestHelper helper) {
		hall(helper);
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		List<Highlight> ls = collectLabels(helper, p, Show.CATEGORIES, -1, true);
		helper.assertTrue(ls.size() == 4, "four runs, four labels: " + ls);
		String earth = textAt(ls, helper, DIRT_CHEST);
		helper.assertTrue(StorageCategories.catName(3).equals(earth), "category name only: " + earth);
		helper.assertTrue("New \u2014 Overflow".equals(textAt(ls, helper, FRESH_CHEST)), "fresh: " + textAt(ls, helper, FRESH_CHEST));
		helper.assertTrue(ls.stream().anyMatch(h -> h.argb() == dye(3)), "category colour");
		List<Highlight> st = collectLabels(helper, p, Show.STATUS, -1, true);
		String wrong = textAt(st, helper, DIRT_CHEST);
		helper.assertTrue(wrong != null && wrong.endsWith(" \u00b7 1 wrong"), "status suffix: " + wrong);
		helper.assertTrue(!textAt(st, helper, STONE_CHEST).contains("wrong"), "sorted run has no suffix");
		helper.assertTrue(collectLabels(helper, p, Show.CATEGORIES, 3, true).size() == 1, "category filter applies to labels");
		helper.assertTrue(collectLabels(helper, p, Show.CATEGORIES, -1, false).isEmpty(), "labels off: none");
		// sub-categories of one category share a label
		var Sd = com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.Status.SORTED;
		List<Highlight> subs = PlanHighlights.labels(List.of(
			new com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView(new BlockPos(0, 1, 0), 3, 0, false, Sd, false, 1),
			new com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView(new BlockPos(1, 1, 0), 3, 1, false, Sd, false, 1)), Show.CATEGORIES, null);
		helper.assertTrue(subs.size() == 1 && subs.get(0).text().equals(StorageCategories.catName(3)), "two subs, one category label: " + subs);
		helper.succeed();
	}

	/** Pure cone check: ahead shows, behind and far sideways do not, near always shows. */
	@GameTest
	public void labelConeCheck(GameTestHelper helper) {
		Vec3 eye = new Vec3(0, 0, 0), look = new Vec3(0, 0, 1);
		helper.assertTrue(Highlights.labelVisible(eye, look, new Vec3(0, 0, 10)), "straight ahead");
		helper.assertTrue(Highlights.labelVisible(eye, look, new Vec3(5, 0, 10)), "27 degrees off");
		helper.assertTrue(!Highlights.labelVisible(eye, look, new Vec3(10, 0, 5)), "63 degrees off");
		helper.assertTrue(!Highlights.labelVisible(eye, look, new Vec3(0, 0, -10)), "behind");
		helper.assertTrue(Highlights.labelVisible(eye, look, new Vec3(0, 0, -2)), "behind but within 3 blocks");
		helper.succeed();
	}

	/** Pure Y rule: labels show from lowest-1 to highest+1. */
	@GameTest
	public void labelHeightRangeBoundaries(GameTestHelper helper) {
		helper.assertTrue(Highlights.labelHeightVisible(10, 14, 9), "lowest-1 shown");
		helper.assertTrue(!Highlights.labelHeightVisible(10, 14, 8), "lowest-2 hidden");
		helper.assertTrue(Highlights.labelHeightVisible(10, 14, 15), "highest+1 shown");
		helper.assertTrue(!Highlights.labelHeightVisible(10, 14, 16), "highest+2 hidden");
		helper.assertTrue(Highlights.labelHeightVisible(10, 14, 12), "inside shown");
		helper.succeed();
	}

	/** In the pipeline: a player far below or above the area gets outlines but no labels; inside, labels. */
	@GameTest
	public void labelsNeedThePlayerAtTheAreasHeight(GameTestHelper helper) {
		hall(helper);
		HighlightSettings hs = new HighlightSettings(Show.CATEGORIES, 16, true, false, -1, true);
		java.util.function.Predicate<Highlight> mine = h -> h.kind() == Highlight.Kind.TEXT && helper.getBounds().inflate(1).contains(h.a().getX(), h.a().getY(), h.a().getZ());
		for (double dy : new double[] {-3, 3}) {
			ServerPlayer p = player(helper, new Vec3(4, 1 + dy, 7.5)); // area is y 0 only: feet block -2 or 4
			HighlightSettings.set(p, hs);
			p.setYRot(180);
			Highlights.update(p);
			helper.assertTrue(Highlights.wanted(p).stream().noneMatch(mine), "dy " + dy + ": no labels");
		}
		ServerPlayer in = player(helper, new Vec3(4, 1, 7.5));
		HighlightSettings.set(in, hs);
		in.setYRot(180);
		Highlights.update(in);
		helper.assertTrue(Highlights.wanted(in).stream().anyMatch(mine), "inside: labels");
		helper.succeed();
	}

	/** In the pipeline: looking away, plan labels vanish (outlines stay); looking at the hall they show. */
	@GameTest
	public void labelsAreConeFilteredPerPlayer(GameTestHelper helper) {
		hall(helper);
		ServerPlayer p = player(helper, new Vec3(4, 1, 7.5));
		HighlightSettings.set(p, new HighlightSettings(Show.CATEGORIES, 16, true, false, -1, true));
		p.setYRot(0); // south (+z): away from the chests at z 1..3
		p.setXRot(0);
		Highlights.update(p);
		java.util.function.Predicate<Highlight> mine = h -> helper.getBounds().inflate(1).contains(h.a().getX(), h.a().getY(), h.a().getZ());
		helper.assertTrue(Highlights.wanted(p).stream().noneMatch(h -> h.kind() == Highlight.Kind.TEXT && mine.test(h)), "looking away: no labels");
		helper.assertTrue(Highlights.wanted(p).stream().anyMatch(h -> h.kind() == Highlight.Kind.BLOCK && mine.test(h)), "outlines stay");
		p.setYRot(180); // north (-z): towards the hall
		Highlights.update(p);
		helper.assertTrue(Highlights.wanted(p).stream().anyMatch(h -> h.kind() == Highlight.Kind.TEXT && mine.test(h)), "looking at the hall: labels");
		helper.succeed();
	}

	/** While a flash is on, the player's plan outlines and labels are suppressed; afterwards they come back. */
	@GameTest
	public void flashHidesPlanHighlightsForThatPlayer(GameTestHelper helper) {
		hall(helper);
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		HighlightSettings.set(p, new HighlightSettings(Show.CATEGORIES, 16, true, false, -1, true));
		p.setYRot(180);
		Highlights.update(p);
		java.util.function.Predicate<Highlight> mine = h -> helper.getBounds().inflate(1).contains(h.a().getX(), h.a().getY(), h.a().getZ());
		helper.assertTrue(Highlights.wanted(p).stream().filter(mine).count() > 2, "plan shown before");
		Highlight box = Highlight.block(helper.absolutePos(STONE_CHEST), 0xFFFFD700, true, 0.012);
		Highlight name = Highlight.text(helper.absoluteVec(new Vec3(3.5, 2.5, 1.5)), "Stone Bricks", 0xFFFFD700);
		Highlights.flash(p, List.of(box, name), 100);
		Highlights.update(p);
		List<Highlight> during = Highlights.wanted(p).stream().filter(mine).toList();
		helper.assertTrue(during.size() == 2 && during.contains(box) && during.contains(name), "only the flash and its name label: " + during);
		helper.assertTrue(Highlights.sent(p).stream().filter(mine).count() == 2, "client shows only those");
		Highlights.unflash(p, List.of(box, name));
		Highlights.update(p);
		helper.assertTrue(Highlights.wanted(p).stream().filter(mine).count() > 2 && !Highlights.wanted(p).contains(name), "plan back after the flash");
		helper.succeed();
	}

	/** Contiguous chests of one category share a label (sub-categories do not split it); a gap starts a new one; other categories are separate. */
	@GameTest
	public void labelRunsAreContiguous(GameTestHelper helper) {
		java.util.function.BiFunction<Integer, Integer, com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView> c = (x, cat) ->
			new com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView(new BlockPos(x, 1, 0), cat, 0, false,
				com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.Status.SORTED, false, 1);
		List<Highlight> ls = PlanHighlights.labels(List.of(c.apply(0, 0), c.apply(1, 0), c.apply(2, 0), c.apply(3, 1), c.apply(8, 0)), Show.CATEGORIES, null);
		helper.assertTrue(ls.size() == 3, "run of three, another sub, a far one: " + ls);
		helper.assertTrue(ls.get(0).at().equals(new Vec3(1.5, 2.5, 0.5)), "centre of the run, half a block above: " + ls.get(0).at());
		// A B A in a row: three runs, three different spots (the A runs must not land on B's spot)
		List<Highlight> aba = PlanHighlights.labels(List.of(c.apply(0, 0), c.apply(1, 1), c.apply(2, 0)), Show.CATEGORIES, null);
		helper.assertTrue(aba.size() == 3 && aba.stream().map(Highlight::at).distinct().count() == 3, "A B A: " + aba);
		// a double chest: the plan lists one half, the other half joins the run by its face and counts for the centre
		List<Highlight> dbl = PlanHighlights.labels(List.of(c.apply(0, 0), c.apply(2, 0)), Show.CATEGORIES, p -> p.getX() == 0 ? p.east() : null);
		helper.assertTrue(dbl.size() == 1 && dbl.get(0).at().equals(new Vec3(1.5, 2.5, 0.5)), "both halves join: " + dbl);
		helper.succeed();
	}

	private static List<Highlight> collectHide(ServerPlayer p, Show show, boolean labels, boolean hide) {
		HighlightSettings s = new HighlightSettings(show, 16, true, false, -1, labels, hide);
		HighlightSettings.set(p, s);
		return new PlanHighlights().collect(p, s);
	}

	/** Off (default): empty and fresh-empty chests are outlined; on: only chests with items, in both Show modes. */
	@GameTest
	public void hideEmptyDropsEmptyChestsInBothModes(GameTestHelper helper) {
		hall(helper);
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		helper.assertTrue(!HighlightSettings.DEFAULT.hideEmpty(), "off by default");
		for (Show m : new Show[] {Show.CATEGORIES, Show.STATUS}) {
			List<Highlight> off = collectHide(p, m, false, false);
			helper.assertTrue(colorAt(off, helper, EMPTY_CHEST) != 0 && colorAt(off, helper, FRESH_CHEST) != 0, m + " off: empty chests outlined");
			List<Highlight> on = collectHide(p, m, false, true);
			helper.assertTrue(colorAt(on, helper, EMPTY_CHEST) == 0 && colorAt(on, helper, FRESH_CHEST) == 0, m + " on: empty chests hidden");
			helper.assertTrue(colorAt(on, helper, STONE_CHEST) != 0 && colorAt(on, helper, DIRT_CHEST) != 0, m + " on: chests with items stay");
		}
		helper.succeed();
	}

	/** A run made only of empty chests loses its label; runs with an item keep theirs. */
	@GameTest
	public void hideEmptyDropsLabelsOfAllEmptyRuns(GameTestHelper helper) {
		hall(helper);
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		java.util.function.Predicate<Highlight> mine = h -> h.kind() == Highlight.Kind.TEXT && helper.getBounds().inflate(1).contains(h.a().getX(), h.a().getY(), h.a().getZ());
		helper.assertTrue(collectHide(p, Show.CATEGORIES, true, false).stream().filter(mine).count() == 4, "off: four labels");
		List<Highlight> on = collectHide(p, Show.CATEGORIES, true, true).stream().filter(mine).toList();
		helper.assertTrue(on.size() == 2 && textAt(on, helper, STONE_CHEST) != null && textAt(on, helper, DIRT_CHEST) != null, "on: only the two runs with items: " + on);
		// runs are computed over all chests: a hidden empty chest between two filled ones does not split the label
		java.util.function.BiFunction<Integer, com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.Status, com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView> c = (x, st) ->
			new com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView(new BlockPos(x, 1, 0), 0, 0, false, st, false, 1);
		var S = com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.Status.SORTED;
		var E = com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.Status.EMPTY;
		List<Highlight> run = PlanHighlights.labels(List.of(c.apply(0, S), c.apply(1, E), c.apply(2, S)), Show.CATEGORIES, null, true);
		helper.assertTrue(run.size() == 1 && run.get(0).at().equals(new Vec3(1.5, 2.5, 0.5)), "one label over the whole run: " + run);
		helper.assertTrue(PlanHighlights.labels(List.of(c.apply(0, E), c.apply(1, E)), Show.CATEGORIES, null, true).isEmpty(), "all-empty run: no label");
		helper.succeed();
	}

	/** A double chest is empty only if both halves are. */
	@GameTest
	public void hideEmptyDoubleChestNeedsBothHalvesEmpty(GameTestHelper helper) {
		hall(helper);
		for (int i = 0; i < 2; i++) {
			helper.setBlock(new BlockPos(4 + i, 1, 3), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
				.setValue(ChestBlock.TYPE, i == 0 ? ChestType.LEFT : ChestType.RIGHT));
		}
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		List<Highlight> both = collectHide(p, Show.CATEGORIES, false, true);
		helper.assertTrue(colorAt(both, helper, new BlockPos(4, 1, 3)) == 0 && colorAt(both, helper, new BlockPos(5, 1, 3)) == 0, "both halves empty: hidden");
		helper.getBlockEntity(new BlockPos(5, 1, 3), ChestBlockEntity.class).setItem(0, new ItemStack(Items.STONE, 3));
		for (CopperGolem g : helper.getLevel().getEntitiesOfClass(CopperGolem.class, helper.getBounds().inflate(2))) com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.invalidate(g); // the view is cached for 10 ticks
		List<Highlight> one = collectHide(p, Show.CATEGORIES, false, true);
		helper.assertTrue(colorAt(one, helper, new BlockPos(4, 1, 3)) != 0 && colorAt(one, helper, new BlockPos(5, 1, 3)) != 0, "one half filled: both halves shown");
		helper.succeed();
	}

	@GameTest
	public void hideEmptyDialogCommandAndOldTemplates(GameTestHelper helper) {
		Dialog dialog = HighlightCommand.dialog(new HighlightSettings(Show.CATEGORIES, 8, true, false, 2, true, true));
		String text = Dialog.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE, dialog).getOrThrow().toString();
		helper.assertTrue(text.contains("Hide empty chests") && text.contains("hideempty $(hide_empty)"), "dialog has the input and the template key");
		helper.assertTrue(HighlightCommand.describe(new HighlightSettings(Show.STATUS, 8, true, false, 2, true, true)).contains("hide empty chests on"), "describe");
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		var server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set hideempty on");
		helper.assertTrue(HighlightSettings.get(p).hideEmpty(), "set hideempty on");
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set all off range 6 walls true debug false category 7 labels false");
		helper.assertTrue(HighlightSettings.get(p).hideEmpty(), "a template without hideempty keeps it");
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set all off range 6 walls true debug false category 7 labels false hideempty off");
		helper.assertTrue(!HighlightSettings.get(p).hideEmpty(), "full template sets it");
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set hideempty off");
		helper.assertTrue(!HighlightSettings.get(p).hideEmpty(), "set hideempty off");
		helper.succeed();
	}

	@GameTest
	public void labelsAreDroppedBeforeOutlinesWhenTheBudgetIsFull(GameTestHelper helper) {
		List<Highlight> all = List.of(Highlight.text(new BlockPos(0, 0, 0), "near label", 0xFFFFFFFF), Highlight.block(new BlockPos(9, 0, 0), 0xFFFF0000, true));
		List<Highlight> kept = Highlights.cap(all, 1, Vec3.ZERO);
		helper.assertTrue(kept.size() == 1 && kept.get(0).kind() == Highlight.Kind.BLOCK, "the outline wins: " + kept);
		helper.succeed();
	}

	/** A frozen sorter is not ticked by its profession, but its hall entry is refreshed by the ticker: the hall stays highlighted past the expiry. */
	@GameTest(maxTicks = 300)
	public void frozenSortersHallStaysHighlighted(GameTestHelper helper) {
		hall(helper);
		CopperGolem golem = helper.getLevel().getEntitiesOfClass(CopperGolem.class, helper.getBounds().inflate(2)).get(0);
		GolemData d = GolemData.get(golem);
		d.frozen = true;
		GolemData.save(golem, d);
		ServerPlayer p = player(helper, new Vec3(4, 1, 3));
		helper.runAfterDelay(AutoSorters.EXPIRY * 2 + 10, () -> {
			helper.assertTrue(!collect(p, Show.CATEGORIES, 16, -1).isEmpty(), "the frozen sorter's hall vanished");
			helper.succeed();
		});
	}

	/** A golem that is gone stops refreshing: its entry expires and the hall no longer counts. */
	@GameTest(maxTicks = 300)
	public void removedGolemsEntryExpires(GameTestHelper helper) {
		hall(helper);
		CopperGolem golem = helper.getLevel().getEntitiesOfClass(CopperGolem.class, helper.getBounds().inflate(2)).get(0);
		java.util.UUID id = golem.getUUID();
		helper.assertTrue(AutoSorters.near(helper.getLevel(), helper.getBounds().inflate(2), null).stream().anyMatch(e -> e.golem().equals(id)), "registered");
		golem.discard();
		helper.runAfterDelay(AutoSorters.EXPIRY + 20, () -> {
			helper.assertTrue(AutoSorters.near(helper.getLevel(), helper.getBounds().inflate(2), null).stream().noneMatch(e -> e.golem().equals(id)), "entry expired");
			helper.succeed();
		});
	}
}

package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.chunk.GolemChunkLoader;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.highlight.Highlight;
import com.coppergolemsrevamped.highlight.HighlightSettings;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;
import com.coppergolemsrevamped.highlight.PlanHighlights;
import com.coppergolemsrevamped.menu.GolemMenu;
import com.coppergolemsrevamped.menu.HallBrowser;
import com.coppergolemsrevamped.menu.Tab;
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.SorterTeam;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;

/** Hall teams (superdoc/features/sorter-teams.md): Auto-sort Chest Sorters with the same input and area work one hall together. */
public class SorterTeamTest {
	private static final BlockPos INPUT = new BlockPos(1, 1, 5);
	private static final BlockPos A = new BlockPos(3, 1, 1);
	private static final BlockPos B = new BlockPos(6, 1, 1);
	private static final BlockPos C = new BlockPos(4, 1, 3);

	private static final int STONE = StoragePlanData.code(0, 0);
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

	private static int carried(CopperGolem g, Item item) {
		int n = 0;
		for (ItemStack s : GolemData.get(g).items) if (s.is(item)) n += s.getCount();
		return n;
	}

	/** A Chest Sorter with the test hall's input and area, Auto sort on, registered like its tick does. */
	private static CopperGolem sorter(GameTestHelper helper, BlockPos at, boolean withArea) {
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, at);
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		if (withArea) {
			d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
			d.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
			d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
			d.autoSort = true;
		}
		GolemData.save(g, d);
		AutoSorters.refresh(helper.getLevel(), g, d);
		return g;
	}

	/** Two team members: [0] is the leader (smaller UUID), [1] the helper. Both are registered. */
	private static CopperGolem[] team(GameTestHelper helper) {
		CopperGolem x = sorter(helper, new BlockPos(3, 1, 5), true);
		CopperGolem y = sorter(helper, new BlockPos(5, 1, 5), true);
		boolean xLeads = x.getUUID().compareTo(y.getUUID()) < 0;
		CopperGolem[] t = xLeads ? new CopperGolem[] {x, y} : new CopperGolem[] {y, x};
		AutoSorters.refresh(helper.getLevel(), t[1], GolemData.get(t[1])); // the helper takes the leader's plan
		return t;
	}

	private static void plan(GameTestHelper helper, CopperGolem g, BlockPos p, int code) {
		GolemData.get(g).storage.plan.put(helper.absolutePos(p).asLong(), code);
	}

	private static void freeze(CopperGolem g, boolean on) {
		GolemData d = GolemData.get(g);
		d.frozen = on;
		GolemData.save(g, d);
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper, CopperGolem golem) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		p.setPos(golem.position());
		return p;
	}

	/** Assigning an input chest another Auto-sort sorter uses joins its team: area and settings are copied. */
	@GameTest
	public void assigningTheSameInputJoinsAndCopiesAreaAndSettings(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		CopperGolem lead = sorter(helper, new BlockPos(3, 1, 5), true);
		GolemData ld = GolemData.get(lead);
		ld.stackVertically = true;
		ld.groupSimilar = true;
		ld.rememberItems = true;
		GolemData.save(lead, ld);
		CopperGolem g = sorter(helper, new BlockPos(5, 1, 5), false);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		String msg = SorterTeam.autoJoin(helper.getLevel(), g, d, helper.absolutePos(INPUT));
		helper.assertTrue(msg != null && msg.startsWith("Joined the storage hall of ") && msg.endsWith("(2 golems)"), "message: " + msg);
		d = GolemData.get(g);
		helper.assertTrue(d.autoSort && d.stackVertically && d.groupSimilar && d.rememberItems, "settings copied");
		helper.assertTrue(helper.absolutePos(new BlockPos(2, 0, 1)).equals(d.assignments.get("area_a")) && helper.absolutePos(new BlockPos(7, 0, 3)).equals(d.assignments.get("area_b")), "area copied");
		helper.assertTrue(SorterTeam.size(helper.getLevel(), g) == 2 && SorterTeam.size(helper.getLevel(), lead) == 2, "team of two");
		// an unused chest does not join anything
		CopperGolem other = sorter(helper, new BlockPos(6, 1, 5), false);
		helper.assertTrue(SorterTeam.autoJoin(helper.getLevel(), other, GolemData.get(other), helper.absolutePos(new BlockPos(6, 1, 6))) == null, "no hall uses that chest");
		// a different area later leaves the team
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 2)));
		GolemData.save(g, d);
		AutoSorters.refresh(helper.getLevel(), g, d);
		helper.assertTrue(SorterTeam.size(helper.getLevel(), g) == 1 && SorterTeam.size(helper.getLevel(), lead) == 1, "left the team");
		helper.assertTrue(GolemData.get(g).storage != GolemData.get(lead).storage, "the leaver has its own plan object");
		helper.succeed();
	}

	/** The leader is the smaller UUID; when it is gone the helper leads and keeps the layout (its plan was the leader's). */
	@GameTest(maxTicks = 400)
	public void leaderIsTheSmallestUuidAndHandsOver(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		CopperGolem[] t = team(helper);
		freeze(t[0], true);
		freeze(t[1], true);
		plan(helper, t[0], A, STONE);
		plan(helper, t[0], B, DIRT);
		AutoSorters.refresh(helper.getLevel(), t[1], GolemData.get(t[1]));
		helper.assertTrue(SorterTeam.leader(helper.getLevel(), t[1]) == t[0] && SorterTeam.leader(helper.getLevel(), t[0]) == t[0], "smallest UUID leads");
		helper.assertTrue(GolemData.get(t[1]).storage == GolemData.get(t[0]).storage, "the helper uses the leader's plan");
		helper.assertTrue(GolemData.get(t[1]).storage.plan.size() == 2, "the helper has the layout");
		t[0].discard();
		helper.runAfterDelay(AutoSorters.EXPIRY + 20, () -> {
			AutoSorters.refresh(helper.getLevel(), t[1], GolemData.get(t[1]));
			helper.assertTrue(SorterTeam.leader(helper.getLevel(), t[1]) == t[1] && SorterTeam.size(helper.getLevel(), t[1]) == 1, "the helper leads alone");
			helper.assertTrue(GolemData.get(t[1]).storage.plan.size() == 2, "the layout survives the handover");
			helper.succeed();
		});
	}

	/** A helper delivers by the leader's plan (the leader is frozen: only the helper works). */
	@GameTest(maxTicks = 1500)
	public void helpersDeliverByTheLeadersPlan(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		plan(helper, t[0], B, DIRT);
		plan(helper, t[0], C, OVER);
		freeze(t[0], true);
		AutoSorters.refresh(helper.getLevel(), t[1], GolemData.get(t[1]));
		helper.assertTrue(!GolemData.get(t[1]).storage.plan.isEmpty(), "the helper has no plan of its own but the leader's");
		input.setItem(0, new ItemStack(Items.STONE, 30));
		input.setItem(1, new ItemStack(Items.DIRT, 20));
		helper.succeedWhen(() -> {
			helper.assertTrue(count(a, Items.STONE) == 30 && count(b, Items.DIRT) == 20 && c.isEmpty() && input.isEmpty(), "A stone " + count(a, Items.STONE) + ", B dirt " + count(b, Items.DIRT));
		});
	}

	/** Two golems, one free slot: the room is booked team-wide, so together they never carry more than fits, and nothing is lost. */
	@GameTest(maxTicks = 1500)
	public void sharedBookingNeverOverfills(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		for (int i = 0; i < 26; i++) a.setItem(i, new ItemStack(Items.STONE, 64));
		input.setItem(0, new ItemStack(Items.STONE, 64));
		input.setItem(1, new ItemStack(Items.STONE, 64));
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		helper.onEachTick(() -> {
			int carry = carried(t[0], Items.STONE) + carried(t[1], Items.STONE);
			helper.assertTrue(carry <= 64, "booked room exceeded: carrying " + carry);
		});
		helper.runAfterDelay(600, () -> {
			int all = count(a, Items.STONE) + count(input, Items.STONE) + carried(t[0], Items.STONE) + carried(t[1], Items.STONE);
			helper.assertTrue(all == 26 * 64 + 128, "no item lost or duplicated: " + all);
			helper.assertTrue(count(a, Items.STONE) == 27 * 64, "the free slot was filled: " + count(a, Items.STONE));
			helper.assertTrue(count(input, Items.STONE) + carried(t[0], Items.STONE) + carried(t[1], Items.STONE) == 64, "the leftover stays in the input or a carry");
			helper.succeed();
		});
	}

	/** A source chest claimed by one member is skipped by the others until the claim expires. */
	@GameTest(maxTicks = 600)
	public void reorderClaimsKeepMembersOffTheSameSource(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		plan(helper, t[0], B, DIRT);
		freeze(t[0], true);
		BlockPos src = helper.absolutePos(A);
		SorterTeam.claim(helper.getLevel(), t[0], src);
		helper.assertTrue(SorterTeam.claimedByOther(helper.getLevel(), t[1], src) && !SorterTeam.claimedByOther(helper.getLevel(), t[0], src), "claim is seen by the other member only");
		helper.runAfterDelay(120, () -> helper.assertTrue(count(a, Items.DIRT) == 10 && b.isEmpty(), "the helper left the claimed chest alone"));
		helper.runAfterDelay((int) SorterTeam.CLAIM_TICKS + 250, () -> {
			helper.assertTrue(count(b, Items.DIRT) == 10 && count(a, Items.DIRT) == 0, "after the claim expired the helper reordered: B " + count(b, Items.DIRT));
			helper.succeed();
		});
	}

	/** Teammates are not "foreign" to each other (their chests are reordered), a different overlapping hall still is. */
	@GameTest(maxTicks = 100)
	public void foreignExcludesDifferentHallsButNotTeammates(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		chest(helper, B);
		chest(helper, new BlockPos(5, 1, 6));
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		plan(helper, t[0], B, DIRT);
		freeze(t[0], true);
		freeze(t[1], true);
		StoragePlan.invalidate(t[1]);
		helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), t[1]) == 1, "the teammate's hall counts: " + StoragePlan.misplacedStacks(helper.getLevel(), t[1]));
		CopperGolem other = sorter(helper, new BlockPos(5, 1, 7), false);
		GolemData od = GolemData.get(other);
		od.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(new BlockPos(5, 1, 6)));
		od.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 0)));
		od.assignments.put("area_b", helper.absolutePos(new BlockPos(6, 0, 2)));
		od.autoSort = true;
		GolemData.save(other, od);
		AutoSorters.refresh(helper.getLevel(), other, od);
		StoragePlan.invalidate(t[1]);
		helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), t[1]) == 0, "a different overlapping hall is foreign: " + StoragePlan.misplacedStacks(helper.getLevel(), t[1]));
		helper.succeed();
	}

	/** Painting through a helper's storage plan changes the leader's plan. */
	@GameTest(maxTicks = 100)
	public void paintingFromAHelperChangesTheLeadersPlan(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		chest(helper, C);
		CopperGolem[] t = team(helper);
		helper.assertTrue(StoragePlan.replan(helper.getLevel(), t[0]), "the leader plans");
		AutoSorters.refresh(helper.getLevel(), t[1], GolemData.get(t[1]));
		helper.assertTrue(StoragePlan.get(helper.getLevel(), t[1]).planned(), "the helper sees the plan");
		helper.assertTrue(StoragePlan.paint(helper.getLevel(), t[1], helper.absolutePos(B), 3), "painted through the helper");
		GolemData ld = GolemData.get(t[0]);
		helper.assertTrue(ld.storage.painted.containsKey(helper.absolutePos(B).asLong()), "the leader's plan is painted");
		helper.assertTrue(StoragePlanData.catOf(ld.storage.plan.get(helper.absolutePos(B).asLong())) == 3, "the leader's plan changed");
		// the storage menu of the helper names the team
		ServerPlayer p = player(helper, t[1]);
		GolemMenu menu = new GolemMenu(1, p.getInventory(), t[1], Tab.SETTINGS);
		menu.clicked(3 * 9 + 4, 0, ContainerInput.PICKUP, p);
		helper.assertTrue(menu.inStorage(), "storage plan opens");
		StringBuilder lore = new StringBuilder();
		for (var s : menu.slots) for (var line : s.getItem().getOrDefault(net.minecraft.core.component.DataComponents.LORE, net.minecraft.world.item.component.ItemLore.EMPTY).lines()) lore.append(line.getString()).append('|');
		helper.assertTrue(lore.toString().contains("Team: 2 golems (leader: "), "team line in the plan bar: " + lore);
		helper.succeed();
	}

	/** A team is one hall: one registry hall, one label per run, one browser entry. */
	@GameTest
	public void aTeamIsOneHallForHighlightsAndTheBrowser(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		chest(helper, C);
		CopperGolem[] t = team(helper);
		helper.assertTrue(StoragePlan.replan(helper.getLevel(), t[0]), "plan");
		for (CopperGolem g : t) freeze(g, true);
		AABB region = helper.getBounds().inflate(1);
		long near = AutoSorters.near(helper.getLevel(), region, null).stream().filter(e -> e.team() != null && e.team().input() == helper.absolutePos(INPUT).asLong()).count();
		long halls = AutoSorters.halls(helper.getLevel(), region, null).stream().filter(e -> e.team() != null && e.team().input() == helper.absolutePos(INPUT).asLong()).count();
		helper.assertTrue(near == 2 && halls == 1, "registry " + near + ", halls " + halls);
		ServerPlayer p = player(helper, t[1]);
		var found = HallBrowser.nearest(p, 128);
		helper.assertTrue(found != null && found.golem().equals(t[0].getUUID()), "the browser picks the leader once: " + found);
		HighlightSettings s = new HighlightSettings(Show.CATEGORIES, 16, true, false, -1, true);
		HighlightSettings.set(p, s);
		List<Highlight> hs = new PlanHighlights().collect(p, s).stream().filter(h -> helper.getBounds().inflate(1).contains(h.a().getX(), h.a().getY(), h.a().getZ())).toList();
		long labels = hs.stream().filter(h -> h.kind() == Highlight.Kind.TEXT).count();
		Set<BlockPos> blocks = new java.util.HashSet<>();
		for (Highlight h : hs) if (h.kind() == Highlight.Kind.BLOCK) helper.assertTrue(blocks.add(h.a()), "chest outlined twice: " + h.a());
		helper.assertTrue(blocks.size() == 3 && labels >= 1 && labels <= 3, "3 chests, labels not doubled: blocks " + blocks.size() + ", labels " + labels);
		var texts = hs.stream().filter(h -> h.kind() == Highlight.Kind.TEXT).map(h -> h.at() + h.text()).toList();
		helper.assertTrue(texts.size() == new java.util.HashSet<>(texts).size(), "no duplicate label: " + texts);
		helper.succeed();
	}

	/** Chunk tickets are kept per golem: releasing one member's keeps the other's. */
	@GameTest
	public void releasingOneMembersTicketsKeepsTheOthers(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		CopperGolem[] t = team(helper);
		var chunks = Set.of(new net.minecraft.world.level.ChunkPos(helper.absolutePos(A).getX() >> 4, helper.absolutePos(A).getZ() >> 4));
		GolemChunkLoader.keepArea(helper.getLevel(), t[0], chunks);
		GolemChunkLoader.keepArea(helper.getLevel(), t[1], chunks);
		var chunk = chunks.iterator().next();
		helper.assertTrue(GolemChunkLoader.areaUsers(helper.getLevel(), chunk) == 2, "both keep the area: " + GolemChunkLoader.areaUsers(helper.getLevel(), chunk));
		GolemChunkLoader.keepArea(helper.getLevel(), t[0], Set.of());
		helper.assertTrue(GolemChunkLoader.areaChunks(t[0]) == 0 && GolemChunkLoader.areaChunks(t[1]) == 1, "the helper still keeps the area");
		helper.assertTrue(GolemChunkLoader.areaUsers(helper.getLevel(), chunk) == 1, "the ticket stays");
		helper.succeed();
	}

	/** Two golems empty a full input in fewer ticks than one (the other member frozen). */
	@GameTest(maxTicks = 3000)
	public void twoGolemsSortFasterThanOne(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		ChestBlockEntity b = chest(helper, B);
		ChestBlockEntity c = chest(helper, C);
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		plan(helper, t[0], B, STONE);
		plan(helper, t[0], C, STONE);
		freeze(t[1], true);
		for (int i = 0; i < 27; i++) input.setItem(i, new ItemStack(Items.STONE, 64));
		AtomicInteger phase = new AtomicInteger();
		AtomicInteger ticks = new AtomicInteger();
		AtomicInteger solo = new AtomicInteger();
		helper.onEachTick(() -> {
			ticks.incrementAndGet();
			if (!input.isEmpty() || carried(t[0], Items.STONE) + carried(t[1], Items.STONE) > 0) return;
			if (phase.get() == 0) {
				solo.set(ticks.get());
				phase.set(1);
				ticks.set(0);
				for (Container ch : new Container[] {a, b, c}) ch.clearContent();
				freeze(t[1], false);
				for (int i = 0; i < 27; i++) input.setItem(i, new ItemStack(Items.STONE, 64));
			} else {
				int duo = ticks.get();
				helper.assertTrue(duo < solo.get(), "one golem needed " + solo.get() + " ticks, two needed " + duo);
				helper.assertTrue(count(a, Items.STONE) + count(b, Items.STONE) + count(c, Items.STONE) == 27 * 64, "all stone arrived");
				helper.succeed();
			}
		});
	}

	/** "Join nearby hall" (Settings 3,6): joins the nearest other hall within 16 blocks of the golem, else says so. */
	@GameTest
	public void joinNearbyHallButton(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		CopperGolem lead = sorter(helper, new BlockPos(3, 1, 5), true);
		CopperGolem g = sorter(helper, new BlockPos(5, 1, 5), false);
		GolemData gd = GolemData.get(g);
		gd.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(new BlockPos(6, 1, 6))); // some other target
		GolemData.save(g, gd);
		ServerPlayer p = player(helper, g);
		GolemMenu menu = new GolemMenu(1, p.getInventory(), g, Tab.SETTINGS);
		helper.assertTrue(menu.slots.get(3 * 9 + 6).getItem().getHoverName().getString().equals("Join nearby hall"), "the cell: " + menu.slots.get(3 * 9 + 6).getItem().getHoverName().getString());
		menu.clicked(3 * 9 + 6, 0, ContainerInput.PICKUP, p);
		GolemData d = GolemData.get(g);
		helper.assertTrue(d.autoSort && helper.absolutePos(INPUT).equals(d.assignments.get(ChestSorterProfession.INPUT)) && helper.absolutePos(new BlockPos(7, 0, 3)).equals(d.assignments.get("area_b")), "joined the hall");
		helper.assertTrue(SorterTeam.size(helper.getLevel(), g) == 2 && SorterTeam.size(helper.getLevel(), lead) == 2, "team of two");
		// no hall input within 16 blocks of a golem far away
		CopperGolem far = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(7, 1, 7));
		GolemService.changeProfession(helper.getLevel(), far, ChestSorterProfession.ID);
		far.setPos(far.getX() + 40, far.getY(), far.getZ());
		helper.assertTrue(SorterTeam.joinNearby(helper.getLevel(), far, GolemData.get(far)) == null, "nothing within 16 blocks");
		helper.succeed();
	}
}

package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.assign.AssignMode;
import com.coppergolemsrevamped.chunk.GolemChunkLoader;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.core.SorterRole;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.highlight.Highlight;
import com.coppergolemsrevamped.highlight.HighlightSettings;
import com.coppergolemsrevamped.highlight.Highlights;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;
import com.coppergolemsrevamped.highlight.PlanHighlights;
import com.coppergolemsrevamped.menu.GolemMenu;
import com.coppergolemsrevamped.menu.HallBrowser;
import com.coppergolemsrevamped.menu.Tab;
import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.SorterTeam;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;

/**
 * Hall teams (superdoc/features/sorter-teams.md): a Chest Sorter in the supporter role helps the leader that uses the same
 * input chest, mirrors its area and settings and shares its plan. Leaders never merge.
 */
public class SorterTeamTest {
	private static final BlockPos INPUT = new BlockPos(1, 1, 5);
	private static final BlockPos INPUT2 = new BlockPos(1, 1, 7);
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

	private static UUID uuid(int order) {
		return new UUID(order, ThreadLocalRandom.current().nextLong());
	}

	private static void refresh(GameTestHelper helper, CopperGolem g) {
		AutoSorters.refresh(helper.getLevel(), g, GolemData.get(g));
	}

	/** A leader Chest Sorter with the test hall's input and area, Auto sort on, registered like its tick does. */
	private static CopperGolem leader(GameTestHelper helper, BlockPos at, int order) {
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, at);
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		d.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		d.autoSort = true;
		GolemData.save(g, d);
		refresh(helper, g);
		return g;
	}

	/** A supporter whose only target is the input chest {@code input}. */
	private static CopperGolem supporter(GameTestHelper helper, BlockPos at, int order, BlockPos input) {
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, at);
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.role = SorterRole.SUPPORTER;
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(input));
		GolemData.save(g, d);
		refresh(helper, g);
		return g;
	}

	/** [0] leader (larger UUID on purpose), [1] bound supporter (smaller UUID). */
	private static CopperGolem[] team(GameTestHelper helper) {
		CopperGolem l = leader(helper, new BlockPos(3, 1, 5), 5);
		CopperGolem s = supporter(helper, new BlockPos(5, 1, 5), 1, INPUT);
		return new CopperGolem[] {l, s};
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

	private static String lore(ItemStack s) {
		StringBuilder b = new StringBuilder();
		for (var line : s.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines()) b.append(line.getString()).append('|');
		return b.toString();
	}

	private static String status(GameTestHelper helper, CopperGolem g) {
		return ChestSorterLogic.status(g);
	}

	/** A supporter binds through its input chest and mirrors the leader; its smaller UUID never replaces the leader's plan. */
	@GameTest
	public void supporterBindsViaInputMirrorsAndKeepsTheLeadersPlan(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		CopperGolem l = leader(helper, new BlockPos(3, 1, 5), 5);
		GolemData ld = GolemData.get(l);
		ld.stackVertically = true;
		ld.groupSimilar = true;
		ld.rememberItems = true;
		ld.keepLayoutTake = true;
		ld.keepLayoutStore = true;
		plan(helper, l, A, STONE);
		plan(helper, l, B, DIRT);
		ld.storage.painted.put(helper.absolutePos(B).asLong(), 3);
		ld.storage.saveSlot(0);
		StoragePlanData lp = ld.storage;
		CopperGolem s = supporter(helper, new BlockPos(5, 1, 5), 1, INPUT);
		GolemData sd = GolemData.get(s);
		helper.assertTrue(SorterTeam.state(s, sd) == SorterTeam.Bind.BOUND, "bound: " + SorterTeam.state(s, sd));
		helper.assertTrue(sd.autoSort && sd.stackVertically && sd.groupSimilar && sd.rememberItems && sd.keepLayoutTake && sd.keepLayoutStore, "settings mirrored");
		helper.assertTrue(helper.absolutePos(new BlockPos(2, 0, 1)).equals(sd.assignments.get("area_a")) && helper.absolutePos(new BlockPos(7, 0, 3)).equals(sd.assignments.get("area_b")), "area mirrored");
		helper.assertTrue(sd.storage == lp && GolemData.get(l).storage == lp, "one shared plan object, the leader's");
		helper.assertTrue(lp.plan.size() == 2 && lp.painted.size() == 1 && lp.slots[0] != null, "the leader's plan, paint and slot survive a supporter with the smaller UUID");
		helper.assertTrue(SorterTeam.size(helper.getLevel(), s) == 2 && SorterTeam.size(helper.getLevel(), l) == 2, "team of two");
		// a change on the leader propagates
		ld.stackVertically = false;
		ld.groupSimilar = false;
		refresh(helper, s);
		helper.assertTrue(!GolemData.get(s).stackVertically && !GolemData.get(s).groupSimilar, "leader's change mirrored");
		helper.succeed();
	}

	/** An unbound supporter does nothing and says so; the Role toggle makes a leader a supporter (bound when its input is a leader's). */
	@GameTest
	public void unboundSupporterIdlesAndRoleToggleSwitches(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT2);
		input.setItem(0, new ItemStack(Items.STONE, 10));
		CopperGolem s = supporter(helper, new BlockPos(5, 1, 5), 1, INPUT2);
		helper.assertTrue(SorterTeam.state(s, GolemData.get(s)) == SorterTeam.Bind.UNBOUND, "no leader uses that input");
		helper.assertTrue(status(helper, s).equals("Supporter: set the input chest of a leader"), "status: " + status(helper, s));
		helper.assertTrue(AutoSorters.near(helper.getLevel(), helper.getBounds().inflate(2), null).stream().noneMatch(e -> e.golem().equals(s.getUUID())), "an unbound supporter is no hall");
		// toggling a leader without a matching hall: supporter anyway, with that status
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(6, 1, 5));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		String msg = SorterTeam.toggleRole(helper.getLevel(), g, GolemData.get(g));
		helper.assertTrue(GolemData.get(g).role == SorterRole.SUPPORTER && msg.contains("set the input chest of a leader"), "toggle: " + msg);
		// and bound at once when its input belongs to a leader
		chest(helper, INPUT);
		CopperGolem l = leader(helper, new BlockPos(3, 1, 5), 5);
		CopperGolem h = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(6, 1, 6));
		GolemService.changeProfession(helper.getLevel(), h, ChestSorterProfession.ID);
		GolemData hd = GolemData.get(h);
		hd.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		String msg2 = SorterTeam.toggleRole(helper.getLevel(), h, hd);
		helper.assertTrue(msg2.contains("(2 golems)") && SorterTeam.state(h, GolemData.get(h)) == SorterTeam.Bind.BOUND, "bound: " + msg2);
		helper.assertTrue(GolemData.get(h).storage == GolemData.get(l).storage, "plan shared");
		helper.succeed();
	}

	/** The nametag reads "Chest Sorter (S)" for a supporter and "Chest Sorter" for a leader; a name tag name is kept. */
	@GameTest
	public void supporterNametagHasSuffix(GameTestHelper helper) {
		floor(helper);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(2, 1, 2));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		helper.assertTrue("Chest Sorter".equals(g.getCustomName().getString()), "leader name: " + g.getCustomName());
		SorterTeam.toggleRole(helper.getLevel(), g, GolemData.get(g));
		helper.assertTrue("Chest Sorter (S)".equals(g.getCustomName().getString()), "supporter name: " + g.getCustomName());
		SorterTeam.toggleRole(helper.getLevel(), g, GolemData.get(g));
		helper.assertTrue("Chest Sorter".equals(g.getCustomName().getString()), "leader again: " + g.getCustomName());

		CopperGolem n = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(5, 1, 5));
		GolemService.changeProfession(helper.getLevel(), n, ChestSorterProfession.ID);
		n.setCustomName(net.minecraft.network.chat.Component.literal("Rusty")); // a name tag
		SorterTeam.toggleRole(helper.getLevel(), n, GolemData.get(n));
		helper.assertTrue("Rusty".equals(n.getCustomName().getString()), "player name overwritten: " + n.getCustomName());
		helper.succeed();
	}

	/** Changing a supporter's input re-binds it to the other leader, or unbinds it (private copy of the plan). */
	@GameTest
	public void changingTheInputRebindsOrUnbinds(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, INPUT2);
		CopperGolem l1 = leader(helper, new BlockPos(3, 1, 5), 5);
		plan(helper, l1, A, STONE);
		CopperGolem l2 = leader(helper, new BlockPos(4, 1, 5), 6);
		GolemData d2 = GolemData.get(l2);
		d2.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT2));
		d2.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 4)));
		d2.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 6)));
		plan(helper, l2, B, DIRT);
		refresh(helper, l2);
		CopperGolem s = supporter(helper, new BlockPos(5, 1, 5), 1, INPUT);
		helper.assertTrue(GolemData.get(s).storage == GolemData.get(l1).storage, "bound to the first leader");
		GolemData sd = GolemData.get(s);
		sd.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT2));
		String msg = SorterTeam.afterInputAssigned(helper.getLevel(), s, sd, helper.absolutePos(INPUT2));
		helper.assertTrue(msg != null && msg.startsWith("Supporting ") && GolemData.get(s).storage == GolemData.get(l2).storage, "re-bound: " + msg);
		helper.assertTrue(helper.absolutePos(new BlockPos(7, 0, 6)).equals(GolemData.get(s).assignments.get("area_b")), "the new leader's area");
		StoragePlanData shared = GolemData.get(l2).storage;
		sd = GolemData.get(s);
		sd.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(new BlockPos(5, 1, 6)));
		msg = SorterTeam.afterInputAssigned(helper.getLevel(), s, sd, helper.absolutePos(new BlockPos(5, 1, 6)));
		helper.assertTrue(msg.contains("set the input chest of a leader") && SorterTeam.state(s, GolemData.get(s)) == SorterTeam.Bind.UNBOUND, "unbound: " + msg);
		helper.assertTrue(GolemData.get(s).storage != shared && GolemData.get(s).storage.plan.equals(shared.plan) && shared.plan.size() == 1, "private copy, leader's plan intact");
		helper.succeed();
	}

	/** A leader assigned another leader's input stays independent (the message names the hall); a supporter's input assignment goes through AssignMode. */
	@GameTest
	public void leaderStaysIndependentAndAssignModeBindsSupporters(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		CopperGolem l = leader(helper, new BlockPos(3, 1, 5), 5);
		CopperGolem other = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(6, 1, 5));
		GolemService.changeProfession(helper.getLevel(), other, ChestSorterProfession.ID);
		GolemData od = GolemData.get(other);
		od.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(INPUT));
		String msg = SorterTeam.afterInputAssigned(helper.getLevel(), other, od, helper.absolutePos(INPUT));
		helper.assertTrue(msg != null && msg.startsWith("This input feeds ") && msg.contains("Switch this golem to Supporter"), "hint: " + msg);
		helper.assertTrue(GolemData.get(other).role == SorterRole.LEADER && GolemData.get(other).storage != GolemData.get(l).storage && SorterTeam.size(helper.getLevel(), l) == 1, "independent");
		// the real click path for a supporter
		CopperGolem s = supporter(helper, new BlockPos(5, 1, 5), 1, INPUT2);
		ServerPlayer p = player(helper, s);
		AssignMode.arm(p, s, ChestSorterProfession.AREA);
		helper.assertTrue(!AssignMode.onClick(p, helper.absolutePos(A)), "a supporter cannot arm the area");
		AssignMode.arm(p, s, ChestSorterProfession.INPUT);
		helper.assertTrue(AssignMode.onClick(p, helper.absolutePos(INPUT)), "the input can be assigned");
		GolemData sd = GolemData.get(s);
		helper.assertTrue(helper.absolutePos(INPUT).equals(sd.assignments.get(ChestSorterProfession.INPUT)) && SorterTeam.state(s, sd) == SorterTeam.Bind.BOUND && sd.storage == GolemData.get(l).storage, "bound by the click");
		helper.succeed();
	}

	private static boolean filler(GolemMenu menu, int row, int col) {
		return menu.slots.get(row * 9 + col).getItem().is(Items.STAINED_GLASS_PANE.orange());
	}

	/** A supporter's Settings tab hides every Chest Sorter setting but Role; its Targets tab has the input buttons but no area buttons. */
	@GameTest
	public void supporterHidesSorterSettingsAndAreaButtons(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		CopperGolem[] t = team(helper);
		ServerPlayer p = player(helper, t[1]);
		GolemMenu lead = new GolemMenu(1, p.getInventory(), t[0], Tab.SETTINGS);
		GolemMenu menu = new GolemMenu(1, p.getInventory(), t[1], Tab.SETTINGS);
		for (int[] rc : new int[][] {{2, 3}, {2, 5}, {4, 2}, {4, 3}, {4, 4}, {4, 5}, {4, 6}}) {
			helper.assertTrue(!filler(lead, rc[0], rc[1]), "leader shows cell " + rc[0] + "," + rc[1]);
			helper.assertTrue(filler(menu, rc[0], rc[1]), "supporter hides cell " + rc[0] + "," + rc[1]);
		}
		helper.assertTrue(menu.slots.get(3 * 9 + 6).getItem().getHoverName().getString().equals("Role: Supporter"), "role cell stays");
		helper.assertTrue(!filler(menu, 2, 2) && !filler(menu, 2, 6), "Follow and Freeze stay");
		// Targets tab: the input column (3) has Assign/Show/Clear, the area column (5) is empty for the supporter only
		GolemMenu targets = new GolemMenu(1, p.getInventory(), t[1], Tab.TARGETS);
		GolemMenu leadTargets = new GolemMenu(1, p.getInventory(), t[0], Tab.TARGETS);
		for (int row = 2; row <= 4; row++) {
			helper.assertTrue(!filler(targets, row, 3) && !filler(leadTargets, row, 3), "input buttons, row " + row);
			helper.assertTrue(!filler(leadTargets, row, 5) && filler(targets, row, 5), "area buttons only for the leader, row " + row);
		}
		targets.clicked(4 * 9 + 5, 0, ContainerInput.PICKUP, p);
		helper.assertTrue(GolemData.get(t[1]).assignments.get("area_a") != null, "the area cannot be cleared");
		targets.clicked(4 * 9 + 3, 0, ContainerInput.PICKUP, p);
		helper.assertTrue(GolemData.get(t[1]).assignments.get(ChestSorterProfession.INPUT) == null, "the input can be cleared");
		helper.succeed();
	}

	/** Arming a supporter's input outlines the nearest leader inputs (nearest first) for that player and says so; cleared when the assignment ends. */
	@GameTest
	public void armingASupportersInputShowsTheNearestLeaderInput(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, INPUT2);
		CopperGolem s = supporter(helper, new BlockPos(5, 1, 5), 1, INPUT2);
		ServerPlayer p = player(helper, s);
		Highlights.forget(p);
		CopperGolem l = leader(helper, new BlockPos(3, 1, 5), 5);
		AssignMode.arm(p, s, ChestSorterProfession.INPUT);
		List<Highlight> hs = Highlights.wanted(p);
		// the registry is global and tests run side by side, so other halls may be listed too; ours is the nearest one
		helper.assertTrue(!hs.isEmpty() && hs.size() <= 3 && hs.get(0).a().equals(helper.absolutePos(INPUT)) && hs.get(0).argb() == 0xFF55FF55, "the nearest leader's input is outlined: " + hs);
		BlockPos in = helper.absolutePos(INPUT);
		String msg = AssignMode.leaderHint(p, helper.getLevel());
		helper.assertTrue(msg.startsWith("Nearest leader input: ") && msg.contains(l.getName().getString())
			&& msg.contains(in.getX() + ", " + in.getY() + ", " + in.getZ()), msg);
		helper.assertTrue(AssignMode.onClick(p, in), "assigned");
		helper.assertTrue(Highlights.wanted(p).isEmpty(), "cleared after the assignment");
		// a leader's input is not hinted, and a cancel clears too
		AssignMode.arm(p, l, ChestSorterProfession.INPUT);
		helper.assertTrue(Highlights.wanted(p).isEmpty(), "a leader gets no hint");
		AssignMode.onClick(p, in); // ends it
		AssignMode.arm(p, s, ChestSorterProfession.INPUT);
		helper.assertTrue(!Highlights.wanted(p).isEmpty(), "armed again");
		p.setShiftKeyDown(true);
		AssignMode.onClick(p, in);
		helper.assertTrue(Highlights.wanted(p).isEmpty(), "cleared after a cancel");
		Highlights.forget(p);
		helper.succeed();
	}

	/** Leader not loaded: the supporter keeps its last mirrored plan as a private copy, cannot edit and does not alter it. */
	@GameTest(maxTicks = 400)
	public void leaderNotLoadedSupporterKeepsItsCopy(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		plan(helper, t[0], B, DIRT);
		refresh(helper, t[1]);
		StoragePlanData shared = GolemData.get(t[0]).storage;
		helper.assertTrue(GolemData.get(t[1]).storage == shared, "shared first");
		t[0].discard();
		helper.runAfterDelay(AutoSorters.EXPIRY + 40, () -> {
			refresh(helper, t[1]);
			GolemData sd = GolemData.get(t[1]);
			helper.assertTrue(SorterTeam.state(t[1], sd) == SorterTeam.Bind.LEADER_ABSENT, "state " + SorterTeam.state(t[1], sd));
			helper.assertTrue(sd.storage != shared && sd.storage.plan.equals(shared.plan) && sd.storage.plan.size() == 2, "a private copy of the plan");
			helper.assertTrue(status(helper, t[1]).contains("(leader not loaded)"), "status: " + status(helper, t[1]));
			helper.assertTrue(StoragePlan.paint(helper.getLevel(), t[1], helper.absolutePos(B), 3) == false && sd.storage.painted.isEmpty(), "no edits");
			helper.assertTrue(!StoragePlan.replan(helper.getLevel(), t[1]) && sd.storage.plan.size() == 2, "no re-plan");
			helper.succeed();
		});
	}

	/** A leader's profession change idles its supporters (private copy kept); a supporter's profession change leaves the leader's plan intact. */
	@GameTest(maxTicks = 100)
	public void professionChangesNeverWipeTheSharedPlan(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		CopperGolem[] t = team(helper);
		CopperGolem s2 = supporter(helper, new BlockPos(6, 1, 5), 2, INPUT);
		plan(helper, t[0], A, STONE);
		plan(helper, t[0], B, DIRT);
		GolemData.get(t[0]).storage.painted.put(helper.absolutePos(B).asLong(), 3);
		refresh(helper, t[1]);
		refresh(helper, s2);
		StoragePlanData shared = GolemData.get(t[0]).storage;
		GolemService.changeProfession(helper.getLevel(), t[1], CopperGolemsRevamped.id("transporter"));
		helper.assertTrue(shared.plan.size() == 2 && shared.painted.size() == 1 && GolemData.get(t[0]).storage == shared && GolemData.get(s2).storage == shared, "supporter left: the team keeps plan and paint");
		GolemService.changeProfession(helper.getLevel(), t[0], CopperGolemsRevamped.id("transporter"));
		refresh(helper, s2);
		GolemData sd = GolemData.get(s2);
		helper.assertTrue(SorterTeam.state(s2, sd) == SorterTeam.Bind.UNBOUND, "idle after the leader left: " + SorterTeam.state(s2, sd));
		helper.assertTrue(sd.storage.plan.size() == 2 && sd.storage.painted.size() == 1, "the supporter keeps its own copy: " + sd.storage.plan.size());
		helper.assertTrue(status(helper, s2).equals("Supporter: set the input chest of a leader"), "status: " + status(helper, s2));
		helper.succeed();
	}

	/** Back to Leader: a private copy of plan, settings and area; the old hall's overlapping area stays foreign to the former leader. */
	@GameTest(maxTicks = 100)
	public void supporterBackToLeaderDetachesAndStaysForeign(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		chest(helper, B);
		a.setItem(0, new ItemStack(Items.DIRT, 10));
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		plan(helper, t[0], B, DIRT);
		freeze(t[0], true);
		freeze(t[1], true);
		refresh(helper, t[1]);
		StoragePlan.invalidate(t[0]);
		helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), t[0]) == 1, "teammates are not foreign: " + StoragePlan.misplacedStacks(helper.getLevel(), t[0]));
		StoragePlanData shared = GolemData.get(t[0]).storage;
		String msg = SorterTeam.toggleRole(helper.getLevel(), t[1], GolemData.get(t[1]));
		GolemData sd = GolemData.get(t[1]);
		helper.assertTrue(sd.role == SorterRole.LEADER && msg.startsWith("Now a leader"), msg);
		helper.assertTrue(sd.storage != shared && sd.storage.plan.equals(shared.plan) && sd.autoSort && sd.assignments.get("area_a") != null, "private copy of plan, settings and area");
		shared.plan.put(helper.absolutePos(C).asLong(), OVER);
		helper.assertTrue(!sd.storage.plan.containsKey(helper.absolutePos(C).asLong()), "independent plans");
		StoragePlan.invalidate(t[0]);
		helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), t[0]) == 0, "two leaders on overlapping areas are foreign to each other: " + StoragePlan.misplacedStacks(helper.getLevel(), t[0]));
		helper.succeed();
	}

	/** A supporter delivers by the leader's plan (the leader is frozen: only the supporter works). */
	@GameTest(maxTicks = 1500)
	public void supportersDeliverByTheLeadersPlan(GameTestHelper helper) {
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
		refresh(helper, t[1]);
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

	/** A frozen teammate's carry is not booked (it would block the room forever). */
	@GameTest(maxTicks = 600)
	public void frozenMatesBookNothing(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		for (int i = 0; i < 26; i++) a.setItem(i, new ItemStack(Items.STONE, 64));
		input.setItem(0, new ItemStack(Items.STONE, 64));
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		GolemData sd = GolemData.get(t[1]);
		sd.items.set(0, new ItemStack(Items.STONE, 64)); // a stuck carry
		sd.frozen = true;
		GolemData.save(t[1], sd);
		helper.succeedWhen(() -> helper.assertTrue(count(a, Items.STONE) == 27 * 64 && input.isEmpty(), "the leader used the free slot: " + count(a, Items.STONE)));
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
		helper.runAfterDelay(120, () -> helper.assertTrue(count(a, Items.DIRT) == 10 && b.isEmpty(), "the supporter left the claimed chest alone"));
		helper.runAfterDelay((int) SorterTeam.CLAIM_TICKS + 250, () -> {
			helper.assertTrue(count(b, Items.DIRT) == 10 && count(a, Items.DIRT) == 0, "after the claim expired the supporter reordered: B " + count(b, Items.DIRT));
			helper.succeed();
		});
	}

	/** A chest claimed for content sorting by one member is left alone by the others until the claim expires, then sorted. */
	@GameTest(maxTicks = 700)
	public void contentSortClaimsKeepMembersOffTheSameChest(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		ChestBlockEntity a = chest(helper, A);
		a.setItem(0, new ItemStack(Items.STONE, 10));
		a.setItem(1, new ItemStack(Items.STONE, 5));
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		freeze(t[0], true);
		BlockPos src = helper.absolutePos(A);
		SorterTeam.claim(helper.getLevel(), t[0], src);
		helper.runAfterDelay(120, () -> helper.assertTrue(a.getItem(0).getCount() == 10 && a.getItem(1).getCount() == 5, "the supporter left the claimed chest unsorted"));
		helper.runAfterDelay((int) SorterTeam.CLAIM_TICKS + 300, () -> {
			helper.assertTrue(a.getItem(0).getCount() == 15 && a.getItem(1).isEmpty(), "after the claim expired the supporter sorted it: " + a.getItem(0).getCount() + "/" + a.getItem(1).getCount());
			helper.succeed();
		});
	}

	/** Painting through a supporter's storage plan changes the leader's plan; the menu names the team; a supporter cannot edit when the leader is unloaded. */
	@GameTest(maxTicks = 100)
	public void paintingFromASupporterChangesTheLeadersPlan(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		chest(helper, C);
		CopperGolem[] t = team(helper);
		helper.assertTrue(StoragePlan.replan(helper.getLevel(), t[0]), "the leader plans");
		refresh(helper, t[1]);
		helper.assertTrue(StoragePlan.get(helper.getLevel(), t[1]).planned(), "the supporter sees the plan");
		helper.assertTrue(StoragePlan.paint(helper.getLevel(), t[1], helper.absolutePos(B), 3), "painted through the supporter");
		GolemData ld = GolemData.get(t[0]);
		helper.assertTrue(ld.storage.painted.containsKey(helper.absolutePos(B).asLong()), "the leader's plan is painted");
		helper.assertTrue(StoragePlanData.catOf(ld.storage.plan.get(helper.absolutePos(B).asLong())) == 3, "the leader's plan changed");
		ServerPlayer p = player(helper, t[1]);
		GolemMenu menu = new GolemMenu(1, p.getInventory(), t[1], Tab.SETTINGS);
		menu.clicked(3 * 9 + 4, 0, ContainerInput.PICKUP, p);
		helper.assertTrue(menu.inStorage(), "storage plan opens");
		StringBuilder lore = new StringBuilder();
		for (var s : menu.slots) lore.append(lore(s.getItem()));
		helper.assertTrue(lore.toString().contains("Team: 2 golems (leader: "), "team line in the plan bar: " + lore);
		helper.succeed();
	}

	/** A team is one hall: one registry hall, one browser entry, no doubled outlines or labels. */
	@GameTest
	public void aTeamIsOneHallForHighlightsAndTheBrowser(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		chest(helper, C);
		CopperGolem[] t = team(helper);
		helper.assertTrue(StoragePlan.replan(helper.getLevel(), t[0]), "plan");
		refresh(helper, t[1]);
		for (CopperGolem g : t) freeze(g, true);
		AABB region = helper.getBounds().inflate(1);
		long near = AutoSorters.near(helper.getLevel(), region, null).stream().filter(e -> e.input() != null && e.input().equals(helper.absolutePos(INPUT))).count();
		long halls = AutoSorters.halls(helper.getLevel(), region, null).stream().filter(e -> e.input() != null && e.input().equals(helper.absolutePos(INPUT))).count();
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

	/** An independent overlapping hall (a leader with another input and area) stays foreign to a team. */
	@GameTest(maxTicks = 100)
	public void aDifferentOverlappingHallStaysForeign(GameTestHelper helper) {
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
		refresh(helper, t[1]);
		StoragePlan.invalidate(t[1]);
		helper.assertTrue(StoragePlan.misplacedStacks(helper.getLevel(), t[1]) == 1, "the team's hall counts: " + StoragePlan.misplacedStacks(helper.getLevel(), t[1]));
		CopperGolem other = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(5, 1, 7));
		GolemService.changeProfession(helper.getLevel(), other, ChestSorterProfession.ID);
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

	/** Chunk tickets are kept per golem and refcounted: releasing one member's keeps the other's. */
	@GameTest
	public void releasingOneMembersTicketsKeepsTheOthers(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		CopperGolem[] t = team(helper);
		var chunks = Set.of(new net.minecraft.world.level.ChunkPos(helper.absolutePos(A).getX() >> 4, helper.absolutePos(A).getZ() >> 4));
		GolemChunkLoader.keepArea(helper.getLevel(), t[0], chunks);
		GolemChunkLoader.keepArea(helper.getLevel(), t[1], chunks);
		var chunk = chunks.iterator().next();
		// Neighbouring tests share chunks, so never assert the absolute user count: compare to this test's own baseline.
		int both = GolemChunkLoader.areaUsers(helper.getLevel(), chunk);
		helper.assertTrue(both >= 2 && GolemChunkLoader.areaChunks(t[0]) == 1 && GolemChunkLoader.areaChunks(t[1]) == 1, "both keep the area: " + both);
		GolemChunkLoader.keepArea(helper.getLevel(), t[0], Set.of());
		helper.assertTrue(GolemChunkLoader.areaChunks(t[0]) == 0 && GolemChunkLoader.areaChunks(t[1]) == 1, "the supporter still keeps the area");
		helper.assertTrue(GolemChunkLoader.areaUsers(helper.getLevel(), chunk) == both - 1, "the ticket stays: " + GolemChunkLoader.areaUsers(helper.getLevel(), chunk) + " of " + both);
		helper.succeed();
	}

	/** Two golems empty a full input in fewer ticks than one (the supporter frozen first, then not). */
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

	/** The role and the bound leader are saved; a save without them loads as a leader. */
	@GameTest
	public void roleIsSavedLeniently(GameTestHelper helper) {
		GolemData d = new GolemData();
		d.role = SorterRole.SUPPORTER;
		d.leader = uuid(3);
		var ops = helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
		Tag tag = GolemData.CODEC.encodeStart(ops, d).getOrThrow();
		GolemData r = GolemData.CODEC.parse(ops, tag).getOrThrow();
		helper.assertTrue(r.role == SorterRole.SUPPORTER && d.leader.equals(r.leader), "round trip");
		CompoundTag ct = ((CompoundTag) tag).copy();
		ct.remove("sorter_role");
		ct.remove("sorter_leader");
		r = GolemData.CODEC.parse(ops, ct).getOrThrow();
		helper.assertTrue(r.role == SorterRole.LEADER && r.leader == null, "an old save is a leader");
		ct.putString("sorter_role", "nonsense");
		r = GolemData.CODEC.parse(ops, ct).getOrThrow();
		helper.assertTrue(r.role == SorterRole.LEADER, "garbage is a leader");
		helper.succeed();
	}

	/** The anchor reset never clears a shared plan object in place (copy on write). */
	@GameTest
	public void anchorResetCopiesOnWrite(GameTestHelper helper) {
		floor(helper);
		GolemData d1 = new GolemData();
		d1.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, 1)));
		d1.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, 3)));
		d1.storage.plan.put(helper.absolutePos(A).asLong(), STONE);
		StoragePlan.syncCore(helper.getLevel(), d1, helper.absolutePos(INPUT), List.of(), false, 0);
		GolemData d2 = new GolemData();
		d2.storage = d1.storage;
		StoragePlanData shared = d1.storage;
		StoragePlan.syncCore(helper.getLevel(), d1, helper.absolutePos(INPUT2), List.of(), false, 1);
		helper.assertTrue(d1.storage != shared && d1.storage.plan.isEmpty(), "the re-anchored golem has a fresh private plan");
		helper.assertTrue(d2.storage == shared && shared.plan.size() == 1, "the shared object is untouched");
		helper.succeed();
	}

	/** A preview only applies to the plan object it was made for. */
	@GameTest
	public void applyNeedsTheSamePlanObject(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		chest(helper, B);
		CopperGolem l = leader(helper, new BlockPos(3, 1, 5), 5);
		freeze(l, true);
		StoragePlan.get(helper.getLevel(), l);
		StoragePlan.Preview pv = StoragePlan.preview(helper.getLevel(), l);
		helper.assertTrue(pv != null, "preview");
		GolemData d = GolemData.get(l);
		d.storage = d.storage.copy();
		GolemData.save(l, d);
		helper.assertTrue(!StoragePlan.apply(helper.getLevel(), l, pv), "refused for another plan object");
		helper.succeed();
	}

	/** An idle (unbound) supporter returns its carry to the input chest and drops the chunk tickets of its old area. */
	@GameTest(maxTicks = 600)
	public void idleSupporterReturnsItsCarryAndReleasesTickets(GameTestHelper helper) {
		floor(helper);
		ChestBlockEntity input = chest(helper, INPUT2);
		CopperGolem s = supporter(helper, new BlockPos(5, 1, 5), 1, INPUT2);
		GolemData d = GolemData.get(s);
		d.items.set(0, new ItemStack(Items.STONE, 20));
		GolemData.save(s, d);
		GolemChunkLoader.keepArea(helper.getLevel(), s, Set.of(new net.minecraft.world.level.ChunkPos(helper.absolutePos(A).getX() >> 4, helper.absolutePos(A).getZ() >> 4)));
		helper.succeedWhen(() -> {
			helper.assertTrue(carried(s, Items.STONE) == 0 && count(input, Items.STONE) == 20, "carry went back: carry " + carried(s, Items.STONE) + ", input " + count(input, Items.STONE));
			helper.assertTrue(GolemChunkLoader.areaChunks(s) == 0, "area tickets released: " + GolemChunkLoader.areaChunks(s));
		});
	}

	/** A leader that cannot be found for a long time unbinds its supporters (private copy kept); while it is unloaded the hall still shows through the supporter. */
	@GameTest(maxTicks = 400)
	public void aVanishedLeaderUnbindsAfterAWhile(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		chest(helper, A);
		CopperGolem[] t = team(helper);
		plan(helper, t[0], A, STONE);
		refresh(helper, t[1]);
		freeze(t[1], true);
		t[0].discard();
		helper.runAfterDelay(5, () -> {
			refresh(helper, t[1]);
			helper.assertTrue(SorterTeam.state(t[1], GolemData.get(t[1])) == SorterTeam.Bind.LEADER_ABSENT, "waiting for the leader");
			var halls = AutoSorters.halls(helper.getLevel(), helper.getBounds().inflate(2), null).stream().filter(e -> e.input() != null && e.input().equals(helper.absolutePos(INPUT))).toList();
			helper.assertTrue(halls.size() == 1 && halls.get(0).golem().equals(t[1].getUUID()), "the hall shows through the loaded supporter: " + halls.size());
		});
		helper.runAfterDelay(AutoSorters.EXPIRY + 40, () -> {
			refresh(helper, t[1]);
			helper.assertTrue(SorterTeam.state(t[1], GolemData.get(t[1])) == SorterTeam.Bind.LEADER_ABSENT, "still waiting after the registry entry expired");
			SorterTeam.testAbsentSince(t[1], helper.getLevel().getGameTime() - SorterTeam.ABSENT_TICKS - 1);
			refresh(helper, t[1]);
			GolemData sd = GolemData.get(t[1]);
			helper.assertTrue(SorterTeam.state(t[1], sd) == SorterTeam.Bind.UNBOUND && sd.leader == null, "unbound: " + SorterTeam.state(t[1], sd));
			helper.assertTrue(sd.storage.plan.size() == 1, "private copy kept");
			helper.succeed();
		});
	}

	/** The role toggle's chat warns about the replaced or duplicated plan. */
	@GameTest
	public void roleToggleMessagesWarn(GameTestHelper helper) {
		floor(helper);
		chest(helper, INPUT);
		CopperGolem[] t = team(helper);
		String back = SorterTeam.toggleRole(helper.getLevel(), t[1], GolemData.get(t[1]));
		helper.assertTrue(back.contains("give it a different area, or both will leave each other's chests alone"), back);
		String again = SorterTeam.toggleRole(helper.getLevel(), t[1], GolemData.get(t[1]));
		helper.assertTrue(again.contains("replaced by the leader's"), again);
		helper.succeed();
	}
}

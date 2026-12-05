package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.assign.AssignMode;
import com.coppergolemsrevamped.core.FilterMode;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.profession.Profession;
import com.coppergolemsrevamped.profession.Professions;
import com.mojang.serialization.DataResult;

import java.util.UUID;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

public class GolemDataTest {
	/** Full entity save, then load into a fresh unspawned golem: proves the attachment is persistent. */
	@GameTest
	public void golemDataSurvivesSaveLoad(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		CopperGolem golem = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(2, 1, 2));
		GolemService.changeProfession(level, golem, CopperGolemsRevamped.id("transporter"));
		UUID player = UUID.randomUUID();
		BlockPos input = helper.absolutePos(new BlockPos(1, 1, 1));
		BlockPos output = helper.absolutePos(new BlockPos(5, 1, 6));
		GolemData data = GolemData.get(golem);
		data.assignments.put("input", input);
		data.assignments.put("output", output);
		data.items.set(0, new ItemStack(Items.COBBLESTONE, 64));
		data.items.set(4, new ItemStack(Items.DIAMOND, 3));
		data.following = true;
		data.followPlayer = player;
		data.spawnChest = input;
		data.autoName = "Transporter";
		data.frozen = true;
		data.xp = 13;
		data.filterMode = FilterMode.BLACKLIST;
		data.stripLogs = true;
		data.fillInOrder = true;
		data.groupSimilar = true;
		data.stackVertically = true;
		data.rememberItems = true;
		data.autoSort = true;
		data.seenItems.put(5L, new java.util.HashSet<>(java.util.List.of(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(Items.DIRT))));
		data.keepLayoutTake = true;
		data.keepLayoutStore = false;
		GolemData.save(golem, data);

		TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
		golem.saveWithoutId(out);
		CompoundTag tag = out.buildResult();

		CopperGolem copy = EntityTypes.COPPER_GOLEM.create(level, EntitySpawnReason.LOAD);
		helper.assertTrue(copy != null, "could not create a golem to load into");
		copy.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), tag));

		GolemData d = GolemData.get(copy);
		helper.assertTrue(CopperGolemsRevamped.id("transporter").equals(d.profession), "profession: " + d.profession);
		helper.assertTrue(d.assignments.size() == 2, "assignments: " + d.assignments);
		helper.assertTrue(input.equals(d.assignments.get("input")), "input: " + d.assignments.get("input"));
		helper.assertTrue(output.equals(d.assignments.get("output")), "output: " + d.assignments.get("output"));
		helper.assertTrue(d.items.size() == 18, "items size: " + d.items.size());
		helper.assertTrue(ItemStack.matches(d.items.get(0), new ItemStack(Items.COBBLESTONE, 64)), "slot 0: " + d.items.get(0));
		helper.assertTrue(ItemStack.matches(d.items.get(4), new ItemStack(Items.DIAMOND, 3)), "slot 4: " + d.items.get(4));
		helper.assertTrue(input.equals(d.spawnChest), "spawnChest: " + d.spawnChest);
		helper.assertTrue("Transporter".equals(d.autoName), "autoName: " + d.autoName);
		helper.assertTrue(d.following, "following lost");
		helper.assertTrue(player.equals(d.followPlayer), "followPlayer: " + d.followPlayer);
		helper.assertTrue(d.frozen, "frozen lost");
		helper.assertTrue(d.xp == 13, "xp: " + d.xp);
		helper.assertTrue(d.filterMode == FilterMode.BLACKLIST, "filter_mode: " + d.filterMode);
		helper.assertTrue(d.stripLogs, "strip_logs lost");
		helper.assertTrue(d.fillInOrder, "fill_in_order lost");
		helper.assertTrue(d.groupSimilar, "group_similar lost");
		helper.assertTrue(d.stackVertically, "stack_vertical lost");
		helper.assertTrue(d.rememberItems, "remember_items lost");
		helper.assertTrue(d.autoSort, "auto_sort lost");
		helper.assertTrue(d.seenItems.containsKey(5L) && d.seenItems.get(5L).contains(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(Items.DIRT)), "seen_items lost: " + d.seenItems);
		helper.assertTrue(d.keepLayoutTake && !d.keepLayoutStore, "keep_layout_take lost or keep_layout_store set");
		helper.succeed();
	}

	private static RegistryOps<Tag> ops(GameTestHelper helper) {
		return helper.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
	}

	private static CompoundTag stack(String id, int count) {
		CompoundTag t = new CompoundTag();
		t.putString("id", id);
		t.putInt("count", count);
		return t;
	}

	private static IntArrayTag pos(int x, int y, int z) {
		return new IntArrayTag(new int[] {x, y, z});
	}

	/**
	 * A save from before the newer fields (only profession, assignments, a short items list, following): every missing
	 * field gets its default, and the items list is padded to the profession's slot count.
	 */
	@GameTest
	public void oldSaveGetsDefaults(GameTestHelper helper) {
		CompoundTag tag = new CompoundTag();
		tag.putString("profession", "coppergolemsrevamped:lumber");
		CompoundTag assignments = new CompoundTag();
		assignments.put("tree", pos(1, 2, 3));
		tag.put("assignments", assignments);
		ListTag items = new ListTag();
		items.add(stack("minecraft:iron_axe", 1));
		tag.put("items", items);
		tag.putBoolean("following", false);

		GolemData d = GolemData.CODEC.parse(ops(helper), tag).getOrThrow();
		Profession lumber = Professions.get(CopperGolemsRevamped.id("lumber"));
		helper.assertTrue(lumber != null && lumber.id().equals(d.profession), "profession: " + d.profession);
		helper.assertTrue(new BlockPos(1, 2, 3).equals(d.assignments.get("tree")), "assignments: " + d.assignments);
		helper.assertTrue(d.items.size() == lumber.inventorySize(), "items not padded: " + d.items.size() + " of " + lumber.inventorySize());
		helper.assertTrue(d.items.get(0).is(Items.IRON_AXE), "slot 0: " + d.items.get(0));
		helper.assertTrue(!d.frozen, "frozen default");
		helper.assertTrue(d.xp == 0, "xp default: " + d.xp);
		helper.assertTrue(d.filterMode == FilterMode.OFF, "filter_mode default: " + d.filterMode);
		helper.assertTrue(!d.stripLogs, "strip_logs default");
		helper.assertTrue(!d.fillInOrder, "fill_in_order default (Split evenly)");
		helper.assertTrue(!d.groupSimilar, "group_similar default off");
		helper.assertTrue(!d.stackVertically, "stack_vertical default off");
		helper.assertTrue(!d.rememberItems, "remember_items default off");
		helper.assertTrue(!d.autoSort, "auto_sort default off");
		helper.assertTrue(!d.keepLayoutTake && !d.keepLayoutStore, "keep_layout defaults");
		helper.assertTrue(d.autoName == null && d.spawnChest == null && d.followPlayer == null, "nullable defaults");
		helper.succeed();
	}

	/**
	 * One undecodable stack (an item of a removed mod), one malformed field and one malformed assignment do not wipe
	 * the golem: the bad stack becomes empty in place (other slots keep their indices), the bad field gets its default,
	 * the good assignment stays.
	 */
	@GameTest
	public void badStackAndFieldAreTolerated(GameTestHelper helper) {
		CompoundTag tag = new CompoundTag();
		tag.putString("profession", "coppergolemsrevamped:transporter");
		CompoundTag assignments = new CompoundTag();
		assignments.put("input", pos(1, 2, 3));
		assignments.putString("output", "nowhere");
		tag.put("assignments", assignments);
		ListTag items = new ListTag();
		items.add(stack("minecraft:cobblestone", 64));
		items.add(stack("removedmod:gizmo", 5));
		items.add(stack("minecraft:emerald", 7));
		tag.put("items", items);
		tag.putString("xp", "lots");
		tag.putBoolean("keep_layout", true);
		tag.putBoolean("save_tools", false); // removed setting: an old save that still has it must load, the field ignored

		DataResult<GolemData> r = GolemData.CODEC.parse(ops(helper), tag);
		helper.assertTrue(r.isSuccess(), "decode failed: " + r.error().map(e -> e.message()).orElse(""));
		GolemData d = r.getOrThrow();
		helper.assertTrue(CopperGolemsRevamped.id("transporter").equals(d.profession), "profession: " + d.profession);
		helper.assertTrue(new BlockPos(1, 2, 3).equals(d.assignments.get("input")), "good assignment lost: " + d.assignments);
		helper.assertTrue(!d.assignments.containsKey("output"), "bad assignment kept: " + d.assignments);
		helper.assertTrue(d.items.size() == 18, "items size: " + d.items.size());
		helper.assertTrue(ItemStack.matches(d.items.get(0), new ItemStack(Items.COBBLESTONE, 64)), "slot 0: " + d.items.get(0));
		helper.assertTrue(d.items.get(1).isEmpty(), "bad stack not empty: " + d.items.get(1));
		helper.assertTrue(ItemStack.matches(d.items.get(2), new ItemStack(Items.EMERALD, 7)), "slot 2 shifted: " + d.items.get(2));
		helper.assertTrue(d.xp == 0, "bad xp: " + d.xp);
		helper.assertTrue(d.keepLayoutTake && d.keepLayoutStore, "old keep_layout true must turn both on");
		helper.succeed();
	}

	/** Migration: the old single keep_layout key turns both new settings on (true) or leaves both off (false); the new keys win when present. */
	@GameTest
	public void legacyKeepLayoutMigrates(GameTestHelper helper) {
		CompoundTag off = new CompoundTag();
		off.putBoolean("keep_layout", false);
		GolemData d = GolemData.CODEC.parse(ops(helper), off).getOrThrow();
		helper.assertTrue(!d.keepLayoutTake && !d.keepLayoutStore, "keep_layout false must leave both off");
		CompoundTag on = new CompoundTag();
		on.putBoolean("keep_layout", true);
		d = GolemData.CODEC.parse(ops(helper), on).getOrThrow();
		helper.assertTrue(d.keepLayoutTake && d.keepLayoutStore, "keep_layout true must turn both on");
		CompoundTag both = new CompoundTag();
		both.putBoolean("keep_layout", true);
		both.putBoolean("keep_layout_take", false);
		both.putBoolean("keep_layout_store", true);
		d = GolemData.CODEC.parse(ops(helper), both).getOrThrow();
		helper.assertTrue(!d.keepLayoutTake && d.keepLayoutStore, "new keys win over the old one");
		GolemData x = new GolemData();
		x.keepLayoutTake = true;
		Tag saved = GolemData.CODEC.encodeStart(ops(helper), x).getOrThrow();
		helper.assertTrue(saved instanceof CompoundTag c && !c.contains("keep_layout") && c.getBooleanOr("keep_layout_take", false) && !c.getBooleanOr("keep_layout_store", true),
			"old key must not be written: " + saved);
		helper.succeed();
	}

	/** A stored list longer than the profession declares keeps its extra stacks (never deleted silently). */
	@GameTest
	public void longerItemsListKeepsExtras(GameTestHelper helper) {
		Profession lumber = Professions.get(CopperGolemsRevamped.id("lumber"));
		int n = lumber.inventorySize();
		CompoundTag tag = new CompoundTag();
		tag.putString("profession", "coppergolemsrevamped:lumber");
		ListTag items = new ListTag();
		for (int i = 0; i < n; i++) items.add(new CompoundTag());
		items.add(stack("minecraft:diamond", 2));
		tag.put("items", items);
		GolemData d = GolemData.CODEC.parse(ops(helper), tag).getOrThrow();
		helper.assertTrue(d.items.size() == n + 1, "items size: " + d.items.size());
		helper.assertTrue(ItemStack.matches(d.items.get(n), new ItemStack(Items.DIAMOND, 2)), "extra stack: " + d.items.get(n));
		helper.succeed();
	}

	/** A short list on a live golem is padded on access, so the menu stays open and the tick does not throw. */
	@GameTest
	public void shortItemsListIsPaddedOnAccess(GameTestHelper helper) {
		CopperGolem golem = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(2, 1, 2));
		GolemService.changeProfession(helper.getLevel(), golem, CopperGolemsRevamped.id("cleaner"));
		GolemData d = GolemData.get(golem);
		d.items = NonNullList.of(ItemStack.EMPTY, new ItemStack(Items.STICK, 3));
		GolemData.save(golem, d);
		GolemData again = GolemData.get(golem);
		int want = Professions.get(CopperGolemsRevamped.id("cleaner")).inventorySize();
		helper.assertTrue(again.items.size() == want, "items size: " + again.items.size() + " of " + want);
		helper.assertTrue(ItemStack.matches(again.items.get(0), new ItemStack(Items.STICK, 3)), "slot 0: " + again.items.get(0));
		helper.succeed();
	}

	@GameTest
	public void assignAreaHelpers(GameTestHelper helper) {
		helper.assertTrue(AssignMode.areaFits(new BlockPos(0, 0, 0), new BlockPos(4, 9, 4), 5), "5x5 must fit 5");
		helper.assertTrue(!AssignMode.areaFits(new BlockPos(0, 0, 0), new BlockPos(5, 0, 0), 5), "6 wide must not fit 5");
		helper.succeed();
	}

	/** No assignment range (assign-mode.md): a chest 100 blocks from the golem is accepted. */
	@GameTest
	public void assignmentHasNoRange(GameTestHelper helper) {
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(1, 1, 1));
		GolemService.changeProfession(helper.getLevel(), golem, CopperGolemsRevamped.id("transporter"));
		@SuppressWarnings("removal")
		net.minecraft.server.level.ServerPlayer player = helper.makeMockServerPlayerInLevel();
		BlockPos far = helper.absolutePos(new BlockPos(100, 61, 1));
		helper.getLevel().setBlock(far, Blocks.CHEST.defaultBlockState(), 3);
		AssignMode.arm(player, golem, "output");
		helper.assertTrue(AssignMode.onClick(player, far), "click consumed");
		helper.assertTrue(far.equals(GolemData.get(golem).assignments.get("output")), "a block 100 blocks away is assigned");
		helper.assertTrue(!com.coppergolemsrevamped.ai.WalkTo.active(golem), "no confirmation walk for a far block");
		helper.getLevel().setBlock(far, Blocks.AIR.defaultBlockState(), 3); // leave no chest behind in a far chunk
		helper.succeed();
	}

	/** The far-target chat note: only beyond 32 blocks and never for the Transporter. */
	@GameTest
	public void farTargetNoteIsForNonTransportersOnly(GameTestHelper helper) {
		var lumber = CopperGolemsRevamped.id("lumber");
		helper.assertTrue(AssignMode.farNote(lumber, 20) == null, "near: no note");
		String note = AssignMode.farNote(lumber, 100.4);
		helper.assertTrue(note != null && note.startsWith("100 blocks away") && note.contains("only the Transporter walks there"), "far: " + note);
		helper.assertTrue(AssignMode.farNote(CopperGolemsRevamped.id("transporter"), 500) == null, "the Transporter walks, no note");
		helper.succeed();
	}

	/** An unloaded far target shows "Waiting: target not loaded" for a generic-status profession, never for the Transporter. */
	@GameTest
	public void unloadedTargetStatus(GameTestHelper helper) {
		CopperGolem golem = helper.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(1, 1, 1));
		GolemService.changeProfession(helper.getLevel(), golem, CopperGolemsRevamped.id("cleaner"));
		BlockPos far = helper.absolutePos(new BlockPos(1, 1, 1)).offset(4096, 0, 4096);
		helper.assertTrue(!helper.getLevel().hasChunkAt(far), "far chunk must be unloaded");
		GolemData data = GolemData.get(golem);
		data.assignments.put("area_a", far);
		data.assignments.put("area_b", far.offset(3, 0, 3));
		data.assignments.put("output", far);
		GolemData.save(golem, data);
		var p = GolemService.profession(golem);
		String st = com.coppergolemsrevamped.profession.ProfessionStatus.doing(helper.getLevel(), golem, data, p);
		helper.assertTrue("Waiting: target not loaded".equals(st), "cleaner: " + st);
		helper.assertTrue(!helper.getLevel().hasChunkAt(far), "reading the status loaded the chunk");
		helper.succeed();
	}
}

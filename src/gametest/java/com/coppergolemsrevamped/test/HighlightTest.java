package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.ai.WalkTo;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.highlight.DebugHighlights;
import com.coppergolemsrevamped.highlight.FakeDisplays;
import com.coppergolemsrevamped.highlight.Highlight;
import com.coppergolemsrevamped.highlight.HighlightCommand;
import com.coppergolemsrevamped.highlight.HighlightSettings;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;
import com.coppergolemsrevamped.highlight.Highlights;
import com.coppergolemsrevamped.menu.GolemMenu;
import com.coppergolemsrevamped.menu.Tab;
import com.mojang.serialization.JsonOps;

import java.util.ArrayList;
import java.util.List;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Highlights: settings, diff/cap/range logic, the service state, the command, the Show button, debug mode. */
public class HighlightTest {
	private static final int RED = 0xFFFF0000;

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		Highlights.forget(p); // only this player's state: other tests run concurrently on the same static service
		p.setPos(helper.absoluteVec(new Vec3(3, 1, 3)));
		return p;
	}

	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 12; x++) for (int z = 0; z < 12; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
	}

	private static Highlight block(int x) {
		return Highlight.block(new BlockPos(x, 5, 0), RED, true);
	}

	@GameTest
	public void settingsDefaultsAndCodecRoundTrip(GameTestHelper helper) {
		HighlightSettings d = HighlightSettings.DEFAULT;
		helper.assertTrue(d.show() == Show.CATEGORIES && d.range() == 12 && !d.throughWalls() && !d.debug() && d.category() == -1 && d.labels() && !d.hideEmpty(), "defaults " + d);
		HighlightSettings s = new HighlightSettings(Show.STATUS, 22, false, true, 3);
		var json = HighlightSettings.CODEC.encodeStart(JsonOps.INSTANCE, s).getOrThrow();
		HighlightSettings back = HighlightSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
		helper.assertTrue(back.equals(s), "round trip " + back);
		HighlightSettings empty = HighlightSettings.CODEC.parse(JsonOps.INSTANCE, new com.google.gson.JsonObject()).getOrThrow();
		helper.assertTrue(empty.equals(d), "an empty object decodes to the defaults " + empty);
		helper.succeed();
	}

	@GameTest
	public void settingsDialogHasDebugLastAndOldTemplateKeysStay(GameTestHelper helper) {
		var inputs = HighlightCommand.dialogJson(HighlightSettings.DEFAULT).getAsJsonArray("inputs");
		helper.assertTrue(inputs.size() == 7 && inputs.get(6).getAsJsonObject().get("key").getAsString().equals("debug"), "debug is the last input");
		helper.assertTrue(inputs.get(5).getAsJsonObject().get("key").getAsString().equals("hide_empty"), "hide_empty before debug");
		helper.succeed();
	}

	@GameTest
	public void settingsRangeSnapsAndClamps(GameTestHelper helper) {
		helper.assertTrue(HighlightSettings.snap(1) == 4 && HighlightSettings.snap(99) == 32, "clamp");
		helper.assertTrue(HighlightSettings.snap(9) == 10 && HighlightSettings.snap(8.0) == 8 && HighlightSettings.snap(13.4) == 14, "step 2");
		helper.succeed();
	}

	@GameTest
	public void settingsPersistOnThePlayer(GameTestHelper helper) {
		ServerPlayer p = player(helper);
		helper.assertTrue(HighlightSettings.get(p).equals(HighlightSettings.DEFAULT), "default without data");
		HighlightSettings s = new HighlightSettings(Show.CATEGORIES, 12, false, true, -1);
		HighlightSettings.set(p, s);
		helper.assertTrue(HighlightSettings.get(p).equals(s), "stored");
		helper.succeed();
	}

	@GameTest
	public void diffIsAddsAndRemoves(GameTestHelper helper) {
		var d = Highlights.diff(List.of(block(1), block(2)), List.of(block(2), block(3), block(3)));
		helper.assertTrue(d.add().equals(List.of(block(3))) && d.remove().equals(List.of(block(1))), "diff " + d);
		var same = Highlights.diff(List.of(block(1)), List.of(block(1)));
		helper.assertTrue(same.add().isEmpty() && same.remove().isEmpty(), "no change, no packets");
		helper.succeed();
	}

	@GameTest
	public void capDropsTheFarthest(GameTestHelper helper) {
		List<Highlight> all = new ArrayList<>();
		for (int x = 0; x < 20; x++) all.add(block(x));
		List<Highlight> kept = Highlights.cap(all, 5, new Vec3(0, 5, 0));
		helper.assertTrue(kept.size() == 5 && kept.contains(block(0)) && kept.contains(block(4)) && !kept.contains(block(5)), "nearest five " + kept);
		Highlight box = Highlight.box(new BlockPos(0, 5, 0), new BlockPos(2, 5, 2), RED, true);
		helper.assertTrue(Highlights.cap(List.of(box, block(30)), 12, new Vec3(0, 5, 0)).equals(List.of(box)), "a box costs 12 entities");
		helper.succeed();
	}

	@GameTest
	public void setSyncAndClearTrackWhatWasSent(GameTestHelper helper) {
		ServerPlayer p = player(helper);
		Highlights.set(p, "plan", List.of(block(1), Highlight.box(BlockPos.ZERO, new BlockPos(3, 0, 3), RED, false)));
		Highlights.sync(p);
		helper.assertTrue(Highlights.sent(p).size() == 2 && Highlights.sentEntityCount(p) == 13, "sent " + Highlights.sentEntityCount(p));
		Highlights.set(p, "plan", List.of(block(1)));
		Highlights.sync(p);
		helper.assertTrue(Highlights.sentEntityCount(p) == 1, "the box was removed: " + Highlights.sentEntityCount(p));
		Highlights.set(p, "show", List.of(block(1)));
		Highlights.clear(p, "plan");
		Highlights.sync(p);
		helper.assertTrue(Highlights.sentEntityCount(p) == 1, "same highlight in another channel stays one entity");
		Highlights.clear(p, "show");
		Highlights.sync(p);
		helper.assertTrue(Highlights.sent(p).isEmpty(), "everything removed");
		helper.succeed();
	}

	@GameTest
	public void flashExpires(GameTestHelper helper) {
		ServerPlayer p = player(helper);
		Highlights.flash(p, List.of(block(1)), 3);
		Highlights.sync(p);
		helper.assertTrue(Highlights.sent(p).size() == 1, "flash is sent");
		helper.runAfterDelay(6, () -> {
			Highlights.sync(p);
			helper.assertTrue(Highlights.sent(p).isEmpty() && Highlights.wanted(p).isEmpty(), "flash expired");
			helper.succeed();
		});
	}

	@GameTest
	public void fakeEntitiesCarryGlowAndColour(GameTestHelper helper) {
		List<FakeDisplays.Piece> pieces = FakeDisplays.build(helper.getLevel(), Highlight.block(helper.absolutePos(new BlockPos(1, 1, 1)), RED, true));
		helper.assertTrue(pieces.size() == 1, "a block is one entity");
		boolean glow = false, colour = false;
		for (var packet : pieces.get(0).add()) {
			if (!(packet instanceof ClientboundSetEntityDataPacket d)) continue;
			for (var v : d.packedItems()) {
				if (v.value() instanceof Integer i && i == RED) colour = true;
				if (v.value() instanceof Byte b && (b & 0x40) != 0) glow = true;
			}
		}
		helper.assertTrue(glow && colour, "glowing flag " + glow + ", glow colour override " + colour);
		helper.assertTrue(FakeDisplays.build(helper.getLevel(), Highlight.box(BlockPos.ZERO, BlockPos.ZERO, RED, true)).size() == 12, "12 edges");
		var text = FakeDisplays.build(helper.getLevel(), Highlight.text(BlockPos.ZERO, "hi", RED));
		helper.assertTrue(text.size() == 1, "text");
		boolean seeThrough = false, view = false;
		for (var packet : text.get(0).add()) {
			if (!(packet instanceof ClientboundSetEntityDataPacket d)) continue;
			for (var v : d.packedItems()) {
				if (v.value() instanceof Byte b && b == 2) seeThrough = true;
				if (v.value() instanceof Float f && f >= 2f) view = true;
			}
		}
		helper.assertTrue(seeThrough && view, "text is see-through (flag 2) and has a view range: " + seeThrough + " " + view);
		helper.assertTrue(FakeDisplays.build(helper.getLevel(), Highlight.dot(BlockPos.ZERO, RED)).size() == 1, "dot");
		helper.succeed();
	}

	@GameTest
	public void updateLoopLeavesRangeToTheSourcesAndAppliesWalls(GameTestHelper helper) {
		ServerPlayer p = player(helper);
		Vec3 pos = p.position();
		BlockPos near = BlockPos.containing(pos).offset(3, 0, 0), far = BlockPos.containing(pos).offset(20, 0, 0);
		var source = (com.coppergolemsrevamped.highlight.PlanHighlightSource) (pl, s) ->
			pl == p ? List.of(Highlight.block(near, RED, true), Highlight.block(far, RED, true)) : List.of();
		Highlights.registerSource(source);
		HighlightSettings.set(p, HighlightSettings.DEFAULT.with(Show.OFF, 8, true, false));
		Highlights.update(p);
		helper.assertTrue(Highlights.wanted(p).isEmpty(), "Show Off: nothing");
		HighlightSettings.set(p, new HighlightSettings(Show.CATEGORIES, 8, false, false, -1));
		Highlights.update(p);
		List<Highlight> w = Highlights.wanted(p);
		helper.assertTrue(w.size() == 2 && !w.get(0).throughWalls() && !w.get(1).throughWalls(), "both kept (the source decides the range), not through walls: " + w);
		HighlightSettings.set(p, HighlightSettings.get(p).with(Show.OFF, 8, false, false));
		Highlights.update(p);
		helper.assertTrue(Highlights.wanted(p).isEmpty() && Highlights.sent(p).isEmpty(), "Off clears");
		Highlights.unregisterSource(source);
		helper.succeed();
	}

	@GameTest
	public void commandSetUpdatesSettings(GameTestHelper helper) {
		ServerPlayer p = player(helper);
		var server = helper.getLevel().getServer();
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set all categories range 13.0 walls false debug true");
		HighlightSettings s = HighlightSettings.get(p);
		helper.assertTrue(s.show() == Show.CATEGORIES && s.range() == 14 && !s.throughWalls() && s.debug(), "set all " + s);
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "cg set range 6");
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set show off");
		s = HighlightSettings.get(p);
		helper.assertTrue(s.show() == Show.OFF && s.range() == 6 && s.debug(), "single settings via the alias " + s);
		server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), "coppergolem set range abc");
		helper.assertTrue(HighlightSettings.get(p).range() == 6, "a bad value changes nothing");
		helper.succeed();
	}

	@GameTest
	public void dialogBuildsForAnySettings(GameTestHelper helper) {
		for (Show m : Show.values()) {
			helper.assertTrue(HighlightCommand.dialog(new HighlightSettings(m, 30, m == Show.OFF, m == Show.STATUS, -1)) != null, "dialog for " + m);
		}
		helper.succeed();
	}

	@GameTest
	public void showButtonFlashesThroughWalls(GameTestHelper helper) {
		floor(helper);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 3));
		GolemService.changeProfession(helper.getLevel(), g, CopperGolemsRevamped.id("lumber"));
		BlockPos tree = helper.absolutePos(new BlockPos(6, 1, 6));
		GolemData data = GolemData.get(g);
		data.assignments.put("tree", tree);
		GolemData.save(g, data);
		ServerPlayer p = player(helper);
		p.setPos(g.position());
		GolemMenu menu = new GolemMenu(1, p.getInventory(), g, Tab.TARGETS);
		menu.clicked(3 * 9 + 2, 0, ContainerInput.PICKUP, p);
		List<Highlight> w = Highlights.wanted(p).stream().filter(h -> h.kind() != Highlight.Kind.TEXT).toList();
		helper.assertTrue(Highlights.wanted(p).stream().anyMatch(h -> h.kind() == Highlight.Kind.TEXT && h.text().equals("Tree")), "name label");
		helper.assertTrue(w.size() == 1 && w.get(0).kind() == Highlight.Kind.BLOCK && w.get(0).a().equals(tree) && w.get(0).throughWalls(), "block outline " + w);
		HighlightSettings.set(p, HighlightSettings.DEFAULT.with(Show.OFF, 8, false, false));
		helper.assertTrue(Highlights.wanted(p).size() == 2, "independent of the player's settings");
		helper.succeed();
	}

	@GameTest
	public void showButtonOnAnAreaFlashesABox(GameTestHelper helper) {
		floor(helper);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(3, 1, 3));
		GolemService.changeProfession(helper.getLevel(), g, CopperGolemsRevamped.id("farmer"));
		GolemData data = GolemData.get(g);
		BlockPos a = helper.absolutePos(new BlockPos(1, 1, 1)), b = helper.absolutePos(new BlockPos(4, 1, 3));
		data.assignments.put("field_a", a);
		data.assignments.put("field_b", b);
		GolemData.save(g, data);
		ServerPlayer p = player(helper);
		p.setPos(g.position());
		GolemMenu menu = new GolemMenu(1, p.getInventory(), g, Tab.TARGETS);
		menu.clicked(3 * 9 + 1, 0, ContainerInput.PICKUP, p);
		List<Highlight> w = Highlights.wanted(p).stream().filter(h -> h.kind() != Highlight.Kind.TEXT).toList();
		helper.assertTrue(Highlights.wanted(p).stream().anyMatch(h -> h.kind() == Highlight.Kind.TEXT && h.text().equals("Field")), "name label");
		helper.assertTrue(w.size() == 1 && w.get(0).kind() == Highlight.Kind.BOX && w.get(0).a().equals(a) && w.get(0).b().equals(b), "box " + w);
		helper.succeed();
	}

	@GameTest
	public void debugCollectsPathTargetsAndStatus(GameTestHelper helper) {
		floor(helper);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(1, 1, 1));
		GolemService.changeProfession(helper.getLevel(), g, CopperGolemsRevamped.id("lumber"));
		BlockPos tree = helper.absolutePos(new BlockPos(9, 1, 9));
		GolemData data = GolemData.get(g);
		data.assignments.put("tree", tree);
		GolemData.save(g, data);
		// a golem in mid-air cannot path yet
		helper.runAfterDelay(5, () -> {
			helper.assertTrue(g.getNavigation().moveTo(g.getX() + 6, g.getY(), g.getZ() + 6, 1.0), "a path exists");
			WalkTo.toBlock(helper.getLevel(), g, tree);
			List<Highlight> out = new ArrayList<>();
			DebugHighlights.collect(helper.getLevel(), g, out);
			boolean dot = out.stream().anyMatch(h -> h.kind() == Highlight.Kind.DOT);
			boolean target = out.stream().anyMatch(h -> h.kind() == Highlight.Kind.BLOCK && h.a().equals(tree) && h.argb() == DebugHighlights.TARGET);
			boolean heading = out.stream().anyMatch(h -> h.kind() == Highlight.Kind.BLOCK && h.a().equals(tree) && h.argb() == DebugHighlights.WHITE);
			boolean text = out.stream().anyMatch(h -> h.kind() == Highlight.Kind.TEXT && !h.text().isEmpty());
			helper.assertTrue(dot && target && heading && text, "dot " + dot + " target " + target + " heading " + heading + " text " + text);
			ServerPlayer p = player(helper);
			p.setPos(g.position());
			HighlightSettings.set(p, HighlightSettings.DEFAULT.with(Show.OFF, 8, true, true));
			Highlights.update(p);
			helper.assertTrue(!Highlights.wanted(p).isEmpty() && Highlights.wanted(p).stream().allMatch(Highlight::throughWalls), "debug channel is active and through walls");
			HighlightSettings.set(p, HighlightSettings.DEFAULT);
			Highlights.update(p);
			helper.assertTrue(Highlights.wanted(p).isEmpty(), "debug off clears");
			helper.succeed();
		});
	}

	@GameTest
	public void golemWithoutProfessionIsNotDebugged(GameTestHelper helper) {
		floor(helper);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(1, 1, 1));
		List<Highlight> out = new ArrayList<>();
		DebugHighlights.collect(helper.getLevel(), g, out);
		helper.assertTrue(out.isEmpty(), "no profession, nothing: " + out);
		helper.succeed();
	}

	@GameTest
	public void attachmentTypeIsRegisteredAtModInit(GameTestHelper helper) {
		helper.assertTrue(net.fabricmc.fabric.impl.attachment.AttachmentRegistryImpl.get(CopperGolemsRevamped.id("highlight_settings")) != null,
			"the settings attachment must be registered before any player data is read");
		helper.succeed();
	}

	@GameTest
	public void bareAliasOpensTheDialogToo(GameTestHelper helper) {
		var root = helper.getLevel().getServer().getCommands().getDispatcher().getRoot();
		helper.assertTrue(root.getChild("coppergolem").getCommand() != null && root.getChild("cg").getCommand() != null, "bare /cg is executable");
		helper.succeed();
	}

	@GameTest
	public void respawnedPlayerObjectStartsClean(GameTestHelper helper) {
		ServerPlayer p = player(helper);
		Highlights.set(p, "plan", List.of(block(1)));
		Highlights.sync(p);
		helper.assertTrue(Highlights.sentEntityCount(p) == 1, "sent");
		@SuppressWarnings("removal")
		ServerPlayer again = helper.makeMockServerPlayerInLevel();
		again.setUUID(p.getUUID()); // same player, new object, as after a respawn
		Highlights.sync(again);
		helper.assertTrue(Highlights.sentEntityCount(again) == 0 && Highlights.wanted(again).isEmpty(), "state reset (removes are sent for the old ids)");
		Highlights.forget(again);
		helper.succeed();
	}

	@GameTest
	public void flashChannelIsReserved(GameTestHelper helper) {
		ServerPlayer p = player(helper);
		boolean threw = false;
		try {
			Highlights.set(p, Highlights.FLASH, List.of(block(1)));
		} catch (IllegalArgumentException e) {
			threw = true;
		}
		helper.assertTrue(threw, "set() on flash is rejected");
		helper.succeed();
	}

	/** The Show flash is ordered before the plan highlights (and is capped first when the budget is short). */
	@GameTest
	public void flashHasPriorityInTheBudget(GameTestHelper helper) {
		ServerPlayer p = player(helper);
		Vec3 pos = p.position();
		Highlight near = block((int) pos.x + 1), far = block((int) pos.x + 60);
		Highlights.set(p, "debug", List.of(near)); // the plan channel is hidden during a flash (focus mode)
		Highlights.flash(p, List.of(far), 100);
		List<Highlight> w = Highlights.wanted(p);
		helper.assertTrue(w.contains(far) && w.contains(near) && w.get(0).equals(far), "flash first: " + w);
		Highlights.forget(p);
		helper.succeed();
	}
}

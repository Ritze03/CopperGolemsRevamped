package com.coppergolemsrevamped.test;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.GolemService;
import com.coppergolemsrevamped.highlight.Highlight;
import com.coppergolemsrevamped.highlight.Highlights;
import com.coppergolemsrevamped.menu.HallBrowser;
import com.coppergolemsrevamped.menu.HallMenu;
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * The /cg storage hall browser (superdoc/features/hall-browser.md). Every test is synchronous (registry cleared and halls
 * registered inside the test body), so halls of other tests ticking in parallel cannot interfere.
 */
public class HallBrowserTest {
	private static final BlockPos INPUT_A = new BlockPos(0, 1, 2);

	private static void floor(GameTestHelper helper) {
		for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
		for (int x = 0; x <= 7; x++) for (int y = 1; y <= 5; y++) for (int z = 0; z <= 7; z++) helper.setBlock(new BlockPos(x, y, z), Blocks.AIR);
	}

	/** An Auto-sort Chest Sorter with area (x 2..7, z a..b) and an input chest, registered as the only hall. */
	private static CopperGolem hall(GameTestHelper helper, BlockPos input, int z0, int z1) {
		helper.setBlock(input, Blocks.CHEST);
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(4, 1, 4));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		d.assignments.put(ChestSorterProfession.INPUT, helper.absolutePos(input));
		d.assignments.put("area_a", helper.absolutePos(new BlockPos(2, 0, z0)));
		d.assignments.put("area_b", helper.absolutePos(new BlockPos(7, 0, z1)));
		d.autoSort = true;
		GolemData.save(g, d);
		AutoSorters.refresh(helper.getLevel(), g, d);
		return g;
	}

	private static CopperGolem hallA(GameTestHelper helper) {
		floor(helper);
		AutoSorters.clear();
		HallBrowser.clearCache();
		return hall(helper, INPUT_A, 1, 3);
	}

	@SuppressWarnings("removal")
	private static ServerPlayer player(GameTestHelper helper, CopperGolem golem) {
		ServerPlayer p = helper.makeMockServerPlayerInLevel();
		p.setPos(golem.position());
		HallMenu.setSearch(p, "");
		return p;
	}

	private static Container chestAt(GameTestHelper helper, BlockPos rel) {
		return (Container) helper.getLevel().getBlockEntity(helper.absolutePos(rel));
	}

	private static void put(GameTestHelper helper, BlockPos rel, int slot, ItemStack s) {
		helper.setBlock(rel, Blocks.CHEST);
		chestAt(helper, rel).setItem(slot, s);
	}

	private static String name(ItemStack s) {
		return s.getHoverName().getString();
	}

	private static String name(HallMenu menu, int slot) {
		return name(menu.slots.get(slot).getItem());
	}

	private static HallMenu open(ServerPlayer p) {
		HallBrowser.clearCache();
		return new HallMenu(1, p.getInventory(), p);
	}

	private static void click(HallMenu menu, ServerPlayer p, int slot, int button, ContainerInput input) {
		menu.clicked(slot, button, input, p);
	}

	/** Names of the item cells (rows 1..5) in order. */
	private static List<String> items(HallMenu menu) {
		List<String> out = new ArrayList<>();
		for (int i = 9; i < 54; i++) if (!menu.slots.get(i).getItem().isEmpty()) out.add(name(menu, i));
		return out;
	}

	private static String tooltip(ItemStack s) {
		StringBuilder b = new StringBuilder();
		for (Component c : s.getOrDefault(DataComponents.LORE, net.minecraft.world.item.component.ItemLore.EMPTY).lines()) b.append(c.getString()).append('\n');
		return b.toString();
	}

	// ---- finding the hall ----

	@GameTest
	public void noHallShowsCentredMessageAndSettings(GameTestHelper helper) {
		floor(helper);
		AutoSorters.clear();
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(4, 1, 4));
		ServerPlayer p = player(helper, g);
		HallMenu menu = open(p);
		helper.assertTrue(name(menu, 22).equals("No storage hall nearby"), "centred (row 2, column 4) message, got " + name(menu, 22));
		helper.assertTrue(tooltip(menu.slots.get(22).getItem()).contains("Within 128 blocks of a Chest Sorter with Auto sort."), "lore");
		helper.assertTrue(name(menu, 8).equals("Settings"), "Settings top right");
		helper.assertTrue(items(menu).equals(List.of("No storage hall nearby")), "only the message in the body: " + items(menu));
		for (int i = 9; i < 54; i++) if (i != 22) helper.assertTrue(menu.slots.get(i).getItem().isEmpty(), "body cell " + i + " is empty");
		helper.succeed();
	}

	/** Model string of a cell's CUSTOM_MODEL_DATA, or null. */
	private static String model(HallMenu menu, int slot) {
		var cmd = menu.slots.get(slot).getItem().get(DataComponents.CUSTOM_MODEL_DATA);
		return cmd == null || cmd.strings().isEmpty() ? null : cmd.strings().get(0);
	}

	@GameTest
	public void controlCellsCarryCustomIcons(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		HallMenu menu = open(p);
		String ns = "coppergolemsrevamped:";
		helper.assertTrue((ns + "hall_search").equals(model(menu, 0)), "search icon, got " + model(menu, 0));
		helper.assertTrue(menu.slots.get(0).getItem().is(Items.NAME_TAG), "search falls back to a name tag");
		helper.assertTrue((ns + "hall_sort").equals(model(menu, 1)) && menu.slots.get(1).getItem().is(Items.HOPPER), "sort icon");
		helper.assertTrue((ns + "icon_inventory").equals(model(menu, 2)) && menu.slots.get(2).getItem().is(Items.CHEST), "hall info icon");
		helper.assertTrue((ns + "hall_prev").equals(model(menu, 3)) && menu.slots.get(3).getItem().is(Items.ARROW), "previous icon");
		helper.assertTrue((ns + "hall_page").equals(model(menu, 4)) && menu.slots.get(4).getItem().is(Items.PAPER), "page icon");
		helper.assertTrue((ns + "hall_next").equals(model(menu, 5)) && menu.slots.get(5).getItem().is(Items.ARROW), "next icon");
		helper.assertTrue((ns + "icon_settings").equals(model(menu, 8)), "settings icon");
		helper.assertTrue((ns + "hall_empty").equals(model(menu, 22)), "empty-hall note icon, got " + model(menu, 22));
		HallMenu.setSearch(p, "x");
		helper.assertTrue(Boolean.TRUE.equals(open(p).slots.get(0).getItem().get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE)), "active search glints");
		HallMenu.setSearch(p, "");
		AutoSorters.clear();
		menu = open(p);
		helper.assertTrue((ns + "hall_none").equals(model(menu, 22)) && menu.slots.get(22).getItem().is(Items.BARRIER), "no-hall icon");
		helper.succeed();
	}

	@GameTest
	public void hallWithinRangeIsFoundAndBeyondIsNot(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		var box = AutoSorters.near(helper.getLevel(), new net.minecraft.world.phys.AABB(p.position(), p.position()).inflate(10), null).get(0).box();
		p.setPos(box.maxX + 127.5, p.getY(), p.getZ());
		helper.assertTrue(HallBrowser.nearest(p, HallBrowser.RANGE) != null, "127.5 blocks away is found");
		HallMenu menu = open(p);
		helper.assertTrue(!name(menu, 22).equals("No storage hall nearby"), "browser shows the hall (the empty-hall note)");
		helper.assertTrue(menu.slots.get(2).getItem().getHoverName().getString().equals("Storage hall"), "hall info cell");
		p.setPos(box.maxX + 130, p.getY(), p.getZ());
		helper.assertTrue(HallBrowser.nearest(p, HallBrowser.RANGE) == null, "130 blocks away is not");
		helper.assertTrue(name(open(p), 22).equals("No storage hall nearby"), "message at 130");
		helper.succeed();
	}

	@GameTest
	public void nearestOfTwoHallsIsChosen(GameTestHelper helper) {
		CopperGolem a = hallA(helper);
		CopperGolem b = hall(helper, new BlockPos(0, 1, 6), 5, 7);
		ServerPlayer p = player(helper, a);
		p.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 1, 0))));
		helper.assertTrue(HallBrowser.nearest(p, 128).golem().equals(a.getUUID()), "hall A is nearer");
		p.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(4, 1, 7))));
		helper.assertTrue(HallBrowser.nearest(p, 128).golem().equals(b.getUUID()), "hall B is nearer");
		helper.succeed();
	}

	@GameTest
	public void unloadedAreaIsNotLoadedOrOffered(GameTestHelper helper) {
		floor(helper);
		AutoSorters.clear();
		CopperGolem g = helper.spawnWithNoFreeWill(EntityTypes.COPPER_GOLEM, new BlockPos(4, 1, 4));
		GolemService.changeProfession(helper.getLevel(), g, ChestSorterProfession.ID);
		GolemData d = GolemData.get(g);
		BlockPos far = helper.absolutePos(new BlockPos(0, 1, 0)).offset(900_000, 0, 900_000);
		d.assignments.put(ChestSorterProfession.INPUT, far);
		d.assignments.put("area_a", far);
		d.assignments.put("area_b", far.offset(5, 0, 5));
		d.autoSort = true;
		GolemData.save(g, d);
		AutoSorters.refresh(helper.getLevel(), g, d);
		ServerPlayer p = player(helper, g);
		p.setPos(far.getX(), far.getY(), far.getZ());
		helper.assertTrue(HallBrowser.nearest(p, 128) == null, "an unloaded hall is not offered");
		helper.assertTrue(name(open(p), 22).equals("No storage hall nearby"), "message");
		helper.assertTrue(helper.getLevel().getChunkSource().getChunkNow(far.getX() >> 4, far.getZ() >> 4) == null, "no chunk was loaded");
		helper.succeed();
	}

	@GameTest
	public void playerMovingAwayDropsTheHall(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		put(helper, new BlockPos(3, 1, 1), 0, new ItemStack(Items.DIRT, 5));
		HallMenu menu = open(p);
		helper.assertTrue(items(menu).contains("Dirt"), "dirt listed");
		p.setPos(p.getX() + 150, p.getY(), p.getZ()); // beyond 128 but inside the 160 keep range
		for (int i = 0; i < 20; i++) menu.broadcastChanges();
		helper.assertTrue(items(menu).contains("Dirt"), "an open browser keeps its hall inside 160 blocks");
		p.setPos(p.getX() + 30, p.getY(), p.getZ());
		for (int i = 0; i < 20; i++) menu.broadcastChanges();
		helper.assertTrue(name(menu, 22).equals("No storage hall nearby") && !items(menu).contains("Dirt"), "beyond 160 blocks: no hall");
		helper.succeed();
	}

	// ---- listing ----

	@GameTest
	public void listingAggregatesAcrossChestsIncludingDoublesAndInput(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		put(helper, new BlockPos(2, 1, 1), 0, new ItemStack(Items.COBBLESTONE, 64));
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(1, new ItemStack(Items.DIRT, 10));
		// a double chest: x=2 is the LEFT half (connects east), x=3 the RIGHT half
		helper.setBlock(new BlockPos(2, 1, 3), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.LEFT));
		helper.setBlock(new BlockPos(3, 1, 3), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.RIGHT));
		chestAt(helper, new BlockPos(2, 1, 3)).setItem(0, new ItemStack(Items.COBBLESTONE, 30));
		chestAt(helper, new BlockPos(3, 1, 3)).setItem(0, new ItemStack(Items.COBBLESTONE, 5));
		chestAt(helper, INPUT_A).setItem(0, new ItemStack(Items.GOLD_INGOT, 7));
		HallBrowser.clearCache();
		var found = HallBrowser.resolve(p, null);
		helper.assertTrue(found != null && found.listing().entries().size() == 3, "3 item types, got " + (found == null ? -1 : found.listing().entries().size()));
		var cobble = found.listing().entries().stream().filter(e -> e.name().equals("Cobblestone")).findFirst().orElseThrow();
		helper.assertTrue(cobble.total == 99 && cobble.stacks == 3 && cobble.perChest.size() == 2, "cobblestone 99 in 3 stacks in 2 containers: " + cobble.total + "/" + cobble.stacks + "/" + cobble.perChest.size());
		helper.assertTrue(HallBrowser.positions(found.listing(), cobble).size() == 3, "single chest + both halves of the double");
		helper.assertTrue(found.listing().entries().stream().anyMatch(e -> e.name().equals("Gold Ingot") && e.total == 7), "the input chest is part of the hall");
		helper.assertTrue(found.listing().chests().size() == 3, "single, double (once) and input: " + found.listing().chests().size());
		helper.assertTrue(HallBrowser.resolve(p, null).listing() == found.listing(), "listing is cached and shared inside 20 ticks");
		HallMenu menu = open(p);
		int slot = -1;
		for (int i = 9; i < 54; i++) if (name(menu, i).equals("Cobblestone")) slot = i;
		ItemStack cell = menu.slots.get(slot).getItem();
		helper.assertTrue(cell.getCount() == 99 && cell.is(Items.COBBLESTONE), "count shown is min(total, 99)");
		String lore = tooltip(cell);
		helper.assertTrue(lore.contains("Total: 99 (3 stacks)") && lore.contains("In 2 chests") && lore.contains("Click: highlight the chests")
			&& lore.contains("Shift-click: highlight and list positions in chat"), "lore: " + lore);
		helper.succeed();
	}

	@GameTest
	public void differentComponentsStaySeparateEntries(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		ItemStack plain = new ItemStack(Items.STICK, 3);
		ItemStack fancy = new ItemStack(Items.STICK, 4);
		fancy.set(DataComponents.CUSTOM_NAME, Component.literal("Fancy Stick"));
		put(helper, new BlockPos(2, 1, 1), 0, plain);
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(1, fancy);
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(2, new ItemStack(Items.STICK, 2));
		var l = HallBrowser.resolve(p, null).listing();
		helper.assertTrue(l.entries().size() == 2, "plain and named sticks are two entries");
		helper.assertTrue(l.entries().stream().anyMatch(e -> e.total == 5 && e.stacks == 2) && l.entries().stream().anyMatch(e -> e.total == 4), "plain sticks merge, named stay apart");
		HallMenu.setSearch(p, "fancy");
		helper.assertTrue(items(open(p)).equals(List.of("Fancy Stick")), "search finds the display name");
		helper.succeed();
	}

	@GameTest
	public void searchFiltersCaseInsensitivelyAndClears(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		put(helper, new BlockPos(2, 1, 1), 0, new ItemStack(Items.COBBLESTONE, 1));
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(1, new ItemStack(Items.DIRT, 1));
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(2, new ItemStack(Items.MOSSY_COBBLESTONE, 1));
		helper.assertTrue(items(open(p)).containsAll(List.of("Dirt", "Cobblestone", "Mossy Cobblestone")), "all listed");
		HallMenu.setSearch(p, "  COBBLE ");
		HallMenu menu = open(p);
		helper.assertTrue(items(menu).stream().filter(n -> n.contains("obble")).count() == 2 && !items(menu).contains("Dirt"), "substring, any case: " + items(menu));
		HallMenu.setSearch(p, "minecraft:dirt");
		helper.assertTrue(items(open(p)).contains("Dirt") && !items(open(p)).contains("Cobblestone"), "registry id matches too");
		HallMenu.setSearch(p, "zzzz");
		menu = open(p);
		helper.assertTrue(name(menu, 22).equals("No item matches"), "empty result message");
		click(menu, p, 0, 1, ContainerInput.PICKUP); // right-click the search cell clears it
		helper.assertTrue(menu.search().isEmpty() && items(menu).contains("Dirt"), "right click clears");
		helper.assertTrue(menu.slots.get(0).getItem().getHoverName().getString().equals("Search"), "search cell is back to plain");
		helper.succeed();
	}

	@GameTest
	public void sortModesOrderTheCells(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		put(helper, new BlockPos(2, 1, 1), 0, new ItemStack(Items.DIRT, 5));
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(1, new ItemStack(Items.APPLE, 9));
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(2, new ItemStack(Items.COBBLESTONE, 2));
		HallMenu menu = open(p);
		List<String> category = items(menu).stream().filter(n -> List.of("Dirt", "Apple", "Cobblestone").contains(n)).toList();
		helper.assertTrue(category.size() == 3, "three items: " + category);
		click(menu, p, 1, 0, ContainerInput.PICKUP);
		helper.assertTrue(name(menu, 1).equals("Sort: Count"), "next mode is count");
		List<String> byCount = items(menu).stream().filter(n -> List.of("Dirt", "Apple", "Cobblestone").contains(n)).toList();
		helper.assertTrue(byCount.equals(List.of("Apple", "Dirt", "Cobblestone")), "most first: " + byCount);
		click(menu, p, 1, 0, ContainerInput.PICKUP);
		helper.assertTrue(name(menu, 1).equals("Sort: A-Z"), "next is A-Z");
		List<String> az = items(menu).stream().filter(n -> List.of("Dirt", "Apple", "Cobblestone").contains(n)).toList();
		helper.assertTrue(az.equals(List.of("Apple", "Cobblestone", "Dirt")), "alphabetical: " + az);
		click(menu, p, 1, 0, ContainerInput.PICKUP);
		helper.assertTrue(name(menu, 1).equals("Sort: Category"), "wraps to category");
		click(menu, p, 1, 1, ContainerInput.PICKUP);
		helper.assertTrue(name(menu, 1).equals("Sort: A-Z"), "right click goes back");
		helper.succeed();
	}

	@GameTest
	public void pagesBeyond45Items(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		List<Item> some = new ArrayList<>();
		for (Item i : BuiltInRegistries.ITEM) if (i != Items.AIR && some.size() < 60 && new ItemStack(i).getMaxStackSize() > 1) some.add(i);
		helper.assertTrue(some.size() == 60, "60 test items");
		BlockPos[] spots = {new BlockPos(2, 1, 1), new BlockPos(4, 1, 1), new BlockPos(6, 1, 1)};
		for (int c = 0; c < 3; c++) {
			helper.setBlock(spots[c], Blocks.CHEST);
			for (int s = 0; s < 20; s++) chestAt(helper, spots[c]).setItem(s, new ItemStack(some.get(c * 20 + s), 1));
		}
		HallMenu menu = open(p);
		helper.assertTrue(name(menu, 4).equals("Page 1/2"), "two pages: " + name(menu, 4));
		helper.assertTrue(items(menu).stream().filter(n -> !n.equals("Page 1/2")).count() >= 45 && menu.shown().size() == 60, "60 entries");
		int filled = 0;
		for (int i = 9; i < 54; i++) if (!menu.slots.get(i).getItem().isEmpty()) filled++;
		helper.assertTrue(filled == 45, "page 1 has 45 cells, got " + filled);
		String first = name(menu, 9);
		click(menu, p, 5, 0, ContainerInput.PICKUP);
		helper.assertTrue(name(menu, 4).equals("Page 2/2"), "next page");
		filled = 0;
		for (int i = 9; i < 54; i++) if (!menu.slots.get(i).getItem().isEmpty()) filled++;
		helper.assertTrue(filled == 15 && !name(menu, 9).equals(first), "page 2 has the last 15, got " + filled);
		click(menu, p, 5, 0, ContainerInput.PICKUP);
		helper.assertTrue(name(menu, 4).equals("Page 2/2"), "no page past the end");
		click(menu, p, 3, 0, ContainerInput.PICKUP);
		helper.assertTrue(name(menu, 4).equals("Page 1/2") && name(menu, 9).equals(first), "previous page");
		click(menu, p, 3, 0, ContainerInput.PICKUP);
		helper.assertTrue(name(menu, 4).equals("Page 1/2"), "no page before the start");
		helper.succeed();
	}

	// ---- clicks ----

	@GameTest
	public void clickFlashesExactlyTheChestsHoldingTheItem(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		put(helper, new BlockPos(5, 1, 1), 0, new ItemStack(Items.DIRT, 5)); // single, no cobblestone
		helper.setBlock(new BlockPos(2, 1, 3), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.LEFT));
		helper.setBlock(new BlockPos(3, 1, 3), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.RIGHT));
		chestAt(helper, new BlockPos(3, 1, 3)).setItem(0, new ItemStack(Items.COBBLESTONE, 8)); // only the RIGHT half holds it
		put(helper, new BlockPos(6, 1, 3), 0, new ItemStack(Items.COBBLESTONE, 3));
		put(helper, new BlockPos(4, 1, 2), 0, new ItemStack(Items.IRON_INGOT, 3)); // other item
		HallMenu menu = open(p);
		int slot = -1;
		for (int i = 9; i < 54; i++) if (name(menu, i).equals("Cobblestone")) slot = i;
		click(menu, p, slot, 0, ContainerInput.PICKUP);
		Set<BlockPos> want = new HashSet<>(List.of(helper.absolutePos(new BlockPos(2, 1, 3)), helper.absolutePos(new BlockPos(3, 1, 3)), helper.absolutePos(new BlockPos(6, 1, 3))));
		Set<BlockPos> got = new HashSet<>();
		int names = 0;
		for (Highlight h : Highlights.wanted(p)) {
			if (h.kind() == Highlight.Kind.TEXT) { // the item name above each flashed chest
				helper.assertTrue(h.text().equals("Cobblestone"), "label is the item name: " + h.text());
				names++;
				continue;
			}
			helper.assertTrue(h.throughWalls() && h.kind() == Highlight.Kind.BLOCK, "block outlines through walls");
			got.add(h.a());
		}
		helper.assertTrue(names == 2, "one name label per chest (the double counts once): " + names);
		helper.assertTrue(got.equals(want), "flashed " + got + " wanted " + want);
		Highlights.forget(p);
		click(menu, p, slot, 0, ContainerInput.QUICK_MOVE); // shift-click: same flash plus the chat list
		helper.assertTrue(Highlights.wanted(p).stream().filter(h -> h.kind() == Highlight.Kind.BLOCK).count() == 3, "shift-click flashes the same three");
		Highlights.forget(p);
		helper.succeed();
	}

	@GameTest
	public void settingsButtonOpensTheSettingsDialog(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		HallMenu menu = open(p);
		AtomicInteger opened = new AtomicInteger();
		var old = HallMenu.settingsOpener;
		HallMenu.settingsOpener = pl -> opened.incrementAndGet();
		try {
			click(menu, p, 8, 0, ContainerInput.PICKUP);
		} finally {
			HallMenu.settingsOpener = old;
		}
		helper.assertTrue(opened.get() == 1, "the settings button runs the settings opener");
		helper.assertTrue(com.coppergolemsrevamped.highlight.HighlightCommand.dialog(com.coppergolemsrevamped.highlight.HighlightSettings.DEFAULT) != null, "settings dialog parses");
		helper.assertTrue(HallMenu.searchDialog("abc") != null, "search dialog parses");
		var root = helper.getLevel().getServer().getCommands().getDispatcher().getRoot();
		var cg = root.getChild("cg");
		helper.assertTrue(cg.getRedirect() != null && root.getChild("coppergolem").getChild("settings") != null && root.getChild("coppergolem").getChild("search") != null, "/cg settings and /cg search exist");
		helper.succeed();
	}

	@GameTest
	public void searchTextDecodingAndLimits(GameTestHelper helper) {
		helper.assertTrue(HallMenu.decodeSearch(":").isEmpty(), "sentinel alone clears");
		helper.assertTrue(HallMenu.decodeSearch(":jack o\\'lantern").equals("jack o'lantern"), "dialog escapes are undone");
		helper.assertTrue(HallMenu.decodeSearch(":a\\\\b\\\"c").equals("a\\b\"c"), "backslash and quote");
		helper.assertTrue(HallMenu.decodeSearch("jack o'lantern").equals("jack o'lantern") && HallMenu.decodeSearch("a\\b").equals("a\\b"), "chat text is used as typed");
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		HallMenu.setSearch(p, "x".repeat(80));
		HallMenu menu = open(p);
		helper.assertTrue(menu.search().length() == HallMenu.MAX_SEARCH, "search capped at 50");
		helper.assertTrue(HallMenu.searchDialog("x".repeat(80)) != null, "dialog with an over-long initial still parses");
		helper.succeed();
	}

	@GameTest
	public void idSearchMatchesThePathOrAFullId(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		put(helper, new BlockPos(2, 1, 1), 0, new ItemStack(Items.DIRT, 1));
		HallMenu.setSearch(p, "mine");
		helper.assertTrue(items(open(p)).isEmpty() || !items(open(p)).contains("Dirt"), "'mine' is not matched by the namespace");
		HallMenu.setSearch(p, "minecraft:di");
		helper.assertTrue(items(open(p)).contains("Dirt"), "a full id prefix matches");
		HallMenu.setSearch(p, "irt");
		helper.assertTrue(items(open(p)).contains("Dirt"), "the id path matches");
		helper.succeed();
	}

	@GameTest
	public void loreIsTrimmedBelowTheLimit(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		ItemStack s = new ItemStack(Items.DIRT, 1);
		List<Component> many = new ArrayList<>();
		for (int i = 0; i < 256; i++) many.add(Component.literal("l" + i));
		s.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(many));
		put(helper, new BlockPos(2, 1, 1), 0, s);
		HallMenu menu = open(p);
		int slot = -1;
		for (int i = 9; i < 54; i++) if (!menu.slots.get(i).getItem().isEmpty()) slot = i;
		helper.assertTrue(slot > 0 && tooltip(menu.slots.get(slot).getItem()).contains("Total: 1"), "item with 256 lore lines still gets its lines");
		helper.succeed();
	}

	@GameTest
	public void secondClickReplacesTheFirstFlash(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		put(helper, new BlockPos(2, 1, 1), 0, new ItemStack(Items.APPLE, 1));
		put(helper, new BlockPos(5, 1, 1), 0, new ItemStack(Items.DIRT, 1));
		HallMenu menu = open(p);
		int a = -1, d = -1;
		for (int i = 9; i < 54; i++) {
			if (name(menu, i).equals("Apple")) a = i;
			if (name(menu, i).equals("Dirt")) d = i;
		}
		Highlights.flash(p, List.of(Highlight.block(helper.absolutePos(new BlockPos(0, 1, 0)), 0xFFFFAA00, true, 0.01)), 200); // a Show flash stays
		click(menu, p, a, 0, ContainerInput.PICKUP);
		click(menu, p, d, 0, ContainerInput.PICKUP);
		Set<BlockPos> got = new HashSet<>();
		for (Highlight h : Highlights.wanted(p)) if (h.kind() == Highlight.Kind.BLOCK) got.add(h.a());
		helper.assertTrue(got.equals(Set.of(helper.absolutePos(new BlockPos(5, 1, 1)), helper.absolutePos(new BlockPos(0, 1, 0)))), "only the last browser flash and the Show flash: " + got);
		Highlights.forget(p);
		helper.succeed();
	}

	@GameTest
	public void doubleChestHalfNeedsItsPartner(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		// a lone LEFT half (stale state, no partner): listed as a single container with one position
		helper.setBlock(new BlockPos(2, 1, 1), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.TYPE, ChestType.LEFT));
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(0, new ItemStack(Items.DIRT, 1));
		var l = HallBrowser.resolve(p, null).listing();
		helper.assertTrue(HallBrowser.positions(l, l.entries().get(0)).size() == 1, "no phantom partner position");
		helper.succeed();
	}

	// ---- safety ----

	private static List<String> contents(GameTestHelper helper, BlockPos... rels) {
		List<String> out = new ArrayList<>();
		for (BlockPos r : rels) {
			Container c = chestAt(helper, r);
			for (int i = 0; i < c.getContainerSize(); i++) out.add(r + ":" + i + ":" + c.getItem(i));
		}
		return out;
	}

	@GameTest
	public void everyClickTypeLeavesEverythingUnchanged(GameTestHelper helper) {
		CopperGolem g = hallA(helper);
		ServerPlayer p = player(helper, g);
		put(helper, new BlockPos(2, 1, 1), 0, new ItemStack(Items.DIRT, 5));
		chestAt(helper, new BlockPos(2, 1, 1)).setItem(1, new ItemStack(Items.APPLE, 9));
		BlockPos[] chests = {new BlockPos(2, 1, 1), INPUT_A};
		List<String> before = contents(helper, chests);
		HallMenu menu = open(p);
		String[] names = new String[54];
		for (int i = 0; i < 54; i++) names[i] = name(menu, i) + menu.slots.get(i).getItem().getCount();
		ItemStack carried = new ItemStack(Items.DIAMOND, 5);
		for (int pass = 0; pass < 2; pass++) {
			menu.setCarried(pass == 0 ? ItemStack.EMPTY : carried.copy());
			for (ContainerInput in : ContainerInput.values()) {
				if (in == ContainerInput.QUICK_CRAFT) continue; // a drag is built from several packets and never reaches a slot (mayPlace is false)
				for (int slot = 0; slot < 54; slot++) {
					if (slot >= 9 && slot != 9 && slot != 10 && slot != 22 && slot != 53) continue; // bar, first items, centre, last
					for (int button : in == ContainerInput.SWAP ? new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 40} : new int[] {0, 1}) {
						if (in == ContainerInput.PICKUP || in == ContainerInput.QUICK_MOVE) {
							if (slot == 0 || slot == 1 || slot == 8 || slot == 3 || slot == 5) continue; // controls: tested elsewhere (would open dialogs / change state)
						}
						menu.clicked(slot, button, in, p);
					}
				}
			}
			// crafting-style drag over the hall cells
			menu.clicked(-999, 0, ContainerInput.QUICK_CRAFT, p);
			menu.clicked(9, 1, ContainerInput.QUICK_CRAFT, p);
			menu.clicked(10, 1, ContainerInput.QUICK_CRAFT, p);
			menu.clicked(-999, 2, ContainerInput.QUICK_CRAFT, p);
			helper.assertTrue(menu.getCarried().getCount() == (pass == 0 ? 0 : 5), "the cursor stays as it was (pass " + pass + ")");
		}
		for (int i = 0; i < p.getInventory().getContainerSize(); i++) helper.assertTrue(p.getInventory().getItem(i).isEmpty(), "inventory slot " + i + " stays empty: " + p.getInventory().getItem(i));
		for (int i = 0; i < 54; i++) helper.assertTrue((name(menu, i) + menu.slots.get(i).getItem().getCount()).equals(names[i]), "cell " + i + " unchanged");
		helper.assertTrue(contents(helper, chests).equals(before), "the hall's chests are unchanged");
		helper.assertTrue(menu.quickMoveStack(p, 12).isEmpty() && menu.quickMoveStack(p, 60).isEmpty(), "quick move moves nothing");
		helper.succeed();
	}
}

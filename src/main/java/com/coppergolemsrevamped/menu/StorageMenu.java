package com.coppergolemsrevamped.menu;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.core.StoragePlanData.FillOrder;
import com.coppergolemsrevamped.highlight.Highlight;
import com.coppergolemsrevamped.highlight.Highlights;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.BlockView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.View;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.jspecify.annotations.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * The Chest Sorter's "Storage plan" pages (superdoc/features/storage-plan.md, storage-menu.md). While a
 * {@link GolemMenu} has one, its 54 cells show these pages instead of the tab bar and tab content: row 0 is this menu's own
 * bar, rows 1..5 the page (overview of the blocks, one block with the paint legend, plan settings, the re-plan
 * comparison, the layout slots, or a hint). Only vanilla items, names and lore; nothing needs the resource pack.
 * State here is only what the pages need (page, block, part, brush, comparison); the plan itself lives in
 * {@link StoragePlan}, which every action goes through.
 */
final class StorageMenu {
	enum Page { OVERVIEW, BLOCK, SETTINGS, REPLAN, SLOTS }

	static final int COLS = GolemMenu.COLS;
	/** Overview cells per page (rows 1..5). */
	static final int OVERVIEW_PAGE = 45;
	/** Block view: rows 1..3, 9 columns. */
	static final int VIEW_ROWS = 3, VIEW_COLS = 9;
	static final int BRUSH_ERASER = -1;
	/** Ticks a flashed block stays visible (10 s). */
	static final int FLASH_TICKS = 200;
	static final String[] SIZE_NAMES = {"Small", "Normal", "Large", "Huge"};

	private final GolemMenu m;
	Page page = Page.OVERVIEW;
	int block;
	int part;
	int overviewPage;
	/** Selected brush: a category index, or {@link #BRUSH_ERASER} (hand back to the golem). */
	int brush = BRUSH_ERASER;
	/** Re-plan comparison: chests per category now and after the re-plan (null until computed). */
	int @Nullable [] oldCounts;
	int @Nullable [] newCounts;

	StorageMenu(GolemMenu m) {
		this.m = m;
	}

	/** Ticks within which a second identical click on the same cell is ignored (double-click PICKUP would toggle twice). */
	static final int DEBOUNCE_TICKS = 4;
	private int lastSlot = -1, lastButton = -1;
	private ContainerInput lastInput;
	private long lastTick = Long.MIN_VALUE;

	/** True when this click repeats the previous one on the same cell within {@link #DEBOUNCE_TICKS}; otherwise records it. */
	boolean debounced(int slot, int button, ContainerInput input) {
		long now = level().getGameTime();
		boolean same = slot == lastSlot && button == lastButton && input == lastInput && now - lastTick >= 0 && now - lastTick < DEBOUNCE_TICKS;
		if (!same) {
			lastSlot = slot;
			lastButton = button;
			lastInput = input;
			lastTick = now;
		}
		return same;
	}

	private ServerLevel level() {
		return (ServerLevel) m.golem().level();
	}

	private View view() {
		return StoragePlan.get(level(), m.golem());
	}

	// ---- item helpers ----

	private static Component name(String text, ChatFormatting color) {
		return GolemIcon.line(text, color);
	}

	private static ItemStack item(Item base, Component name, List<Component> lore, boolean glint, int count) {
		ItemStack s = GolemIcon.plain(base, name, lore, glint);
		if (count > 64) s.set(DataComponents.MAX_STACK_SIZE, 99);
		s.setCount(Math.max(1, Math.min(99, count)));
		return s;
	}

	private static List<Component> lore(String... lines) {
		List<Component> out = new ArrayList<>();
		for (String l : lines) out.add(GolemIcon.line(l));
		return out;
	}

	private static Cell.Icon icon(ItemStack s) {
		return new Cell.Icon(s, null);
	}

	private static Cell.Icon icon(ItemStack s, Cell.Control c) {
		return new Cell.Icon(s, c);
	}

	private static void set(Cell[] cells, int row, int col, Cell c) {
		cells[row * COLS + col] = c;
	}

	private static String catName(int cat) {
		return StorageCategories.catName(cat);
	}

	/** Chest in the category's dye colour: concrete, wool or terracotta by sub-category (so neighbours differ). */
	static Item chestItem(DyeColor color, int sub) {
		return switch (Math.floorMod(sub, 3)) {
			case 0 -> Items.CONCRETE.pick(color);
			case 1 -> Items.WOOL.pick(color);
			default -> Items.DYED_TERRACOTTA.pick(color);
		};
	}

	private static String chests(int n) {
		return n + (n == 1 ? " chest" : " chests");
	}

	static int sizeIndex(float multiplier) {
		int best = 0;
		for (int i = 0; i < StoragePlanData.MULTIPLIERS.length; i++) {
			if (Math.abs(StoragePlanData.MULTIPLIERS[i] - multiplier) < Math.abs(StoragePlanData.MULTIPLIERS[best] - multiplier)) best = i;
		}
		return best;
	}

	/** Cell (row, column) of the i-th legend-style category cell, starting at {@code row}: 9 per row. */
	private static int legendCell(int row, int i) {
		return (row + i / COLS) * COLS + i % COLS;
	}

	// ---- build ----

	void build(Cell[] cells) {
		Arrays.fill(cells, icon(GolemIcon.filler()));
		for (int c = 0; c < COLS; c++) set(cells, 0, c, icon(GolemIcon.barFiller()));
		GolemData data = GolemData.get(m.golem());
		if (!data.autoSort) {
			back(cells);
			set(cells, 3, 4, icon(item(Items.CHEST, name("Auto sort is off", ChatFormatting.GOLD),
				lore("The storage plan belongs to Auto sort.", "Click to turn Auto sort on."), false, 1), (p, b) -> {
					m.toggleAutoSort();
				}));
			return;
		}
		View v = view();
		if (v.blocks().isEmpty()) {
			back(cells);
			set(cells, 3, 4, icon(item(Items.BARRIER, name("No chests to plan", ChatFormatting.GOLD),
				lore("Assign an input chest and an area with chests", "on the Targets tab first."), false, 1)));
			return;
		}
		block = Math.max(0, Math.min(block, v.blocks().size() - 1));
		if (page == Page.BLOCK) part = Math.max(0, Math.min(part, parts(v.blocks().get(block)) - 1));
		overviewPage = Math.max(0, Math.min(overviewPage, (v.blocks().size() - 1) / OVERVIEW_PAGE));
		bar(cells, v, data);
		switch (page) {
			case OVERVIEW -> overview(cells, v);
			case BLOCK -> blockPage(cells, v);
			case SETTINGS -> settings(cells, data);
			case REPLAN -> replanPage(cells);
			case SLOTS -> slots(cells, data);
		}
	}

	private void back(Cell[] cells) {
		set(cells, 0, 0, icon(item(Items.ARROW, name("Back", ChatFormatting.WHITE), lore("Back to the golem's Settings"), false, 1),
			(p, b) -> m.closeStorage()));
	}

	/** Re-renders the menu after an action. */
	private void refresh() {
		m.rebuild();
	}

	private void go(Page p) {
		page = p;
		m.rebuild();
	}

	// ---- bar (row 0) ----

	private void bar(Cell[] cells, View v, GolemData data) {
		boolean overview = page == Page.OVERVIEW;
		set(cells, 0, 0, icon(item(overview ? Items.ARROW : Items.COMPASS,
			name(overview ? "Back" : "Overview", ChatFormatting.WHITE),
			lore(overview ? "Back to the golem's Settings" : "All blocks of the hall"), false, 1),
			(p, b) -> {
				if (page == Page.OVERVIEW) m.closeStorage();
				else go(Page.OVERVIEW);
			}));
		boolean overviewPaging = page == Page.OVERVIEW;
		boolean blockPaging = page == Page.BLOCK;
		int pages = (v.blocks().size() - 1) / OVERVIEW_PAGE + 1;
		boolean hasPrev = overviewPaging ? overviewPage > 0 : blockPaging && block > 0;
		boolean hasNext = overviewPaging ? overviewPage < pages - 1 : blockPaging && block < v.blocks().size() - 1;
		set(cells, 0, 1, hasPrev
			? icon(item(Items.ARROW, name(overviewPaging ? "Previous page" : "Previous block", ChatFormatting.WHITE), List.of(), false, 1), (p, b) -> {
				if (page == Page.OVERVIEW) overviewPage--;
				else {
					block--;
					part = 0;
				}
				refresh();
			}) : icon(GolemIcon.barFiller()));
		set(cells, 0, 3, hasNext
			? icon(item(Items.ARROW, name(overviewPaging ? "Next page" : "Next block", ChatFormatting.WHITE), List.of(), false, 1), (p, b) -> {
				if (page == Page.OVERVIEW) overviewPage++;
				else {
					block++;
					part = 0;
				}
				refresh();
			}) : icon(GolemIcon.barFiller()));
		// info / banner
		List<Component> info = new ArrayList<>();
		info.add(GolemIcon.line(chests(total(v)) + " in " + v.blocks().size() + (v.blocks().size() == 1 ? " block" : " blocks")));
		if (page == Page.BLOCK) {
			BlockView bv = v.blocks().get(block);
			info.add(GolemIcon.line("Block " + (block + 1) + ": " + bv.w() + " wide, " + bv.h() + " high, " + bv.d() + " deep"));
			if (parts(bv) > 1) info.add(GolemIcon.line("Part " + (part + 1) + " of " + parts(bv)));
		}
		info.add(GolemIcon.line("Brush: " + brushName(), ChatFormatting.AQUA));
		String title = switch (page) {
			case OVERVIEW -> "Storage plan";
			case BLOCK -> "Block " + (block + 1) + " of " + v.blocks().size();
			case SETTINGS -> "Plan settings";
			case REPLAN -> "Re-plan";
			case SLOTS -> "Layout slots";
		};
		if (v.newChestCount() > 0) {
			String banner = v.newChestCount() + (v.newChestCount() == 1 ? " new chest is" : " new chests are") + " Overflow. Re-plan to use them.";
			info.add(0, GolemIcon.line(banner, ChatFormatting.GOLD));
			info.add(GolemIcon.line("Click: plan settings", ChatFormatting.DARK_GRAY));
			set(cells, 0, 2, icon(item(Items.BANNER.red(), name(title + ": " + banner, ChatFormatting.GOLD), info, false, 1), (p, b) -> go(Page.SETTINGS)));
		} else {
			info.add(GolemIcon.line("Click: plan settings", ChatFormatting.DARK_GRAY));
			set(cells, 0, 2, icon(item(Items.OAK_SIGN, name(title, ChatFormatting.WHITE), info, false, 1), (p, b) -> go(Page.SETTINGS)));
		}
		// next part, or the plan settings
		if (page == Page.BLOCK && parts(v.blocks().get(block)) > 1) {
			int n = parts(v.blocks().get(block));
			set(cells, 0, 4, icon(item(Items.SPECTRAL_ARROW, name("Next part", ChatFormatting.WHITE),
				lore("This block has more chests than fit", "Part " + (part + 1) + " of " + n), false, 1), (p, b) -> {
					part = (part + 1) % n;
					refresh();
				}));
		} else {
			set(cells, 0, 4, icon(item(Items.COMPARATOR, name("Plan settings", ChatFormatting.WHITE),
				lore("Fill order, spare chests, category sizes", "Each change re-plans the hall"), page == Page.SETTINGS, 1),
				(p, b) -> go(Page.SETTINGS)));
		}
		boolean even = data.storage.even;
		set(cells, 0, 5, icon(item(Items.REPEATER, name("Even sorting: " + (even ? "on" : "off"), ChatFormatting.WHITE),
			lore("A category ends on a full row (column)", "so the shelves look tidy", "Click to switch; this re-plans the hall"), even, 1),
			(p, b) -> {
				if (!StoragePlan.setEven(level(), m.golem(), !GolemData.get(m.golem()).storage.even)) notLoaded(p);
				refresh();
			}));
		boolean fresh = v.newChestCount() > 0;
		List<Component> rl = new ArrayList<>(lore("Plans the whole hall anew", "Shows the old and the new layout first", "Painted chests keep their category"));
		if (fresh) rl.add(0, GolemIcon.line(v.newChestCount() + " new chests wait to be used", ChatFormatting.GOLD));
		set(cells, 0, 6, icon(item(Items.ANVIL, name("Re-plan", fresh ? ChatFormatting.GOLD : ChatFormatting.WHITE), rl, fresh, 1),
			(p, b) -> startReplan(p)));
		set(cells, 0, 7, icon(item(Items.BOOKSHELF, name("Layout slots", ChatFormatting.WHITE),
			lore("Save the plan, load it back later"), page == Page.SLOTS, 1), (p, b) -> go(Page.SLOTS)));
		set(cells, 0, 8, icon(item(Items.BOOK, name("Help", ChatFormatting.WHITE), helpLore(), false, 1), (p, b) -> sendHelp(p)));
	}

	private static List<String> helpLines() {
		return List.of(
			"Overview: click a block to open it. Shift+left paints the whole block with the brush. Right-click shows it in the world.",
			"Pick a brush in the legend at the bottom of a block (Golem decides = eraser).",
			"Chest: left paints it with the brush. Shift+left paints its whole row. Right hands it back to the golem. Shift+right hands the whole row back.",
			"You only paint the main category; the golem picks the sub-category.",
			"Re-plan compares the old and the new layout before it changes anything.",
			"New chests are Overflow until you re-plan.");
	}

	private static List<Component> helpLore() {
		List<Component> out = new ArrayList<>();
		out.add(GolemIcon.line("Controls (click for chat help):"));
		out.add(GolemIcon.line("Left: paint with the brush"));
		out.add(GolemIcon.line("Shift+left: paint the whole row / block"));
		out.add(GolemIcon.line("Right: hand back to the golem"));
		out.add(GolemIcon.line("Shift+right: hand the whole row back"));
		out.add(GolemIcon.line("Overview: right-click shows the block"));
		return out;
	}

	private void sendHelp(ServerPlayer p) {
		p.sendSystemMessage(Component.literal("-- Storage plan --"));
		for (String l : helpLines()) p.sendSystemMessage(Component.literal(l));
	}

	private String brushName() {
		return brush == BRUSH_ERASER ? "Golem decides" : catName(brush);
	}

	private static int total(View v) {
		int n = 0;
		for (BlockView b : v.blocks()) n += b.chests().size();
		return n;
	}

	private static void notLoaded(ServerPlayer p) {
		p.sendSystemMessage(Component.literal("Part of the area is not loaded, the plan was not changed."));
	}

	// ---- overview ----

	private static int[] catCounts(List<ChestView> chests) {
		int[] n = new int[StorageCategories.ALL.size()];
		for (ChestView c : chests) n[c.cat()]++;
		return n;
	}

	private void overview(Cell[] cells, View v) {
		for (int k = 0; k < OVERVIEW_PAGE; k++) {
			int idx = overviewPage * OVERVIEW_PAGE + k;
			if (idx >= v.blocks().size()) break;
			BlockView bv = v.blocks().get(idx);
			BlockPos first = bv.chests().get(0).pos();
			int[] n = catCounts(bv.chests());
			int dominant = 0;
			for (int c = 1; c < n.length; c++) if (n[c] > n[dominant]) dominant = c;
			List<Component> lore = new ArrayList<>();
			lore.add(GolemIcon.line(chests(bv.chests().size()) + ", " + bv.w() + " x " + bv.h() + " x " + bv.d()));
			for (int c = 0; c < n.length; c++) if (n[c] > 0) lore.add(GolemIcon.line(catName(c) + ": " + chests(n[c]), ChatFormatting.WHITE));
			lore.add(GolemIcon.line("Left: open the block", ChatFormatting.DARK_GRAY));
			lore.add(GolemIcon.line("Shift+left: paint it all with the brush", ChatFormatting.DARK_GRAY));
			lore.add(GolemIcon.line("Right: show it in the world", ChatFormatting.DARK_GRAY));
			ItemStack s = item(Items.WOOL.pick(StorageCategories.color(dominant)), name("Block " + (idx + 1), ChatFormatting.WHITE), lore, false, bv.chests().size());
			set(cells, 1 + k / COLS, k % COLS, icon(s, (Cell.InputControl) (p, b, in) -> {
				// the block is found again by its first chest: a re-detected hall may have another block order by now
				BlockView now = findBlock(first);
				if (now != null) {
					if (b == 1) {
						flash(p, now);
					} else if (in == ContainerInput.QUICK_MOVE) {
						paintAll(p, now.chests());
					} else {
						block = now.index();
						part = 0;
						page = Page.BLOCK;
					}
				}
				refresh();
			}));
		}
	}

	private @Nullable BlockView findBlock(BlockPos firstChest) {
		for (BlockView b : view().blocks()) if (!b.chests().isEmpty() && b.chests().get(0).pos().equals(firstChest)) return b;
		return null;
	}

	/** The other half of a double chest at {@code pos}, or null for a single chest. */
	private static @Nullable BlockPos otherHalf(ServerLevel level, BlockPos pos) {
		BlockState st = level.getBlockState(pos);
		if (st.getBlock() instanceof ChestBlock && st.hasProperty(ChestBlock.TYPE) && st.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
			return pos.relative(ChestBlock.getConnectedDirection(st));
		}
		return null;
	}

	private void flash(ServerPlayer p, BlockView bv) {
		List<Highlight> list = new ArrayList<>();
		for (ChestView c : bv.chests()) {
			int argb = 0xFF000000 | c.color().getTextureDiffuseColor();
			list.add(Highlight.block(c.pos(), argb, true));
			BlockPos other = otherHalf(level(), c.pos());
			if (other != null) list.add(Highlight.block(other, argb, true));
		}
		Highlights.flash(p, list, FLASH_TICKS);
		p.sendSystemMessage(Component.literal("Block " + (bv.index() + 1) + " is shown for " + FLASH_TICKS / 20 + " seconds."));
	}

	/** Paints (or, with the eraser, hands back) every chest in the list; tells the player when the area is not loaded. */
	private void paintAll(ServerPlayer p, List<ChestView> list) {
		boolean ok = true;
		for (ChestView c : list) ok &= apply(c.pos(), true);
		if (!ok) notLoaded(p);
	}

	/** One chest with the current brush ({@code paint}) or handed back to the golem. */
	private boolean apply(BlockPos pos, boolean paint) {
		if (paint && brush != BRUSH_ERASER) return StoragePlan.paint(level(), m.golem(), pos, brush);
		return StoragePlan.unpaint(level(), m.golem(), pos);
	}

	// ---- block page ----

	/** A block's chests laid out as faces (rows: one layer at one depth) times columns (along the long axis). */
	private record Grid(List<ChestView> chests, int[] face, int[] col, int faces, int cols) {}

	private Grid grid(BlockView bv) {
		List<ChestView> chests = bv.chests();
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		for (ChestView c : chests) {
			minX = Math.min(minX, c.pos().getX());
			maxX = Math.max(maxX, c.pos().getX());
			minZ = Math.min(minZ, c.pos().getZ());
			maxZ = Math.max(maxZ, c.pos().getZ());
		}
		boolean xLong = maxX - minX >= maxZ - minZ;
		int longMin = xLong ? minX : minZ, longMax = xLong ? maxX : maxZ;
		int otherMin = xLong ? minZ : minX, otherMax = xLong ? maxZ : maxX;
		BlockPos in = GolemData.get(m.golem()).assignments.get(ChestSorterProfession.INPUT);
		int inLong = in == null ? 0 : xLong ? in.getX() : in.getZ();
		int inOther = in == null ? 0 : xLong ? in.getZ() : in.getX();
		int longSign = inLong * 2 <= longMin + longMax ? 1 : -1;
		int otherSign = inOther * 2 <= otherMin + otherMax ? 1 : -1;
		int n = chests.size();
		long[] faceKey = new long[n];
		int[] longKey = new int[n];
		TreeSet<Long> faceSet = new TreeSet<>();
		TreeSet<Integer> colSet = new TreeSet<>();
		for (int i = 0; i < n; i++) {
			BlockPos p = chests.get(i).pos();
			int l = (xLong ? p.getX() : p.getZ()) * longSign;
			int o = (xLong ? p.getZ() : p.getX()) * otherSign;
			faceKey[i] = (long) o * 4096 + (1024 - p.getY());
			longKey[i] = l;
			faceSet.add(faceKey[i]);
			colSet.add(l);
		}
		List<Long> faceList = new ArrayList<>(faceSet);
		List<Integer> colList = new ArrayList<>(colSet);
		int[] face = new int[n];
		int[] col = new int[n];
		for (int i = 0; i < n; i++) {
			face[i] = faceList.indexOf(faceKey[i]);
			col[i] = colList.indexOf(longKey[i]);
		}
		return new Grid(chests, face, col, faceList.size(), colList.size());
	}

	private int parts(BlockView bv) {
		Grid g = grid(bv);
		return ((g.faces() + VIEW_ROWS - 1) / VIEW_ROWS) * ((g.cols() + VIEW_COLS - 1) / VIEW_COLS);
	}

	private void blockPage(Cell[] cells, View v) {
		BlockView bv = v.blocks().get(block);
		Grid g = grid(bv);
		boolean columns = GolemData.get(m.golem()).storage.fillOrder == FillOrder.COLUMNS;
		int colChunks = (g.cols() + VIEW_COLS - 1) / VIEW_COLS;
		int faceChunk = part / colChunks, colChunk = part % colChunks;
		ServerLevel level = level();
		for (int i = 0; i < g.chests().size(); i++) {
			int f = g.face()[i], c = g.col()[i];
			if (f / VIEW_ROWS != faceChunk || c / VIEW_COLS != colChunk) continue;
			ChestView cv = g.chests().get(i);
			List<ChestView> row = new ArrayList<>();
			for (int j = 0; j < g.chests().size(); j++) {
				if (columns ? g.col()[j] == c : g.face()[j] == f) row.add(g.chests().get(j));
			}
			set(cells, 1 + f % VIEW_ROWS, c % VIEW_COLS, icon(chestCell(level, cv, i + 1, columns), (Cell.InputControl) (p, b, in) -> {
				boolean shift = in == ContainerInput.QUICK_MOVE;
				boolean ok = true;
				for (ChestView t : shift ? row : List.of(cv)) ok &= apply(t.pos(), b == 0);
				if (!ok) notLoaded(p);
				refresh();
			}));
		}
		legend(cells, v);
	}

	private ItemStack chestCell(ServerLevel level, ChestView cv, int number, boolean columns) {
		List<Component> lore = new ArrayList<>();
		lore.add(GolemIcon.line("Chest " + number));
		lore.add(GolemIcon.line(cv.painted() ? "Category painted by you" : "Category chosen by the golem", cv.painted() ? ChatFormatting.AQUA : ChatFormatting.GRAY));
		lore.add(GolemIcon.line("Sub-category chosen by the golem"));
		if (cv.fresh()) lore.add(GolemIcon.line("New: Overflow until you re-plan", ChatFormatting.GOLD));
		lore.add(GolemIcon.line(switch (cv.status()) {
			case SORTED -> "Sorted";
			case WRONG -> "Wrong items";
			case EMPTY -> "Empty";
		}, switch (cv.status()) {
			case SORTED -> ChatFormatting.GREEN;
			case WRONG -> ChatFormatting.RED;
			case EMPTY -> ChatFormatting.GRAY;
		}));
		lore.add(GolemIcon.line(holds(level, cv.pos()), ChatFormatting.WHITE));
		lore.add(GolemIcon.line("Left: paint with the brush (" + brushName() + ")", ChatFormatting.DARK_GRAY));
		lore.add(GolemIcon.line("Shift+left: paint the whole " + (columns ? "column" : "row"), ChatFormatting.DARK_GRAY));
		lore.add(GolemIcon.line("Right: hand back to the golem (shift: the whole " + (columns ? "column" : "row") + ")", ChatFormatting.DARK_GRAY));
		return item(chestItem(cv.color(), cv.sub()), name(cv.catName() + " › " + cv.subName(), ChatFormatting.WHITE), lore, false, 1);
	}

	/** "Holds: A 640, B 12, C 3" (top three items by count), or "Holds: nothing". */
	private static String holds(ServerLevel level, BlockPos pos) {
		Container c = TransporterLogic.containerAt(level, pos);
		if (c == null) return "Holds: unknown";
		Map<Item, Integer> n = new LinkedHashMap<>();
		Map<Item, String> names = new LinkedHashMap<>();
		for (int i = 0; i < c.getContainerSize(); i++) {
			ItemStack s = c.getItem(i);
			if (s.isEmpty()) continue;
			n.merge(s.getItem(), s.getCount(), Integer::sum);
			names.putIfAbsent(s.getItem(), s.getHoverName().getString());
		}
		if (n.isEmpty()) return "Holds: nothing";
		List<Map.Entry<Item, Integer>> top = new ArrayList<>(n.entrySet());
		top.sort(Map.Entry.<Item, Integer>comparingByValue().reversed());
		StringBuilder sb = new StringBuilder("Holds: ");
		for (int i = 0; i < Math.min(3, top.size()); i++) {
			if (i > 0) sb.append(", ");
			sb.append(names.get(top.get(i).getKey())).append(' ').append(top.get(i).getValue());
		}
		if (top.size() > 3) sb.append(", ...");
		return sb.toString();
	}

	/** Rows 4..5: the 13 categories as brushes (count = chests of the whole hall) and the eraser. */
	private void legend(Cell[] cells, View v) {
		int[] n = new int[StorageCategories.ALL.size()];
		for (BlockView b : v.blocks()) for (ChestView c : b.chests()) n[c.cat()]++;
		for (int cat = 0; cat < n.length; cat++) {
			final int ct = cat;
			boolean sel = brush == cat;
			List<Component> lore = lore(chests(n[cat]) + " in the hall", sel ? "Selected brush" : "Click to select this brush");
			cells[legendCell(4, cat)] = icon(item(Items.DYE.pick(StorageCategories.color(cat)), name(catName(cat), ChatFormatting.WHITE), lore, sel, n[cat]),
				(p, b) -> {
					brush = ct;
					refresh();
				});
		}
		boolean sel = brush == BRUSH_ERASER;
		cells[5 * COLS + 8] = icon(item(Items.SPONGE, name("Golem decides", ChatFormatting.WHITE),
			lore("Eraser: left click hands a chest back", sel ? "Selected brush" : "Click to select"), sel, 1), (p, b) -> {
				brush = BRUSH_ERASER;
				refresh();
			});
	}

	// ---- plan settings ----

	private void settings(Cell[] cells, GolemData data) {
		StoragePlanData sd = data.storage;
		boolean rows = sd.fillOrder == FillOrder.ROWS;
		set(cells, 2, 3, icon(item(rows ? Items.OAK_SLAB : Items.LADDER, name("Fill order: " + (rows ? "rows" : "columns"), ChatFormatting.WHITE),
			lore("The order the chests of a block are filled", "Click to switch; this re-plans the hall"), false, 1), (p, b) -> {
				if (!StoragePlan.setFillOrder(level(), m.golem(), rows ? FillOrder.COLUMNS : FillOrder.ROWS)) notLoaded(p);
				refresh();
			}));
		int pct = Math.round(sd.spare * 100);
		set(cells, 2, 5, icon(item(Items.CHEST, name("Spare chests: " + pct + "%", ChatFormatting.WHITE),
			lore("Chests kept free for new items", "Click: 0%, 10%, 20%; this re-plans the hall"), false, 1), (p, b) -> {
				float cur = GolemData.get(m.golem()).storage.spare;
				int i = 0;
				for (int k = 0; k < StoragePlanData.SPARES.length; k++) if (Math.abs(StoragePlanData.SPARES[k] - cur) < 0.001f) i = k;
				if (!StoragePlan.setSpare(level(), m.golem(), StoragePlanData.SPARES[(i + 1) % StoragePlanData.SPARES.length])) notLoaded(p);
				refresh();
			}));
		set(cells, 3, 4, icon(item(Items.BOOK, name("Category size", ChatFormatting.WHITE),
			lore("How many chests a category gets", "Left: bigger, right: smaller", "Small, Normal, Large, Huge; this re-plans the hall"), false, 1)));
		for (int cat = 0; cat < StorageCategories.ALL.size(); cat++) {
			final int ct = cat;
			int idx = sizeIndex(sd.multiplier(cat));
			cells[legendCell(4, cat)] = icon(item(Items.WOOL.pick(StorageCategories.color(cat)), name(catName(cat) + ": " + SIZE_NAMES[idx], ChatFormatting.WHITE),
				lore("Left: bigger, right: smaller"), false, 1), (p, b) -> {
					int cur = sizeIndex(GolemData.get(m.golem()).storage.multiplier(ct));
					int next = Math.max(0, Math.min(StoragePlanData.MULTIPLIERS.length - 1, cur + (b == 0 ? 1 : -1)));
					if (next != cur && !StoragePlan.setMultiplier(level(), m.golem(), ct, StoragePlanData.MULTIPLIERS[next])) notLoaded(p);
					refresh();
				});
		}
	}

	// ---- re-plan comparison ----

	private static StoragePlanData copy(StoragePlanData d) {
		Tag t = StoragePlanData.CODEC.encodeStart(NbtOps.INSTANCE, d).getOrThrow();
		return StoragePlanData.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow();
	}

	/**
	 * Computes the new plan without keeping it: {@link StoragePlan} has no preview, so the stored plan data is copied,
	 * {@code replan} runs, the counts are read and the copy is put back. Same tick, so nothing else sees the interim.
	 */
	private void startReplan(ServerPlayer p) {
		View v = view();
		int cats = StorageCategories.ALL.size();
		int[] old = new int[cats];
		List<BlockPos> all = new ArrayList<>();
		for (BlockView b : v.blocks()) for (ChestView c : b.chests()) {
			old[c.cat()]++;
			all.add(c.pos());
		}
		GolemData data = GolemData.get(m.golem());
		StoragePlanData snapshot = copy(data.storage);
		boolean ok = StoragePlan.replan(level(), m.golem());
		int[] now = new int[cats];
		if (ok) {
			GolemData after = GolemData.get(m.golem());
			for (BlockPos pos : all) {
				Integer code = after.storage.plan.get(pos.asLong());
				now[code == null ? StorageCategories.OVERFLOW : StoragePlanData.catOf(code)]++;
			}
		}
		data = GolemData.get(m.golem());
		data.storage = snapshot;
		GolemData.save(m.golem(), data);
		if (!ok) {
			notLoaded(p);
			refresh();
			return;
		}
		oldCounts = old;
		newCounts = now;
		page = Page.REPLAN;
		refresh();
	}

	private void replanPage(Cell[] cells) {
		int[] old = oldCounts, now = newCounts;
		if (old == null || now == null) {
			page = Page.OVERVIEW;
			overview(cells, view());
			return;
		}
		int changed = 0;
		for (int c = 0; c < old.length; c++) if (old[c] != now[c]) changed++;
		set(cells, 1, 4, icon(item(Items.PAPER, name("Old layout → new layout", ChatFormatting.WHITE),
			lore(changed == 0 ? "No category changes size" : changed + " categories change", "Painted chests keep their category",
				"Nothing is changed until you apply"), false, 1)));
		for (int cat = 0; cat < old.length; cat++) {
			boolean diff = old[cat] != now[cat];
			cells[legendCell(2, cat)] = icon(item(Items.DYE.pick(StorageCategories.color(cat)),
				name(catName(cat) + ": " + old[cat] + " → " + now[cat], diff ? ChatFormatting.GOLD : ChatFormatting.WHITE),
				lore(chests(old[cat]) + " now, " + chests(now[cat]) + " after the re-plan"), diff, now[cat]));
		}
		set(cells, 5, 2, icon(item(Items.CONCRETE.lime(), name("Apply the new layout", ChatFormatting.GREEN),
			lore("Re-plans the hall as shown"), false, 1), (p, b) -> {
				if (!StoragePlan.replan(level(), m.golem())) notLoaded(p);
				else p.sendSystemMessage(Component.literal("The hall was re-planned."));
				oldCounts = null;
				newCounts = null;
				page = Page.OVERVIEW;
				refresh();
			}));
		set(cells, 5, 6, icon(item(Items.CONCRETE.red(), name("Keep the old layout", ChatFormatting.RED),
			lore("Changes nothing"), false, 1), (p, b) -> {
				oldCounts = null;
				newCounts = null;
				page = Page.OVERVIEW;
				refresh();
			}));
	}

	// ---- layout slots ----

	private void slots(Cell[] cells, GolemData data) {
		StoragePlanData sd = data.storage;
		for (int i = 0; i < StoragePlanData.SLOTS; i++) {
			final int slot = i;
			int col = 2 + 2 * i;
			StoragePlanData.Layout l = sd.slots[i];
			if (l == null) {
				set(cells, 2, col, icon(item(Items.MAP, name("Slot " + (i + 1) + ": empty", ChatFormatting.GRAY), lore("Nothing saved here yet"), false, 1)));
			} else {
				set(cells, 2, col, icon(item(Items.FILLED_MAP, name("Slot " + (i + 1) + ": " + chests(l.plan.size()), ChatFormatting.WHITE),
					lore(l.painted.size() + " painted", "Saved plan and paint"), false, l.plan.size())));
			}
			set(cells, 3, col, icon(item(Items.WRITABLE_BOOK, name("Save into slot " + (i + 1), ChatFormatting.WHITE),
				(l == null ? lore("Stores the current plan and paint") : lore("Stores the current plan and paint", "Replaces what is saved")), false, 1), (p, b) -> {
					GolemData d = GolemData.get(m.golem());
					d.storage.saveSlot(slot);
					GolemData.save(m.golem(), d);
					p.sendSystemMessage(Component.literal("Saved the layout into slot " + (slot + 1) + "."));
					refresh();
				}));
			if (l != null) {
				set(cells, 4, col, icon(item(Items.ENCHANTED_BOOK, name("Load slot " + (i + 1), ChatFormatting.WHITE),
					lore("Replaces the current plan and paint", "Chests that are not there any more", "are re-planned by the golem"), false, 1),
					(p, b) -> load(p, slot)));
				set(cells, 5, col, icon(item(Items.LAVA_BUCKET, name("Clear slot " + (i + 1), ChatFormatting.RED), lore("Forgets the saved layout"), false, 1), (p, b) -> {
					GolemData d = GolemData.get(m.golem());
					d.storage.clearSlot(slot);
					GolemData.save(m.golem(), d);
					refresh();
				}));
			}
		}
	}

	private void load(ServerPlayer p, int slot) {
		GolemData d = GolemData.get(m.golem());
		if (!d.storage.loadSlot(slot)) {
			p.sendSystemMessage(Component.literal("Slot " + (slot + 1) + " is empty."));
			refresh();
			return;
		}
		GolemData.save(m.golem(), d);
		int here = 0;
		for (Long key : d.storage.plan.keySet()) {
			BlockPos canon = StoragePlan.canonical(level(), m.golem(), BlockPos.of(key));
			if (canon == null) continue;
			here++;
		}
		// the plan view is cached for a few ticks; an unpaint of a chest that has no paint changes nothing but drops that cache
		for (Long key : d.storage.plan.keySet()) {
			if (!d.storage.painted.containsKey(key) && StoragePlan.unpaint(level(), m.golem(), BlockPos.of(key))) break;
		}
		p.sendSystemMessage(Component.literal("Loaded slot " + (slot + 1) + ": " + here + " of its " + chests(d.storage.plan.size())
			+ " are in the area" + (here < d.storage.plan.size() ? "; the rest is re-planned by the golem." : ".")));
		refresh();
	}
}

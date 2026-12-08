package com.coppergolemsrevamped.menu;

import com.coppergolemsrevamped.assign.AssignMode;
import com.coppergolemsrevamped.core.DisplayItems;
import com.coppergolemsrevamped.core.FilterMode;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.profession.Profession;
import com.coppergolemsrevamped.profession.Profession.AssignSpec;
import com.coppergolemsrevamped.profession.Profession.Kind;
import com.coppergolemsrevamped.profession.Profession.SlotGroup;
import com.coppergolemsrevamped.profession.ProfessionStatus;
import com.coppergolemsrevamped.profession.butcher.ButcherProfession;
import com.coppergolemsrevamped.profession.farmer.FarmerProfession;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.distributor.DistributorProfession;
import com.coppergolemsrevamped.profession.lumber.LumberProfession;
import com.coppergolemsrevamped.profession.Professions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Builds the 54 {@link Cell}s of a {@link GolemMenu} view: the tab bar plus the current tab, or the confirm screen.
 * Cell index = row * 9 + column. Everything profession-specific comes from the {@link Profession} declaration
 * (slot groups, labels, assigns), never from a profession id (decision D6); the Status texts come from
 * {@link ProfessionStatus}.
 */
final class GolemViews {
	private GolemViews() {}

	static Cell[] build(GolemMenu m) {
		Cell[] cells = new Cell[GolemMenu.TOP];
		Arrays.fill(cells, icon(GolemIcon.filler()));
		if (m.storage() != null) {
			m.storage().build(cells);
			return cells;
		}
		if (m.confirming()) {
			confirm(m, cells);
			return cells;
		}
		bar(m, cells);
		switch (m.tab()) {
			case STATUS -> status(m, cells);
			case TARGETS -> targets(m, cells);
			case RECIPE -> recipe(m, cells);
			case FILTER -> filter(m, cells);
			case INVENTORY -> inventory(m, cells);
			case SETTINGS -> settings(m, cells);
			case PROFESSION -> professions(m, cells);
		}
		return cells;
	}

	private static Cell.Icon icon(ItemStack stack) {
		return new Cell.Icon(stack, null);
	}

	private static Cell.Icon icon(ItemStack stack, Cell.Control c) {
		return new Cell.Icon(stack, c);
	}

	private static void set(Cell[] cells, int row, int col, Cell cell) {
		cells[row * GolemMenu.COLS + col] = cell;
	}

	private static List<Component> lore(String... lines) {
		List<Component> out = new ArrayList<>();
		for (String l : lines) out.add(GolemIcon.line(l));
		return out;
	}

	/** Columns for {@code n} icons in the Status row: centred, adjacent for 3 (simulator: [3,4,5] for 3, [3,5] for 2). */
	private static int[] statusColumns(int n) {
		return n == 3 ? new int[] {3, 4, 5} : targetColumns(n);
	}

	/** Columns for {@code n} targets: one column each, spread out (2 -> [3,5], 3 -> [2,4,6], 4 -> [1,3,5,7]). */
	private static int[] targetColumns(int n) {
		return switch (n) {
			case 1 -> new int[] {4};
			case 2 -> new int[] {3, 5};
			case 3 -> new int[] {2, 4, 6};
			case 4 -> new int[] {1, 3, 5, 7};
			default -> throw new IllegalArgumentException("columns: " + n);
		};
	}

	/** "Assign Tree" -> "Tree": the target's name for chat messages. */
	static String targetName(AssignSpec spec) {
		String l = spec.label().getString();
		return l.startsWith("Assign ") ? l.substring("Assign ".length()) : l;
	}

	// ---- tab bar (row 0) ----

	/**
	 * Row 0: the profession's tabs from column 0 going right (5 tabs fill 0..4, 6 with a Recipe tab 0..5), black panes
	 * up to Help, which stays at column 8 (user request: tabs left, only Help right-bound). There is no Back button:
	 * players close the menu with Esc like any chest.
	 */
	private static void bar(GolemMenu m, Cell[] cells) {
		// black panes mark the bar as another part of the UI than the orange tab content
		for (int c = 0; c < GolemMenu.COLS; c++) set(cells, 0, c, icon(GolemIcon.barFiller()));
		Profession prof = m.profession();
		List<Tab> tabs = Tab.forProfession(prof);
		int start = 0;
		for (int k = 0; k < tabs.size(); k++) {
			Tab t = tabs.get(k);
			boolean active = t == m.tab();
			List<Component> lore = lore(t.lore);
			ItemStack stack = t.plain != null
				? GolemIcon.plain(t.plain, Component.literal(t.label), lore, active)
				: (t.icon != null ? t.icon : GolemIcon.profession(prof == null ? "none" : prof.id().getPath()))
					.stack(Component.literal(t.label), lore, active);
			set(cells, 0, start + k, icon(stack, (p, b) -> m.showTab(t)));
		}
		set(cells, 0, 8, icon(GolemIcon.HELP.stack(Component.literal("Help"), lore("Explains this page in chat"), false),
			(p, b) -> m.sendHelp(p)));
	}

	// ---- Status ----

	private static void status(GolemMenu m, Cell[] cells) {
		Profession prof = m.profession();
		GolemData data = GolemData.get(m.golem());
		ServerLevel level = (ServerLevel) m.golem().level();
		String pname = prof == null ? "None" : prof.name().getString();
		String path = prof == null ? "none" : prof.id().getPath();
		set(cells, 2, 4, icon(GolemIcon.profession(path).stack(
			Component.literal(pname + " — " + ProfessionStatus.doing(level, m.golem(), data, prof)), List.of(), false)));

		List<ItemStack> row = new ArrayList<>();
		if (prof != null && prof.inventorySize() > 0) {
			int n = carried(prof, data);
			row.add(GolemIcon.plain(Items.BUNDLE, Component.literal("Carrying " + n + " item" + (n == 1 ? "" : "s")), List.of(), false));
			SlotGroup toolGroup = prof.group("tool");
			if (toolGroup != null) row.add(toolIcon(prof, data, prof.firstIndex(toolGroup)));
		}
		ItemStack hand = m.golem().getMainHandItem();
		if (!hand.isEmpty() && !DisplayItems.is(hand)) {
			row.add(GolemIcon.plain(hand.getItem(), Component.literal("Holding " + hand.getHoverName().getString()),
				lore("The golem carries this itself", "Read-only"), false));
		}
		if (data.xp > 0) {
			row.add(GolemIcon.plain(Items.EXPERIENCE_BOTTLE, Component.literal("Stored XP: " + data.xp),
				lore("Delivered as bottles of 7 XP"), false));
		}
		String team = level.getServer() != null && prof != null && com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession.ID.equals(prof.id())
			? com.coppergolemsrevamped.profession.chest_sorter.SorterTeam.info(level, m.golem()) : null;
		if (team != null) row.add(GolemIcon.plain(Items.LEAD, Component.literal(team), lore("Golems sorting this hall together", "The leader's plan is the hall's plan"), false));
		row.add(GolemIcon.plain(Items.COMPASS, Component.literal(ProfessionStatus.next(m.golem(), data, prof)), List.of(), false));
		int[] cols = statusColumns(row.size());
		for (int k = 0; k < row.size(); k++) set(cells, 3, cols[k], icon(row.get(k)));
	}

	/** Items in every group that is not a 1-stack tool group (the recipe memory is hidden and counts as no group). */
	private static int carried(Profession p, GolemData data) {
		int n = 0;
		int idx = 0;
		for (SlotGroup g : p.slots()) {
			for (int i = 0; i < g.count(); i++, idx++) {
				if (g.maxStack() > 1 && g.visible() && !g.recipe() && !g.onFilterTab() && idx < data.items.size()) n += data.items.get(idx).getCount();
			}
		}
		return n;
	}

	private static ItemStack toolIcon(Profession p, GolemData data, int idx) {
		ItemStack tool = idx < data.items.size() ? data.items.get(idx) : ItemStack.EMPTY;
		if (tool.isEmpty()) {
			return GolemIcon.ASSIGN_TOOLS.stack(Component.literal("No tool"), lore("Put one in the tool slot"), false);
		}
		List<Component> lore = tool.isDamageableItem()
			? lore("Durability " + (tool.getMaxDamage() - tool.getDamageValue()) + "/" + tool.getMaxDamage()) : List.of();
		return GolemIcon.plain(tool.getItem(), tool.getHoverName(), lore, false);
	}

	// ---- Targets ----

	private static void targets(GolemMenu m, Cell[] cells) {
		Profession prof = m.profession();
		List<AssignSpec> specs = prof == null ? List.of() : prof.assigns();
		if (specs.isEmpty()) {
			set(cells, 3, 4, icon(GolemIcon.plain(Items.BOOK, Component.literal("This profession needs no targets"), List.of(), false)));
			return;
		}
		GolemData data = GolemData.get(m.golem());
		int[] cols = targetColumns(Math.min(specs.size(), 4));
		for (int k = 0; k < Math.min(specs.size(), 4); k++) {
			AssignSpec spec = specs.get(k);
			int c = cols[k];
			if (m.supporter() && spec.kind() == Profession.Kind.AREA) continue; // a supporter's area comes from its leader: no buttons
			set(cells, 2, c, icon(assignIcon(spec, data), (p, b) -> {
				p.closeContainer();
				AssignMode.arm(p, m.golem(), spec.key());
			}));
			String name = targetName(spec);
			set(cells, 3, c, icon(GolemIcon.plain(Items.SPYGLASS, Component.literal("Show"), lore("Golem walks to " + name), false),
				(p, b) -> m.show(p, spec)));
			set(cells, 4, c, icon(GolemIcon.plain(Items.BARRIER, Component.literal("Clear"), lore("Unset " + name), false),
				(p, b) -> m.clear(p, spec)));
		}
	}

	private static ItemStack assignIcon(AssignSpec spec, GolemData data) {
		GolemIcon keyed = GolemIcon.byName("assign_" + spec.key());
		GolemIcon icon = keyed != null ? keyed : switch (spec.kind()) {
			case CHEST -> GolemIcon.ASSIGN_CHEST;
			case CRAFTING_TABLE -> GolemIcon.ASSIGN_CRAFTING_TABLE;
			case BLOCK -> GolemIcon.ASSIGN_BLOCK;
			case AREA -> GolemIcon.ASSIGN_AREA;
		};
		List<Component> lore = new ArrayList<>();
		lore.add(GolemIcon.line(switch (spec.kind()) {
			case CHEST -> "Click, then right-click a chest";
			case CRAFTING_TABLE -> "Click, then right-click a crafting table";
			case BLOCK -> "Click, then right-click a block";
			case AREA -> "Click, then right-click two opposite corners";
		}));
		if (spec.kind() == Kind.AREA) lore.add(GolemIcon.line("Max " + spec.maxSize() + "x" + spec.maxSize()));
		String current = currentValue(spec, data);
		lore.add(current == null ? GolemIcon.line("Not set") : GolemIcon.line("Current: " + current, ChatFormatting.WHITE));
		return icon.stack(spec.label(), lore, false);
	}

	/** "x, y, z" or "a to b (WxD)" for an area; null when not set. */
	private static @Nullable String currentValue(AssignSpec spec, GolemData data) {
		if (spec.kind() == Kind.AREA) {
			BlockPos a = data.assignments.get(spec.key() + "_a");
			BlockPos b = data.assignments.get(spec.key() + "_b");
			if (a == null || b == null) return null;
			int w = Math.abs(b.getX() - a.getX()) + 1;
			int d = Math.abs(b.getZ() - a.getZ()) + 1;
			return fmt(a) + " to " + fmt(b) + " (" + w + "x" + d + ")";
		}
		BlockPos p = data.assignments.get(spec.key());
		return p == null ? null : fmt(p);
	}

	private static String fmt(BlockPos p) {
		return p.getX() + ", " + p.getY() + ", " + p.getZ();
	}

	// ---- Inventory ----

	private static void inventory(GolemMenu m, Cell[] cells) {
		Profession prof = m.profession();
		boolean any = false;
		if (prof != null) {
			for (SlotGroup g : prof.slots()) {
				if (!g.visible() || g.recipe() || g.onFilterTab()) continue;
				any = true;
				int first = prof.firstIndex(g);
				for (int i = 0; i < g.count(); i++) {
					set(cells, g.row() + i / g.width(), g.col() + i % g.width(), new Cell.Store(m.golem(), m.items(), first + i, g));
				}
				Profession.Label l = g.label();
				if (l != null) set(cells, l.row(), l.col(), icon(label(l)));
			}
		}
		if (!any) set(cells, 3, 4, icon(GolemIcon.plain(Items.BOOK, Component.literal("No inventory"), List.of(), false)));
	}

	/** A group's label on the Inventory tab: icon, name and the declared lore (one line per {@code \n}). */
	private static ItemStack label(Profession.Label l) {
		return GolemIcon.label(l.icon(), l.name(), lore(l.lore().isEmpty() ? new String[0] : l.lore().split("\n")));
	}

	// ---- Recipe ----

	/**
	 * The Recipe tab: each recipe group's cells are real container slots ({@link Cell.Store}, max one item, the item is
	 * stored in the golem); a previewing group adds its arrow (lore: the outcome) and the ghost preview.
	 */
	private static void recipe(GolemMenu m, Cell[] cells) {
		Profession prof = m.profession();
		if (prof == null) return;
		GolemData data = GolemData.get(m.golem());
		ServerLevel level = (ServerLevel) m.golem().level();
		for (SlotGroup g : prof.slots()) {
			if (!g.visible()) continue;
			if (g.recipe()) {
				int first = prof.firstIndex(g);
				for (int i = 0; i < g.count(); i++) {
					set(cells, g.row() + i / g.width(), g.col() + i % g.width(), new Cell.Store(m.golem(), m.items(), first + i, g));
				}
				if (g.label() != null) set(cells, g.label().row(), g.label().col(), icon(label(g.label())));
			} else if (g.preview() != null) {
				ItemStack o = g.preview().outcome(level, data);
				if (g.label() != null) {
					Profession.Label l = g.label();
					List<Component> lore = lore(o.isEmpty() ? "No valid recipe"
						: o.getHoverName().getString() + (o.getCount() > 1 ? " x" + o.getCount() : ""));
					set(cells, l.row(), l.col(), icon(GolemIcon.label(l.icon(), l.name(), lore)));
				}
				set(cells, g.row(), g.col(), icon(o.isEmpty() ? ItemStack.EMPTY : GolemIcon.ghost(o, "preview",
					lore("Crafted by the golem", "Cannot be taken"))));
			}
		}
	}

	// ---- Filter ----

	/**
	 * The Filter tab: the filter group's cells are real container slots (one item each, same cells as the Inventory
	 * tab's carry); the group's label cell holds the mode button (Off, Whitelist, Blacklist).
	 */
	private static void filter(GolemMenu m, Cell[] cells) {
		Profession prof = m.profession();
		if (prof == null) return;
		GolemData data = GolemData.get(m.golem());
		for (SlotGroup g : prof.slots()) {
			if (!g.visible() || !g.onFilterTab()) continue;
			int first = prof.firstIndex(g);
			for (int i = 0; i < g.count(); i++) {
				set(cells, g.row() + i / g.width(), g.col() + i % g.width(), new Cell.Store(m.golem(), m.items(), first + i, g));
			}
			if (g.label() != null) set(cells, g.label().row(), g.label().col(), icon(modeIcon(data.filterMode), (p, b) -> m.cycleFilterMode()));
		}
	}

	private static ItemStack modeIcon(FilterMode mode) {
		return switch (mode) {
			case OFF -> GolemIcon.plain(Items.GLASS_PANE, Component.literal("Filter: Off"),
				lore("Moves everything", "The items below are ignored", "Click: Whitelist"), false);
			case WHITELIST -> GolemIcon.plain(Items.WOOL.white(), Component.literal("Filter: Whitelist"),
				lore("Moves only the items below", "Empty whitelist moves nothing", "Click: Blacklist"), true);
			case BLACKLIST -> GolemIcon.plain(Items.WOOL.black(), Component.literal("Filter: Blacklist"),
				lore("Moves everything except the items below", "Click: Off"), true);
		};
	}

	// ---- Settings ----

	private static void settings(GolemMenu m, Cell[] cells) {
		GolemData data = GolemData.get(m.golem());
		boolean on = data.following;
		set(cells, 2, 2, icon((on ? GolemIcon.FOLLOW_ON : GolemIcon.FOLLOW_OFF).stack(
			Component.literal("Follow: " + (on ? "on" : "off")),
			lore(on ? "Click to stop following you" : "Click to make the golem follow you"), on),
			(p, b) -> m.toggleFollow(p)));
		boolean frozen = data.frozen;
		set(cells, 2, 6, icon(GolemIcon.plain(Items.BLUE_ICE, Component.literal("Freeze: " + (frozen ? "on" : "off")),
			lore("Golem stops all work and stands still", "Use it to safely change its inventory"), frozen),
			(p, b) -> m.toggleFreeze()));
		boolean take = data.keepLayoutTake;
		set(cells, 2, 3, icon(GolemIcon.plain(Items.ITEM_FRAME, Component.literal("Keep layout (taking): " + (take ? "on" : "off")),
			lore("Leaves 1 item in every slot it takes from"), take),
			(p, b) -> m.toggleKeepLayoutTake()));
		boolean store = data.keepLayoutStore;
		set(cells, 2, 5, icon(GolemIcon.plain(Items.GLOW_ITEM_FRAME, Component.literal("Keep layout (storing): " + (store ? "on" : "off")),
			lore("Only tops up existing stacks; never uses empty slots"), store),
			(p, b) -> m.toggleKeepLayoutStore()));
		boolean lumber = LumberProfession.ID.equals(m.currentId());
		if (lumber) {
			boolean strip = data.stripLogs;
			set(cells, 4, 5, icon(GolemIcon.plain(strip ? Items.STRIPPED_OAK_LOG : Items.OAK_LOG,Component.literal("Strip logs: " + (strip ? "on" : "off")),
				lore("Strips each log with the axe before breaking it", "The carry then holds stripped logs"), strip),
				(p, b) -> m.toggleStripLogs()));
		}
		if (ChestSorterProfession.ID.equals(m.currentId())) {
			set(cells, 4, 5, icon(GolemIcon.plain(Items.SPONGE, Component.literal("Clear remembered items"),
				lore("Forgets which items it saw in each chest", "Only items in the chests now count again"), false),
				(p, b) -> m.clearSeenItems()));
			boolean remember = data.rememberItems;
			set(cells, 4, 2, icon(GolemIcon.plain(Items.NAME_TAG, Component.literal("Remember items: " + (remember ? "on" : "off")),
				lore("Remembers which items each chest held", "so an emptied chest stays a target"), remember),
				(p, b) -> m.toggleRememberItems()));
			boolean group = data.groupSimilar;
			set(cells, 4, 4, icon(GolemIcon.plain(Items.BARREL, Component.literal("Group similar items: " + (group ? "on" : "off")),
				lore("A chest with one item also takes similar ones", "e.g. any sapling, ingot, armor piece or tool"), group),
				(p, b) -> m.toggleGroupSimilar()));
			boolean auto = data.autoSort;
			set(cells, 4, 6, icon(GolemIcon.plain(Items.CHEST, Component.literal("Auto sort: " + (auto ? "on" : "off")),
				lore("An item no chest holds goes into an empty chest", "next to similar items, else far from the others"), auto),
				(p, b) -> m.toggleAutoSort()));
			set(cells, 3, 4, icon(GolemIcon.plain(Items.FILLED_MAP, Component.literal("Storage plan"),
				lore("See and change which chests hold which category", "Needs Auto sort"), false),
				(p, b) -> m.openStorage(p)));
			boolean sup = data.role == com.coppergolemsrevamped.core.SorterRole.SUPPORTER;
			set(cells, 3, 6, icon(GolemIcon.plain(Items.LEAD, Component.literal("Role: " + (sup ? "Supporter" : "Leader")),
				sup ? lore("Helps the leader that uses the same input chest", "Takes its area, settings and plan from it", "Click: Leader (keeps a copy)")
					: lore("Owns its own targets, settings and plan", "Click: Supporter, helps the leader using the same input chest"), sup),
				(p, b) -> m.toggleRole(p)));
			boolean stack = data.stackVertically;
			set(cells, 4, 3, icon(GolemIcon.plain(Items.LADDER, Component.literal("Stack vertically: " + (stack ? "on" : "off")),
				lore("Chests directly above or below each other count as one", "A full chest's neighbour above/below takes the overflow"), stack),
				(p, b) -> m.toggleStackVertically()));
		}
		if (m.supporter()) { // a supporter takes these from its leader: hidden (user request), the Role toggle stays
			for (int[] rc : new int[][] {{2, 3}, {2, 5}, {4, 3}, {4, 4}, {4, 2}, {4, 5}, {4, 6}}) set(cells, rc[0], rc[1], icon(GolemIcon.filler()));
		}
		if (DistributorProfession.ID.equals(m.currentId())) {
			boolean order = data.fillInOrder;
			set(cells, 4, 5, icon(order
				? GolemIcon.plain(Items.HOPPER, Component.literal("Distribution: Fill in order"),
					lore("Fills the inventory nearest the area's first corner, then the next", "Click: Split evenly"), true)
				: GolemIcon.plain(Items.DROPPER, Component.literal("Distribution: Split evenly"),
					lore("Gives every inventory an equal share", "Click: Fill in order"), false),
				(p, b) -> m.toggleFillInOrder()));
			boolean all = data.distributeAll;
			set(cells, 4, 4, icon(all
				? GolemIcon.plain(Items.COMPARATOR, Component.literal("Leftovers: Distribute everything"),
					lore("Hands out every item, the remainder to the inventories that got least", "Only for Split evenly (Fill in order takes everything)", "Click: Wait for an even split"), true)
				: GolemIcon.plain(Items.REPEATER, Component.literal("Leftovers: Wait for an even split"),
					lore("Takes a multiple of the inventory count only", "Only for Split evenly (Fill in order takes everything)", "Click: Distribute everything"), false),
				(p, b) -> m.toggleDistributeAll()));
		}
	}

	// ---- Profession and confirm ----

	private static void professions(GolemMenu m, Cell[] cells) {
		List<@Nullable Identifier> order = new ArrayList<>();
		order.add(null);
		for (Profession p : Professions.all()) order.add(p.id());
		for (int k = 0; k < order.size(); k++) {
			@Nullable Identifier id = order.get(k);
			// up to 9 per row, centred (rounded left); more than 9 wrap to the next row
			int inRow = Math.min(GolemMenu.COLS, order.size() - (k / GolemMenu.COLS) * GolemMenu.COLS);
			int col = (GolemMenu.COLS - inRow) / 2 + k % GolemMenu.COLS;
			int row = 3 + k / GolemMenu.COLS;
			boolean current = Objects.equals(id, m.currentId());
			List<Component> lore = new ArrayList<>();
			lore.add(current ? GolemIcon.line("Current profession", ChatFormatting.GREEN)
				: GolemIcon.line("Click to switch to " + nameOf(id)));
			set(cells, row, col, icon(iconOf(id).stack(Component.literal(nameOf(id)), lore, current), (p, b) -> m.choose(id, p)));
		}
	}

	private static String nameOf(@Nullable Identifier id) {
		Profession p = Professions.get(id);
		return p == null ? "None" : p.name().getString();
	}

	private static GolemIcon iconOf(@Nullable Identifier id) {
		return GolemIcon.profession(id == null ? "none" : id.getPath());
	}

	/** No tab bar: current profession, arrow, new profession, then Cancel (red apple) and Confirm (lime dye). */
	private static void confirm(GolemMenu m, Cell[] cells) {
		@Nullable Identifier cur = m.currentId();
		@Nullable Identifier nw = m.pending();
		String curName = nameOf(cur);
		String newName = nameOf(nw);
		set(cells, 2, 2, icon(iconOf(cur).stack(Component.literal(curName), lore("Current profession"), false)));
		set(cells, 2, 4, icon(GolemIcon.plain(Items.ARROW, Component.literal("Switch to " + newName), List.of(), false)));
		set(cells, 2, 6, icon(iconOf(nw).stack(Component.literal(newName), lore("New profession"), false)));
		set(cells, 4, 3, icon(GolemIcon.plain(Items.APPLE, GolemIcon.line("Cancel", ChatFormatting.RED), lore("Keep " + curName), false),
			(p, b) -> m.cancelConfirm()));
		set(cells, 4, 5, icon(GolemIcon.plain(Items.DYE.lime(), GolemIcon.line("Confirm", ChatFormatting.GREEN),
			lore("Switch to " + newName, "Items go to your inventory", "Targets are cleared"), false),
			(p, b) -> m.confirm(p)));
	}
}

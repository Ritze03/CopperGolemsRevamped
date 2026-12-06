package com.coppergolemsrevamped.menu;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.core.DisplayItems;
import com.coppergolemsrevamped.highlight.Highlight;
import com.coppergolemsrevamped.highlight.HighlightCommand;
import com.coppergolemsrevamped.highlight.Highlights;
import com.coppergolemsrevamped.menu.HallBrowser.Entry;
import com.coppergolemsrevamped.menu.HallBrowser.Found;
import com.coppergolemsrevamped.menu.HallBrowser.Sort;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * {@code /cg}: a read-only chest GUI listing what the nearest Auto-sort storage hall holds, with search, sort, paging, a
 * "highlight the chests" click and a Settings button that opens the settings dialog. Player-bound (not tied to a golem);
 * built from the same {@link Cell} / {@link CellMenu} machinery as the golem menu, so no item can be taken, moved or
 * placed. Row 0 is the bar, rows 1..5 hold 45 item cells. See superdoc/features/hall-browser.md.
 */
public class HallMenu extends CellMenu {
	/** Item cells per page (rows 1..5). */
	public static final int PAGE = 45;
	/** Ticks between live refreshes. */
	static final int REFRESH = 20;
	/** Highlight: gold, 10 s, through walls; a bit larger than the Show flash (0.01) so the two never z-fight. */
	static final int FLASH_COLOR = 0xFFFFD700, FLASH_TICKS = 200;
	static final double FLASH_INFLATE = 0.012;
	static final int LIST_LIMIT = 10;

	/** Opens the settings dialog; replaceable so tests can observe the click. */
	public static volatile Consumer<ServerPlayer> settingsOpener = HighlightCommand::openSettings;

	/** The player's browser state: survives closing the menu (until disconnect). */
	static final class State {
		String search = "";
		Sort sort = Sort.CATEGORY;
		int page;
	}

	private static final Map<UUID, State> STATES = new HashMap<>();
	/** The highlights of each player's last browser flash. */
	private static final Map<UUID, List<Highlight>> lastFlash = new HashMap<>();

	public static void init() {
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { STATES.remove(handler.getPlayer().getUUID()); lastFlash.remove(handler.getPlayer().getUUID()); });
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			STATES.clear();
			lastFlash.clear();
			HallBrowser.clearCache();
		});
	}

	static State state(ServerPlayer p) {
		return STATES.computeIfAbsent(p.getUUID(), k -> new State());
	}

	private final ServerPlayer viewer;
	private final State state;
	private @Nullable UUID hallId;
	private @Nullable Found found;
	private List<Entry> shown = List.of();
	private int age;

	public HallMenu(int id, Inventory inv, ServerPlayer viewer) {
		super(id, inv);
		this.viewer = viewer;
		this.state = state(viewer);
		rebuild();
	}

	// ---- opening ----

	/** Opens (or reopens) the browser with the player's stored search, sort and page. */
	public static void open(ServerPlayer player) {
		Found f = HallBrowser.resolve(player, null);
		player.openMenu(new SimpleMenuProvider((id, inv, pl) -> new HallMenu(id, inv, (ServerPlayer) pl), title(f)));
	}

	/** {@code /cg search <text>}: stores the search (blank clears it), goes to page 1 and reopens the browser. */
	public static void search(ServerPlayer player, String text) {
		setSearch(player, text);
		open(player);
	}

	/** The state part of {@link #search} (no menu is opened). */
	public static void setSearch(ServerPlayer player, String text) {
		State s = state(player);
		s.search = text.trim();
		if (s.search.length() > MAX_SEARCH) s.search = s.search.substring(0, MAX_SEARCH).trim();
		s.page = 0;
	}

	/** Longest search (the dialog's text input limit). */
	public static final int MAX_SEARCH = 50;

	/**
	 * The text of {@code /cg search} as typed in chat or sent by the dialog. The dialog's template has a leading ':' sentinel
	 * (an empty input would leave no argument), and the client escapes {@code " ' \} in an input value with a backslash, so
	 * on that path the ':' is stripped and the escapes undone; chat text is used as typed.
	 */
	public static String decodeSearch(String raw) {
		if (!raw.startsWith(":")) return raw;
		return raw.substring(1).replaceAll("\\\\([\"'\\\\])", "$1");
	}

	private static Component title(@Nullable Found f) {
		if (f == null) return Component.literal("Storage hall");
		return Component.literal("Storage hall - " + f.listing().entries().size() + " item types");
	}

	// ---- state ----

	@Nullable Found found() {
		return found;
	}

	public List<Entry> shown() {
		return shown;
	}

	int page() {
		return state.page;
	}

	int pages() {
		return Math.max(1, (shown.size() + PAGE - 1) / PAGE);
	}

	public String search() {
		return state.search;
	}

	Sort sort() {
		return state.sort;
	}

	/** Re-resolves the hall (the player may have moved), re-reads the listing and repaints all cells. */
	void rebuild() {
		found = HallBrowser.resolve(viewer, hallId);
		hallId = found == null ? null : found.hall().golem();
		shown = found == null ? List.of() : HallBrowser.sorted(found.listing(), state.search, state.sort);
		state.page = Math.max(0, Math.min(state.page, pages() - 1));
		Cell[] c = new Cell[TOP];
		for (int i = 0; i < TOP; i++) c[i] = new Cell.Icon(i < COLS ? GolemIcon.barFiller() : ItemStack.EMPTY, null);
		c[0] = new Cell.Icon(searchIcon(), (p, button) -> {
			if (button == 1) {
				state.search = "";
				state.page = 0;
				rebuild();
			} else {
				Dialog d = searchDialog(state.search);
				if (d != null) p.openDialog(Holder.direct(d));
			}
		});
		c[1] = new Cell.Icon(GolemIcon.HALL_SORT.stack(GolemIcon.line("Sort: " + state.sort.label, ChatFormatting.YELLOW), List.of(
			GolemIcon.line("Category, count or A-Z"), GolemIcon.line("Click: next    Right-click: previous", ChatFormatting.DARK_GRAY)), false), (p, button) -> {
			state.sort = button == 1 ? state.sort.previous() : state.sort.next();
			state.page = 0;
			rebuild();
		});
		if (found != null) c[2] = new Cell.Icon(hallIcon(found), null);
		int page = state.page, pages = pages();
		c[3] = new Cell.Icon(GolemIcon.HALL_PREV.stack(GolemIcon.line("Previous page", page > 0 ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY), List.of(), false), (p, b) -> turn(-1));
		c[4] = new Cell.Icon(GolemIcon.HALL_PAGE.stack(GolemIcon.line("Page " + (page + 1) + "/" + pages, ChatFormatting.WHITE), List.of(
			GolemIcon.line(shown.size() + " item types" + (state.search.isEmpty() ? "" : " match"))), false), null);
		c[5] = new Cell.Icon(GolemIcon.HALL_NEXT.stack(GolemIcon.line("Next page", page < pages - 1 ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY), List.of(), false), (p, b) -> turn(1));
		c[8] = new Cell.Icon(GolemIcon.SETTINGS.stack(GolemIcon.line("Settings", ChatFormatting.YELLOW), List.of(
			GolemIcon.line("Highlight settings for every hall"), GolemIcon.line("Click: open")), false), (p, b) -> settingsOpener.accept(p));
		if (found == null) {
			c[2 * COLS + 4] = new Cell.Icon(GolemIcon.HALL_NONE.stack(GolemIcon.line("No storage hall nearby", ChatFormatting.RED),
				List.of(GolemIcon.line("Within " + (int) HallBrowser.RANGE + " blocks of a Chest Sorter with Auto sort.")), false), null);
		} else if (shown.isEmpty()) {
			boolean searching = !state.search.isEmpty();
			c[2 * COLS + 4] = new Cell.Icon(GolemIcon.HALL_EMPTY.stack(GolemIcon.line(searching ? "No item matches" : "The hall is empty", ChatFormatting.GRAY),
				searching ? List.of(GolemIcon.line("Search: " + state.search), GolemIcon.line("Right-click the search to clear it")) : List.of(), false), null);
		} else {
			for (int i = 0; i < PAGE; i++) {
				int idx = page * PAGE + i;
				if (idx >= shown.size()) break;
				Entry e = shown.get(idx);
				c[COLS + i] = new Cell.Icon(itemIcon(e, found), (Cell.InputControl) (p, button, input) -> highlight(p, e, input == ContainerInput.QUICK_MOVE));
			}
		}
		cells = c;
	}

	private void turn(int d) {
		int n = Math.max(0, Math.min(state.page + d, pages() - 1));
		if (n == state.page) return;
		state.page = n;
		rebuild();
	}

	// ---- cells ----

	private ItemStack searchIcon() {
		boolean on = !state.search.isEmpty();
		return GolemIcon.HALL_SEARCH.stack(GolemIcon.line(on ? "Search: " + state.search : "Search", ChatFormatting.YELLOW), List.of(
			GolemIcon.line("Click: type a search"), GolemIcon.line("Right-click: clear")), on);
	}

	private ItemStack hallIcon(Found f) {
		HallBrowser.Listing l = f.listing();
		long items = 0;
		for (Entry e : l.entries()) items += e.total;
		List<Component> lore = new ArrayList<>();
		if (viewer.level() instanceof ServerLevel level && level.getEntity(f.hall().golem()) instanceof net.minecraft.world.entity.animal.golem.CopperGolem g && g.hasCustomName()) {
			lore.add(GolemIcon.line("Golem: " + g.getCustomName().getString(), ChatFormatting.WHITE));
		}
		BlockPos in = f.hall().input();
		if (in != null) lore.add(GolemIcon.line("Input chest: " + in.getX() + " " + in.getY() + " " + in.getZ()));
		lore.add(GolemIcon.line(l.entries().size() + " item types, " + items + " items"));
		lore.add(GolemIcon.line(l.chests().size() + " containers, including the input chest"));
		lore.add(GolemIcon.line((int) f.distance() + " blocks away"));
		return GolemIcon.INVENTORY.stack(GolemIcon.line("Storage hall", ChatFormatting.GOLD), lore, false);
	}

	/**
	 * The item cell: a display copy of the item (components kept, so the tooltip shows its own name and enchantments) with
	 * min(total, 99) shown as the stack count and our lore lines appended.
	 */
	static ItemStack itemIcon(Entry e, Found f) {
		ItemStack s = e.proto.copy();
		boolean stackable = !s.has(DataComponents.MAX_DAMAGE);
		int count = (int) Math.max(1, Math.min(e.total, stackable ? 99 : s.getMaxStackSize()));
		if (count > s.getMaxStackSize()) s.set(DataComponents.MAX_STACK_SIZE, 99);
		s.setCount(count);
		List<Component> lore = new ArrayList<>(s.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines());
		while (lore.size() > ItemLore.MAX_LINES - 4) lore.remove(lore.size() - 1); // ItemLore throws above MAX_LINES
		lore.add(GolemIcon.line("Total: " + e.total + " (" + e.stacks + (e.stacks == 1 ? " stack)" : " stacks)"), ChatFormatting.WHITE));
		lore.add(GolemIcon.line("In " + e.perChest.size() + (e.perChest.size() == 1 ? " chest" : " chests")));
		lore.add(GolemIcon.line("Click: highlight the chests", ChatFormatting.YELLOW));
		lore.add(GolemIcon.line("Shift-click: highlight and list positions in chat", ChatFormatting.YELLOW));
		s.set(DataComponents.LORE, new ItemLore(lore));
		return DisplayItems.mark(s);
	}

	// ---- actions ----

	/** Flashes the chests holding {@code e} (both halves of doubles); with {@code list} also names up to 10 positions in chat. */
	void highlight(ServerPlayer p, Entry e, boolean list) {
		if (found == null) return;
		HallBrowser.Listing l = found.listing();
		List<Highlight> hs = new ArrayList<>();
		for (BlockPos pos : HallBrowser.positions(l, e)) hs.add(Highlight.block(pos, FLASH_COLOR, true, FLASH_INFLATE));
		for (int i : e.perChest.keySet()) { // the item's name above each chest (centred over both halves of a double)
			HallBrowser.Chest c = l.chests().get(i);
			double x = c.pos().getX() + 0.5, z = c.pos().getZ() + 0.5;
			if (c.other() != null) {
				x = (x + c.other().getX() + 0.5) / 2;
				z = (z + c.other().getZ() + 0.5) / 2;
			}
			hs.add(Highlight.text(new net.minecraft.world.phys.Vec3(x, c.pos().getY() + 1.5, z), e.name(), FLASH_COLOR));
		}
		Highlights.unflash(p, lastFlash.getOrDefault(p.getUUID(), List.of())); // the previous browser flash goes, other flashes stay
		lastFlash.put(p.getUUID(), hs);
		Highlights.flash(p, hs, FLASH_TICKS);
		int k = e.perChest.size();
		p.sendSystemMessage(Component.literal("Highlighted " + k + (k == 1 ? " chest" : " chests") + " with " + e.name() + "."));
		if (!list) return;
		int n = 0;
		for (Map.Entry<Integer, Integer> en : e.perChest.entrySet()) {
			if (n++ == LIST_LIMIT) {
				p.sendSystemMessage(Component.literal("... and " + (k - LIST_LIMIT) + " more."));
				break;
			}
			BlockPos pos = l.chests().get(en.getKey()).pos();
			p.sendSystemMessage(Component.literal("  " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + ": " + en.getValue()));
		}
	}

	/** The search dialog: a text input whose Submit runs {@code /cg search <text>}, which reopens the browser. */
	public static @Nullable Dialog searchDialog(String current) {
		JsonObject root = new JsonObject();
		root.addProperty("type", "minecraft:multi_action");
		root.addProperty("title", "Search the storage hall");
		root.addProperty("pause", false);
		JsonArray inputs = new JsonArray();
		JsonObject q = new JsonObject();
		q.addProperty("type", "minecraft:text");
		q.addProperty("key", "query");
		q.addProperty("label", "Item name (empty shows everything)");
		q.addProperty("initial", current.length() > MAX_SEARCH ? current.substring(0, MAX_SEARCH) : current);
		q.addProperty("max_length", MAX_SEARCH);
		inputs.add(q);
		root.add("inputs", inputs);
		JsonObject submit = new JsonObject();
		submit.addProperty("label", "Search");
		JsonObject action = new JsonObject();
		action.addProperty("type", "minecraft:dynamic/run_command");
		action.addProperty("template", "coppergolem search :$(query)");
		submit.add("action", action);
		JsonArray actions = new JsonArray();
		actions.add(submit);
		root.add("actions", actions);
		JsonObject cancel = new JsonObject();
		cancel.addProperty("label", "Cancel");
		root.add("exit_action", cancel);
		return Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, (JsonElement) root)
			.resultOrPartial(err -> CopperGolemsRevamped.LOGGER.error("Search dialog: {}", err)).orElse(null);
	}

	// ---- menu plumbing: read-only ----

	@Override
	public void broadcastChanges() {
		if (++age % REFRESH == 0) rebuild();
		super.broadcastChanges();
	}

	/** Nothing is ever moved by shift-click, from the hall or from the player's inventory. */
	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		return ItemStack.EMPTY;
	}

	/** Double-click collect never takes from the hall cells. */
	@Override
	public boolean canTakeItemForPickAll(ItemStack carried, Slot target) {
		return !(target instanceof ViewSlot) && super.canTakeItemForPickAll(carried, target);
	}

	@Override
	public boolean stillValid(Player player) {
		return true;
	}
}

package com.coppergolemsrevamped.highlight;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;
import com.coppergolemsrevamped.menu.HallMenu;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.serialization.JsonOps;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /coppergolem} (alias {@code /cg}): opens the storage hall browser ({@code settings}: the settings dialog, {@code search <text>}: the browser filtered); {@code /coppergolem set ...} changes the
 * settings (the dialog's Save button runs it). Open to everyone. See superdoc/features/highlights.md.
 */
public final class HighlightCommand {
	private HighlightCommand() {}

	public static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, context, env) -> register(dispatcher));
	}

	static void register(CommandDispatcher<CommandSourceStack> d) {
		LiteralCommandNode<CommandSourceStack> node = d.register(Commands.literal("coppergolem")
			.executes(c -> openBrowser(c.getSource().getPlayerOrException()))
			.then(Commands.literal("settings").executes(c -> openSettings(c.getSource().getPlayerOrException())))
			.then(Commands.literal("search")
				.executes(c -> search(c.getSource().getPlayerOrException(), ""))
				.then(Commands.argument("text", StringArgumentType.greedyString())
					.executes(c -> search(c.getSource().getPlayerOrException(), HallMenu.decodeSearch(StringArgumentType.getString(c, "text"))))))
			.then(Commands.literal("set")
				.then(single("show", HighlightCommand::setShow))
				.then(single("range", HighlightCommand::setRange))
				.then(single("walls", HighlightCommand::setWalls))
				.then(single("debug", HighlightCommand::setDebug))
				.then(single("category", HighlightCommand::setCategory))
				.then(single("labels", HighlightCommand::setLabels))
				.then(single("hideempty", HighlightCommand::setHideEmpty))
				.then(Commands.literal("all")
					.then(arg("show_value").then(Commands.literal("range")
						.then(arg("range_value").then(Commands.literal("walls")
							.then(arg("walls_value").then(Commands.literal("debug")
								.then(arg("debug_value").executes(c -> setAll(c, false))
								.then(Commands.literal("category").then(arg("category_value").executes(c -> setAll(c, true))
									.then(Commands.literal("labels").then(arg("labels_value").executes(c -> setAll(c, true))
										.then(Commands.literal("hideempty").then(arg("hideempty_value").executes(c -> setAll(c, true))))))))))))))))));
		d.register(Commands.literal("cg").executes(c -> openBrowser(c.getSource().getPlayerOrException())).redirect(node));
	}

	private interface Setter {
		String apply(HighlightSettings s, String value, ServerPlayer p) throws IllegalArgumentException;
	}

	private static RequiredArgumentBuilder<CommandSourceStack, String> arg(String name) {
		return Commands.argument(name, StringArgumentType.word());
	}

	/** {@code set <key> <value>}: one setting. */
	private static LiteralArgumentBuilder<CommandSourceStack> single(String key, Setter setter) {
		return Commands.literal(key).then(arg("value").executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			try {
				HighlightSettings cur = HighlightSettings.get(p);
				String msg = setter.apply(cur, StringArgumentType.getString(c, "value"), p);
				p.sendSystemMessage(Component.literal(msg));
				return 1;
			} catch (IllegalArgumentException e) {
				p.sendSystemMessage(Component.literal(e.getMessage()));
				return 0;
			}
		}));
	}

	private static String setShow(HighlightSettings s, String v, ServerPlayer p) {
		Show show = Show.byId(v);
		if (show == null) throw new IllegalArgumentException("Show must be off, categories or status.");
		HighlightSettings.set(p, s.with(show, s.range(), s.throughWalls(), s.debug()));
		return "Highlights: " + show.label + ".";
	}

	private static String setRange(HighlightSettings s, String v, ServerPlayer p) {
		HighlightSettings n = s.with(s.show(), parseRange(v), s.throughWalls(), s.debug());
		HighlightSettings.set(p, n);
		return "Highlight range: " + n.range() + " blocks.";
	}

	private static String setWalls(HighlightSettings s, String v, ServerPlayer p) {
		boolean b = parseBool(v);
		HighlightSettings.set(p, s.with(s.show(), s.range(), b, s.debug()));
		return "Through walls: " + (b ? "on" : "off") + ".";
	}

	private static String setCategory(HighlightSettings s, String v, ServerPlayer p) {
		int cat = parseCategory(v);
		HighlightSettings.set(p, s.withCategory(cat));
		return "Category: " + categoryLabel(cat) + ".";
	}

	private static String setLabels(HighlightSettings s, String v, ServerPlayer p) {
		boolean b = parseBool(v);
		HighlightSettings.set(p, s.withLabels(b));
		return "Labels: " + (b ? "on" : "off") + ".";
	}

	private static String setHideEmpty(HighlightSettings s, String v, ServerPlayer p) {
		boolean b = parseBool(v);
		HighlightSettings.set(p, s.withHideEmpty(b));
		return "Hide empty chests: " + (b ? "on" : "off") + ".";
	}

	private static String categoryLabel(int cat) {
		return cat < 0 || cat >= StorageCategories.ALL.size() ? "All" : StorageCategories.catName(cat);
	}

	/** "all" (or any negative number) is -1; otherwise an index into the 13 categories. Lenient: an old template without it keeps the setting. */
	static int parseCategory(String v) {
		if (v.equalsIgnoreCase("all")) return -1;
		try {
			int i = Integer.parseInt(v);
			if (i < 0) return -1;
			if (i < StorageCategories.ALL.size()) return i;
		} catch (NumberFormatException e) {
			// fall through
		}
		throw new IllegalArgumentException("Category must be all or a number from 0 to " + (StorageCategories.ALL.size() - 1) + ".");
	}

	private static String setDebug(HighlightSettings s, String v, ServerPlayer p) {
		boolean b = parseBool(v);
		HighlightSettings.set(p, s.with(s.show(), s.range(), s.throughWalls(), b));
		return "Debug mode: " + (b ? "on" : "off") + ".";
	}

	private static int setAll(CommandContext<CommandSourceStack> c, boolean withCategory) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		ServerPlayer p = c.getSource().getPlayerOrException();
		try {
			Show show = Show.byId(StringArgumentType.getString(c, "show_value"));
			if (show == null) throw new IllegalArgumentException("Show must be off, categories or status.");
			HighlightSettings cur = HighlightSettings.get(p);
			// an old template without the category keeps the stored one
			int cat = withCategory ? parseCategory(StringArgumentType.getString(c, "category_value")) : cur.category();
			HighlightSettings n = cur.with(show, parseRange(StringArgumentType.getString(c, "range_value")),
				parseBool(StringArgumentType.getString(c, "walls_value")), parseBool(StringArgumentType.getString(c, "debug_value"))).withCategory(cat)
				.withLabels(optionalBool(c, "labels_value", cur.labels()))
				.withHideEmpty(optionalBool(c, "hideempty_value", cur.hideEmpty())); // an old template without labels keeps the stored one
			HighlightSettings.set(p, n);
			p.sendSystemMessage(Component.literal("Saved: " + describe(n)));
			return 1;
		} catch (IllegalArgumentException e) {
			p.sendSystemMessage(Component.literal(e.getMessage()));
			return 0;
		}
	}

	private static boolean optionalBool(CommandContext<CommandSourceStack> c, String name, boolean fallback) {
		try {
			return parseBool(StringArgumentType.getString(c, name));
		} catch (IllegalArgumentException e) {
			if (e.getMessage() != null && e.getMessage().startsWith("No such argument")) return fallback;
			throw e;
		}
	}

	public static String describe(HighlightSettings n) {
		return "show " + n.show().label.toLowerCase() + ", category " + categoryLabel(n.category()).toLowerCase() + ", range " + n.range() + ", through walls " + (n.throughWalls() ? "on" : "off")
			+ ", debug " + (n.debug() ? "on" : "off") + ", labels " + (n.labels() ? "on" : "off") + ", hide empty chests " + (n.hideEmpty() ? "on" : "off") + ".";
	}

	/** The dialog sends the slider as a number ("8" or "8.0"); a hand-typed value is clamped and snapped like it. */
	static int parseRange(String v) {
		try {
			return HighlightSettings.snap(Double.parseDouble(v));
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Range must be a number from 4 to 32.");
		}
	}

	static boolean parseBool(String v) {
		if (v.equals("true") || v.equals("on")) return true;
		if (v.equals("false") || v.equals("off")) return false;
		throw new IllegalArgumentException("Expected true or false.");
	}

	// ---- dialog ----

	private static int openBrowser(ServerPlayer player) {
		HallMenu.open(player);
		return 1;
	}

	private static int search(ServerPlayer player, String text) {
		HallMenu.search(player, text);
		return 1;
	}

	/** {@code /cg settings} and the browser's Settings button: the settings dialog. */
	public static int openSettings(ServerPlayer player) {
		Dialog d = dialog(HighlightSettings.get(player));
		if (d == null) {
			player.sendSystemMessage(Component.literal("Could not open the dialog; use /coppergolem set ..."));
			return 0;
		}
		player.openDialog(Holder.direct(d));
		return 1;
	}

	/**
	 * The settings dialog, built from vanilla dialog JSON. Save runs {@code coppergolem set all ...} through
	 * {@code dynamic/run_command}: a command without signed arguments is sent as it is, with no confirmation screen.
	 */
	public static Dialog dialog(HighlightSettings s) {
		JsonObject root = dialogJson(s);
		return Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, (JsonElement) root)
			.resultOrPartial(e -> CopperGolemsRevamped.LOGGER.error("Highlight dialog: {}", e)).orElse(null);
	}

	/** The dialog as JSON (public for tests: the input order). */
	public static JsonObject dialogJson(HighlightSettings s) {
		JsonObject root = new JsonObject();
		root.addProperty("type", "minecraft:multi_action");
		root.addProperty("title", "Copper Golems");
		root.addProperty("pause", false);
		JsonObject body = new JsonObject();
		body.addProperty("type", "minecraft:plain_message");
		body.addProperty("contents", "Your highlight settings for every storage hall. Only you see them.");
		root.add("body", body);
		JsonArray inputs = new JsonArray();
		JsonObject show = input("single_option", "show", "Show");
		JsonArray options = new JsonArray();
		for (Show m : new Show[] {Show.CATEGORIES, Show.STATUS, Show.OFF}) {
			JsonObject o = new JsonObject();
			o.addProperty("id", m.getSerializedName());
			o.addProperty("display", m.label);
			o.addProperty("initial", m == s.show());
			options.add(o);
		}
		show.add("options", options);
		inputs.add(show);
		JsonObject cat = input("single_option", "category", "Category");
		JsonArray catOptions = new JsonArray();
		for (int r = -1; r < StorageCategories.ALL.size(); r++) {
			int i = r < 0 ? -1 : StorageCategories.ORDER[r]; // dialog lists importance order; the ids stay the saved category index
			JsonObject o = new JsonObject();
			o.addProperty("id", i < 0 ? "all" : String.valueOf(i));
			o.addProperty("display", categoryLabel(i));
			o.addProperty("initial", i == s.category());
			catOptions.add(o);
		}
		cat.add("options", catOptions);
		inputs.add(cat);
		JsonObject range = input("number_range", "range", "Range (distance to a storage area)");
		range.addProperty("start", HighlightSettings.MIN_RANGE);
		range.addProperty("end", HighlightSettings.MAX_RANGE);
		range.addProperty("step", HighlightSettings.STEP);
		range.addProperty("initial", s.range());
		inputs.add(range);
		JsonObject walls = input("boolean", "walls", "Through walls");
		walls.addProperty("initial", s.throughWalls());
		inputs.add(walls);
		JsonObject labels = input("boolean", "labels", "Labels");
		labels.addProperty("initial", s.labels());
		inputs.add(labels);
		JsonObject hideEmpty = input("boolean", "hide_empty", "Hide empty chests");
		hideEmpty.addProperty("initial", s.hideEmpty());
		inputs.add(hideEmpty);
		JsonObject debug = input("boolean", "debug", "Debug mode");
		debug.addProperty("initial", s.debug());
		inputs.add(debug);
		root.add("inputs", inputs);
		JsonObject save = new JsonObject();
		save.addProperty("label", "Save");
		JsonObject action = new JsonObject();
		action.addProperty("type", "minecraft:dynamic/run_command");
		action.addProperty("template", "coppergolem set all $(show) range $(range) walls $(walls) debug $(debug) category $(category) labels $(labels) hideempty $(hide_empty)");
		save.add("action", action);
		JsonArray actions = new JsonArray();
		actions.add(save);
		root.add("actions", actions);
		JsonObject cancel = new JsonObject();
		cancel.addProperty("label", "Cancel");
		root.add("exit_action", cancel);
		return root;
	}

	private static JsonObject input(String type, String key, String label) {
		JsonObject o = new JsonObject();
		o.addProperty("type", "minecraft:" + type);
		o.addProperty("key", key);
		o.addProperty("label", label);
		return o;
	}
}

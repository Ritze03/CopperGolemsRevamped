package com.coppergolemsrevamped.core;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Chest Sorter's storage plan, one nested object on {@link GolemData} (key {@code storage_plan}, see
 * superdoc/features/storage-plan.md): which chest is which category and sub-category, the chests a player painted, the
 * settings and three saved layout slots. Pure data plus save/load helpers: the planning lives in
 * {@code profession/chest_sorter/StoragePlan}. Positions are {@code BlockPos.asLong}, a plan entry is
 * {@code cat << 8 | sub} ({@link #code}). Every codec field is lenient: an old save has no plan.
 * Why nested: the main record codec of {@link GolemData} is at its 16-field limit.
 */
public final class StoragePlanData {
	/** Saved layout slots. */
	public static final int SLOTS = 3;
	/** Painted categories count and size multipliers: one per category of {@code StorageCategories.ALL} (13). */
	public static final int CATEGORIES = 13;
	/** The values a category size multiplier may take (a menu picks one). */
	public static final float[] MULTIPLIERS = {0.5f, 1f, 2f, 4f};
	/** The values the spare fraction may take. */
	public static final float[] SPARES = {0f, 0.1f, 0.2f};

	/** Chest fill order inside a block. */
	public enum FillOrder {
		ROWS("rows"), COLUMNS("columns");

		public final String id;

		FillOrder(String id) {
			this.id = id;
		}

		public static FillOrder parse(String id) {
			for (FillOrder f : values()) if (f.id.equals(id)) return f;
			return ROWS;
		}
	}

	public static int code(int cat, int sub) {
		return cat << 8 | sub;
	}

	public static int catOf(int code) {
		return code >> 8;
	}

	public static int subOf(int code) {
		return code & 0xFF;
	}

	/** A saved layout: the plan entries and painted chests of one slot. */
	public static final class Layout {
		public final Map<Long, Integer> plan = new LinkedHashMap<>();
		public final Map<Long, Integer> painted = new LinkedHashMap<>();

		Layout copy() {
			Layout l = new Layout();
			l.plan.putAll(plan);
			l.painted.putAll(painted);
			return l;
		}
	}

	/** Planned chests in plan order (block order, then fill order): position to entry code. Empty = no plan. */
	public Map<Long, Integer> plan = new LinkedHashMap<>();
	/** Painted chests: position to category (never a sub-category: the golem assigns those). */
	public Map<Long, Integer> painted = new LinkedHashMap<>();
	public FillOrder fillOrder = FillOrder.ROWS;
	/** Fraction of the chests kept free (0, 0.1 or 0.2). */
	public float spare = 0.1f;
	/** Even sorting: a category ends on a full row (column). Default on. */
	public boolean even = true;
	/** Category size multiplier per category (0.5, 1, 2 or 4). */
	public float[] multipliers = defaultMultipliers();
	/** Three layout slots; null = empty. */
	public Layout[] slots = new Layout[SLOTS];

	private static float[] defaultMultipliers() {
		float[] m = new float[CATEGORIES];
		Arrays.fill(m, 1f);
		return m;
	}

	public boolean hasPlan() {
		return !plan.isEmpty();
	}

	public float multiplier(int cat) {
		return cat >= 0 && cat < multipliers.length ? multipliers[cat] : 1f;
	}

	public void setMultiplier(int cat, float m) {
		if (cat >= 0 && cat < CATEGORIES) multipliers[cat] = m;
	}

	/** Copies the current plan and painted chests into slot {@code i} (0..2). */
	public void saveSlot(int i) {
		Layout l = new Layout();
		l.plan.putAll(plan);
		l.painted.putAll(painted);
		slots[i] = l;
	}

	/** Replaces the current plan and painted chests by slot {@code i}; false when the slot is empty. */
	public boolean loadSlot(int i) {
		Layout l = slots[i];
		if (l == null) return false;
		plan = new LinkedHashMap<>(l.plan);
		painted = new LinkedHashMap<>(l.painted);
		return true;
	}

	public boolean slotUsed(int i) {
		return slots[i] != null;
	}

	public void clearSlot(int i) {
		slots[i] = null;
	}

	/** Forgets the plan and the painted chests (settings and slots stay). */
	public void clearPlan() {
		plan.clear();
		painted.clear();
	}

	// -- codec ------------------------------------------------------------------------------------------------------

	private record Entry(long pos, int value) {}

	private static final Codec<Entry> ENTRY = RecordCodecBuilder.create(i -> i.group(
		Codec.LONG.fieldOf("p").forGetter(Entry::pos),
		Codec.INT.fieldOf("v").forGetter(Entry::value)
	).apply(i, Entry::new));

	private static final Codec<Map<Long, Integer>> ENTRIES = LenientCodecs.tolerant(ENTRY.listOf().xmap(l -> {
		Map<Long, Integer> m = new LinkedHashMap<>();
		for (Entry e : l) m.put(e.pos(), e.value());
		return m;
	}, m -> {
		List<Entry> l = new ArrayList<>();
		m.forEach((k, v) -> l.add(new Entry(k, v)));
		return l;
	}), new LinkedHashMap<>(), "storage plan entries");

	private static final Codec<Layout> LAYOUT = RecordCodecBuilder.create(i -> i.group(
		ENTRIES.lenientOptionalFieldOf("plan", Map.of()).forGetter(l -> l.plan),
		ENTRIES.lenientOptionalFieldOf("painted", Map.of()).forGetter(l -> l.painted)
	).apply(i, (p, q) -> {
		Layout l = new Layout();
		l.plan.putAll(p);
		l.painted.putAll(q);
		return l;
	}));

	/** Slots as a list of exactly {@link #SLOTS} layouts; an empty slot is written as an empty layout with {@code used=false}. */
	private record SlotEntry(boolean used, Layout layout) {}

	private static final Codec<SlotEntry> SLOT = RecordCodecBuilder.create(i -> i.group(
		Codec.BOOL.lenientOptionalFieldOf("used", false).forGetter(SlotEntry::used),
		LAYOUT.lenientOptionalFieldOf("layout", new Layout()).forGetter(SlotEntry::layout)
	).apply(i, SlotEntry::new));

	public static final Codec<StoragePlanData> CODEC = RecordCodecBuilder.create(i -> i.group(
		ENTRIES.lenientOptionalFieldOf("plan", Map.of()).forGetter(d -> d.plan),
		ENTRIES.lenientOptionalFieldOf("painted", Map.of()).forGetter(d -> d.painted),
		Codec.STRING.lenientOptionalFieldOf("fill_order", FillOrder.ROWS.id).forGetter(d -> d.fillOrder.id),
		Codec.FLOAT.lenientOptionalFieldOf("spare", 0.1f).forGetter(d -> d.spare),
		Codec.BOOL.lenientOptionalFieldOf("even", true).forGetter(d -> d.even),
		Codec.FLOAT.listOf().lenientOptionalFieldOf("multipliers", List.of()).forGetter(d -> {
			List<Float> l = new ArrayList<>();
			for (float f : d.multipliers) l.add(f);
			return l;
		}),
		SLOT.listOf().lenientOptionalFieldOf("slots", List.of()).forGetter(d -> {
			List<SlotEntry> l = new ArrayList<>();
			for (Layout s : d.slots) l.add(new SlotEntry(s != null, s == null ? new Layout() : s));
			return l;
		})
	).apply(i, (p, q, fo, sp, ev, mu, sl) -> {
		StoragePlanData d = new StoragePlanData();
		d.plan.putAll(p);
		d.painted.putAll(q);
		d.fillOrder = FillOrder.parse(fo);
		d.spare = sp >= 0f && sp <= 0.5f ? sp : 0.1f;
		d.even = ev;
		for (int k = 0; k < CATEGORIES && k < mu.size(); k++) if (mu.get(k) > 0f) d.multipliers[k] = mu.get(k);
		for (int k = 0; k < SLOTS && k < sl.size(); k++) if (sl.get(k).used()) d.slots[k] = sl.get(k).layout().copy();
		return d;
	}));
}

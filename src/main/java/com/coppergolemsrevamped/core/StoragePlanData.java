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

	/**
	 * Start side: the edge of the area the block walk starts at (north = lowest z, south = highest z, west = lowest x, east =
	 * highest x) and proceeds away from, see {@code StorageBlocks:detect}. Saved as {@code id}; old saves ("normal",
	 * "reversed") and unknown values read as North.
	 */
	public enum Direction {
		NORTH("north"), EAST("east"), SOUTH("south"), WEST("west");

		public final String id;

		Direction(String id) {
			this.id = id;
		}

		public static Direction parse(String id) {
			for (Direction d : values()) if (d.id.equals(id)) return d;
			return NORTH;
		}

		public Direction next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}

	/** True for the high-coordinate side of the across axis (east for x, south for z). */
	public static boolean high(Direction across) {
		return across == Direction.EAST || across == Direction.SOUTH;
	}

	/**
	 * The "across the wall" side for a start side as a concrete compass side: perpendicular to {@code side} (north/south start:
	 * west or east; east/west start: north or south). The stored value only says low or high ({@link #high}), so it stays
	 * meaningful when the start side turns.
	 */
	public static Direction acrossFor(Direction side, Direction across) {
		boolean ns = side == Direction.NORTH || side == Direction.SOUTH;
		boolean hi = high(across);
		return ns ? (hi ? Direction.EAST : Direction.WEST) : (hi ? Direction.SOUTH : Direction.NORTH);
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
	public Direction direction = Direction.NORTH;
	/** Across the wall: which end of each wall the fill starts at, see {@link #acrossFor}; default the low-coordinate side (West / North). */
	public Direction across = Direction.WEST;
	/**
	 * One item per chest ({@code profession/chest_sorter/ItemAssign}): chest position to entry strings, {@code key} = that item's
	 * own chest, {@code ~key} = a shared chest the item is packed into. Empty = no assignment (every chest of a sub is free).
	 * Saved, so the hysteresis survives a restart.
	 */
	public Map<Long, java.util.List<String>> owners = new LinkedHashMap<>();
	/** Runtime only: game time of the last item re-balance, -1 = due now (set by every plan change). */
	public long rebalanceAt = -1;
	/** Fraction of the chests kept free (0, 0.1 or 0.2). */
	public float spare = 0.1f;
	/** Even sorting: a category ends on a full row (column). Default on. */
	public boolean even = true;
	/** Category size multiplier per category (0.5, 1, 2 or 4). */
	public float[] multipliers = defaultMultipliers();
	/**
	 * Input chest and both area corners ({@code BlockPos.asLong}) the plan was made for, null = unknown. A different
	 * anchor means the player re-assigned the input or the area: the plan is dropped (the painted chests stay).
	 */
	public long[] anchor;
	/** Chests that joined the plan as Overflow on growth (never planned); cleared by a full re-plan. */
	public java.util.Set<Long> fresh = new java.util.LinkedHashSet<>();
	/** Runtime only: planned chests currently missing, position to the game time they were first missed (debounce). */
	public final Map<Long, Long> missing = new java.util.HashMap<>();
	/** Three layout slots; null = empty. */
	public Layout[] slots = new Layout[SLOTS];
	/** Runtime only: counts changes the golem's own sync made to the plan (the cached views of {@code StoragePlan} compare it). */
	public int revision;

	/** A deep copy of everything, runtime {@code missing} included ({@link #revision} starts again at 0). */
	public StoragePlanData copy() {
		StoragePlanData c = new StoragePlanData();
		c.plan = new LinkedHashMap<>(plan);
		c.painted = new LinkedHashMap<>(painted);
		c.fillOrder = fillOrder;
		c.direction = direction;
		c.across = across;
		c.rebalanceAt = rebalanceAt;
		for (Map.Entry<Long, java.util.List<String>> e : owners.entrySet()) c.owners.put(e.getKey(), new ArrayList<>(e.getValue()));
		c.spare = spare;
		c.even = even;
		c.multipliers = multipliers.clone();
		c.anchor = anchor == null ? null : anchor.clone();
		c.fresh = new java.util.LinkedHashSet<>(fresh);
		c.missing.putAll(missing);
		for (int i = 0; i < slots.length; i++) c.slots[i] = slots[i] == null ? null : slots[i].copy();
		return c;
	}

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
		fresh.clear();
		missing.clear();
		owners.clear();
		rebalanceAt = -1;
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
		fresh.clear();
		missing.clear();
		owners.clear();
		rebalanceAt = -1;
		anchor = null;
	}

	// -- codec ------------------------------------------------------------------------------------------------------
	// Compact: positions as a long array, values as an int array (NBT long/int arrays); empty slots are not written.

	private record Packed(long[] pos, int[] val) {}

	private static final Codec<Packed> PACKED = RecordCodecBuilder.create(i -> i.group(
		Codec.LONG_STREAM.lenientOptionalFieldOf("p", java.util.stream.LongStream.empty()).forGetter(x -> java.util.stream.LongStream.of(x.pos())),
		Codec.INT_STREAM.lenientOptionalFieldOf("v", java.util.stream.IntStream.empty()).forGetter(x -> java.util.stream.IntStream.of(x.val()))
	).apply(i, (p, v) -> new Packed(p.toArray(), v.toArray())));

	private static Packed pack(Map<Long, Integer> m) {
		long[] p = new long[m.size()];
		int[] v = new int[m.size()];
		int k = 0;
		for (Map.Entry<Long, Integer> e : m.entrySet()) {
			p[k] = e.getKey();
			v[k++] = e.getValue();
		}
		return new Packed(p, v);
	}

	private static Map<Long, Integer> unpack(Packed x) {
		Map<Long, Integer> m = new LinkedHashMap<>();
		for (int k = 0; k < Math.min(x.pos().length, x.val().length); k++) m.put(x.pos()[k], x.val()[k]);
		return m;
	}

	private static final Codec<Map<Long, Integer>> ENTRIES = LenientCodecs.tolerant(PACKED.xmap(StoragePlanData::unpack, StoragePlanData::pack), new LinkedHashMap<>(), "storage plan entries");

	private static final Codec<Layout> LAYOUT = RecordCodecBuilder.create(i -> i.group(
		ENTRIES.lenientOptionalFieldOf("plan", Map.of()).forGetter(l -> l.plan),
		ENTRIES.lenientOptionalFieldOf("painted", Map.of()).forGetter(l -> l.painted)
	).apply(i, (p, q) -> {
		Layout l = new Layout();
		l.plan.putAll(p);
		l.painted.putAll(q);
		return l;
	}));

	/** A used slot with its index; only used slots are written. */
	private record SlotEntry(int index, Layout layout) {}

	private static final Codec<SlotEntry> SLOT = RecordCodecBuilder.create(i -> i.group(
		Codec.INT.lenientOptionalFieldOf("i", -1).forGetter(SlotEntry::index),
		LAYOUT.lenientOptionalFieldOf("layout", new Layout()).forGetter(SlotEntry::layout)
	).apply(i, SlotEntry::new));

	private static final Codec<long[]> LONGS = Codec.LONG_STREAM.xmap(java.util.stream.LongStream::toArray, java.util.stream.LongStream::of);

	/** Table fingerprint ({@code StorageCategories:signature}) the codes were written with; 0 = none stored. */
	private static int tableSignature() {
		return com.coppergolemsrevamped.profession.chest_sorter.StorageCategories.signature();
	}

	private static boolean validCode(int code) {
		int c = catOf(code);
		int sub = subOf(code);
		return c >= 0 && c < com.coppergolemsrevamped.profession.chest_sorter.StorageCategories.ALL.size()
			&& sub < com.coppergolemsrevamped.profession.chest_sorter.StorageCategories.ALL.get(c).subs().size();
	}

	private static void clean(Map<Long, Integer> plan, Map<Long, Integer> painted) {
		plan.values().removeIf(v -> !validCode(v));
		painted.values().removeIf(v -> v < 0 || v >= com.coppergolemsrevamped.profession.chest_sorter.StorageCategories.ALL.size());
	}

	/** One chest's item assignment, saved as {@code p} (position) and {@code i} (entry strings). */
	private record OwnerEntry(long pos, List<String> items) {}

	private static final Codec<OwnerEntry> OWNER = RecordCodecBuilder.create(i -> i.group(
		Codec.LONG.lenientOptionalFieldOf("p", 0L).forGetter(OwnerEntry::pos),
		Codec.STRING.listOf().lenientOptionalFieldOf("i", List.of()).forGetter(OwnerEntry::items)
	).apply(i, OwnerEntry::new));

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
			for (int k = 0; k < SLOTS; k++) if (d.slots[k] != null) l.add(new SlotEntry(k, d.slots[k]));
			return l;
		}),
		LONGS.lenientOptionalFieldOf("anchor").forGetter(d -> java.util.Optional.ofNullable(d.anchor)),
		LONGS.lenientOptionalFieldOf("fresh", new long[0]).forGetter(d -> d.fresh.stream().mapToLong(Long::longValue).toArray()),
		Codec.INT.lenientOptionalFieldOf("table", 0).forGetter(d -> tableSignature()),
		Codec.STRING.lenientOptionalFieldOf("direction", Direction.NORTH.id).forGetter(d -> d.direction.id),
		Codec.STRING.lenientOptionalFieldOf("across", Direction.WEST.id).forGetter(d -> d.across.id),
		OWNER.listOf().lenientOptionalFieldOf("owners", List.of()).forGetter(d -> {
			List<OwnerEntry> l = new ArrayList<>();
			for (Map.Entry<Long, List<String>> e : d.owners.entrySet()) l.add(new OwnerEntry(e.getKey(), e.getValue()));
			return l;
		})
	).apply(i, (p, q, fo, sp, ev, mu, sl, an, fr, table, dir, acr, own) -> {
		StoragePlanData d = new StoragePlanData();
		d.plan.putAll(p);
		d.painted.putAll(q);
		d.fillOrder = FillOrder.parse(fo);
		d.direction = Direction.parse(dir);
		d.across = Direction.WEST; // a missing or unknown value reads the low-coordinate side
		for (Direction x : Direction.values()) if (x.id.equals(acr)) d.across = x;
		for (OwnerEntry o : own) if (!o.items().isEmpty()) d.owners.put(o.pos(), new ArrayList<>(o.items()));
		d.spare = sp >= 0f && sp <= 0.5f ? sp : 0.1f;
		d.even = ev;
		for (int k = 0; k < CATEGORIES && k < mu.size(); k++) if (mu.get(k) > 0f) d.multipliers[k] = mu.get(k);
		for (SlotEntry e : sl) if (e.index() >= 0 && e.index() < SLOTS) d.slots[e.index()] = e.layout().copy();
		d.anchor = an.filter(a -> a.length == 3).orElse(null);
		for (long f : fr) d.fresh.add(f);
		// a plan written for another category table, or with out-of-range codes, must not be applied (it would remap or crash)
		if (table != tableSignature()) {
			d.plan.clear();
			d.painted.clear();
			d.fresh.clear();
			d.owners.clear();
			d.anchor = null;
			for (Layout l : d.slots) if (l != null) {
				l.plan.clear();
				l.painted.clear();
			}
		}
		clean(d.plan, d.painted);
		for (Layout l : d.slots) if (l != null) clean(l.plan, l.painted);
		return d;
	}));
}

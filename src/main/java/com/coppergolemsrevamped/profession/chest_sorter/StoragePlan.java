package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.core.StoragePlanData.FillOrder;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic.Dest;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Block;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Chest;
import com.coppergolemsrevamped.profession.cleaner.CleanerLogic;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.function.BiPredicate;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

/**
 * The storage plan of one Chest Sorter in Auto sort (superdoc/features/storage-plan.md): level-facing part. It creates the
 * plan, keeps it in step with the area (growth, shrink), answers placement ({@link #targets}) and gives the UI and
 * highlight tasks one stable view ({@link #get}). The stored data is {@link StoragePlanData}; the algorithm is the pure
 * {@link StoragePlanner} / {@link StorageBlocks}.
 */
public final class StoragePlan {
	private StoragePlan() {}

	/** A planned chest must be missing this long (ticks, its chunk loaded) before it counts as gone: a broken and replaced chest keeps its place and paint. */
	public static final long GONE_TICKS = 200;
	/** {@link #get} results are reused for this many ticks. */
	static final long VIEW_TICKS = 10;

	public enum Status { SORTED, WRONG, EMPTY }

	/**
	 * One chest: category and sub-category (indexes into {@link StorageCategories#ALL}), painted flag, content status and
	 * {@code fresh} (it was never planned: it joined as Overflow when the area grew).
	 */
	public record ChestView(BlockPos pos, int cat, int sub, boolean painted, Status status, boolean fresh) {
		public DyeColor color() {
			return StorageCategories.color(cat);
		}

		public String catName() {
			return StorageCategories.catName(cat);
		}

		public String subName() {
			return StorageCategories.subName(cat, sub);
		}
	}

	/** A block: its number (0 = nearest the input chest), chests in fill order and bounding size. */
	public record BlockView(int index, List<ChestView> chests, int w, int h, int d) {}

	/**
	 * @param planned false when there is no plan (all chests then show as Overflow)
	 * @param newChestCount chests in the area that were never planned (they act as Overflow until re-planned)
	 * @param unplaced sub-categories that got no chest because the chests did not suffice
	 */
	public record View(boolean planned, List<BlockView> blocks, int newChestCount, List<StorageCategories.Slot> unplaced) {
		/** The chest at {@code pos} (a double chest: its smaller half, see {@link StoragePlan#canonical}), or null. */
		public @Nullable ChestView find(BlockPos pos) {
			for (BlockView b : blocks) for (ChestView c : b.chests()) if (c.pos().equals(pos)) return c;
			return null;
		}
	}

	private record Cached(long tick, View view) {}

	private static final Map<CopperGolem, Cached> CACHE = new WeakHashMap<>();
	private record Misplaced(long tick, int stacks) {}
	private static final Map<CopperGolem, Misplaced> MISPLACED = new WeakHashMap<>();

	// -- public API -------------------------------------------------------------------------------------------------

	/**
	 * The golem's plan as the UI shows it. Empty blocks when the golem has no input chest or area. Note: this scans the area
	 * and, like {@link #paint} and {@link #replan}, may create or re-sync the plan (when Auto sort is on). The result is cached
	 * per golem for {@link #VIEW_TICKS} ticks, so highlight callers can ask every tick; any change through this class resets it.
	 */
	public static View get(ServerLevel level, CopperGolem golem) {
		Cached c = CACHE.get(golem);
		if (c != null && level.getGameTime() - c.tick() >= 0 && level.getGameTime() - c.tick() < VIEW_TICKS) return c.view();
		View v = build(level, golem);
		CACHE.put(golem, new Cached(level.getGameTime(), v));
		return v;
	}

	/**
	 * Stacks that lie in the wrong planned chest and could move now (the plan has a chest with room for them): what Auto sort
	 * reordering still has to do ("Reorder: N stacks in the wrong chest"). 0 with no plan. Cached like {@link #get}
	 * ({@link #VIEW_TICKS}, reset by changes through this class). See storage-plan.md, Reorder.
	 */
	public static int misplacedStacks(ServerLevel level, CopperGolem golem) {
		Misplaced m = MISPLACED.get(golem);
		long now = level.getGameTime();
		if (m != null && now - m.tick() >= 0 && now - m.tick() < VIEW_TICKS) return m.stacks();
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		int n = 0;
		if (in != null && box != null && data.autoSort) {
			List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
			if (data.storage.hasPlan()) n = Reorder.count(dests, data);
		}
		MISPLACED.put(golem, new Misplaced(now, n));
		return n;
	}

	private static View build(ServerLevel level, CopperGolem golem) {
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null) return new View(false, List.of(), 0, List.of());
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		StoragePlanData sd = data.storage;
		boolean planned = sd.hasPlan();
		Map<Long, Dest> at = new HashMap<>();
		for (Dest d : dests) at.put(d.pos().asLong(), d);
		List<BlockView> blocks = new ArrayList<>();
		List<Block> detected = StorageBlocks.detect(chestsOf(level, dests, p -> ChestSorterLogic.otherHalf(level, p)), in, sd.fillOrder);
		int fresh = 0;
		int[] perSub = new int[StorageCategories.FLAT_COUNT];
		for (int b = 0; b < detected.size(); b++) {
			Block bl = detected.get(b);
			List<ChestView> views = new ArrayList<>();
			for (BlockPos p : bl.chests()) {
				Integer code = sd.plan.get(p.asLong());
				boolean isFresh = planned && (code == null || sd.fresh.contains(p.asLong()));
				if (isFresh) fresh++;
				int cat = code == null ? StorageCategories.OVERFLOW : StoragePlanData.catOf(code);
				int sub = code == null ? 0 : StoragePlanData.subOf(code);
				perSub[StorageCategories.flat(cat, sub)]++;
				views.add(new ChestView(p, cat, sub, sd.painted.containsKey(p.asLong()), status(at.get(p.asLong()).container(), cat), isFresh));
			}
			blocks.add(new BlockView(b, List.copyOf(views), bl.w(), bl.h(), bl.d()));
		}
		List<StorageCategories.Slot> unplaced = new ArrayList<>();
		if (planned) {
			for (int c = 0; c < StorageCategories.OVERFLOW; c++) {
				for (int j = 0; j < StorageCategories.ALL.get(c).subs().size(); j++) if (perSub[StorageCategories.flat(c, j)] == 0) unplaced.add(new StorageCategories.Slot(c, j));
			}
		}
		return new View(planned, List.copyOf(blocks), fresh, List.copyOf(unplaced));
	}

	/**
	 * The listed (smaller) half of the chest at {@code pos} (either half of a double chest is accepted), or null when no
	 * chest of the golem's area is there.
	 */
	public static @Nullable BlockPos canonical(ServerLevel level, CopperGolem golem, BlockPos pos) {
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null) return null;
		return canonical(level, ChestSorterLogic.destinations(level, box, in, data), pos);
	}

	private static @Nullable BlockPos canonical(ServerLevel level, List<Dest> dests, BlockPos pos) {
		for (Dest d : dests) {
			if (d.pos().equals(pos)) return pos;
			BlockPos other = ChestSorterLogic.otherHalf(level, d.pos());
			if (other != null && other.equals(pos)) return d.pos();
		}
		return null;
	}

	/** Plans the whole area anew (the player's "auto layout"). False when part of the area is not loaded or there is no chest. */
	public static boolean replan(ServerLevel level, CopperGolem golem) {
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null || !areaLoaded(level, box)) return false;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		if (dests.isEmpty()) return false;
		planAll(level, data, in, dests);
		GolemData.save(golem, data);
		CACHE.remove(golem);
		MISPLACED.remove(golem);
		return true;
	}

	/**
	 * Paints a chest (either half of a double chest) with a category (never a sub-category: the golem assigns those). The
	 * category's sub-categories are redistributed. False when the chest is not in the area or part of the area is not loaded.
	 */
	public static boolean paint(ServerLevel level, CopperGolem golem, BlockPos pos, int cat) {
		if (cat < 0 || cat > StorageCategories.OVERFLOW) return false;
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null || !areaLoaded(level, box)) return false;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		BlockPos key = canonical(level, dests, pos);
		if (key == null) return false;
		StoragePlanData sd = data.storage;
		sd.painted.put(key.asLong(), cat);
		if (sd.hasPlan()) {
			Integer old = sd.plan.get(key.asLong());
			sd.plan.put(key.asLong(), StoragePlanData.code(cat, 0));
			sd.fresh.remove(key.asLong());
			Map<Integer, Integer> need = new TreeMap<>();
			need.put(cat, 1);
			if (old != null && StoragePlanData.catOf(old) != cat) need.put(StoragePlanData.catOf(old), 1);
			reassign(level, data, in, dests, need, p -> ChestSorterLogic.otherHalf(level, p));
		}
		GolemData.save(golem, data);
		CACHE.remove(golem);
		MISPLACED.remove(golem);
		return true;
	}

	/** Removes the paint of a chest (either half); it keeps its category until the next re-plan. False when not loaded or not in the area. */
	public static boolean unpaint(ServerLevel level, CopperGolem golem, BlockPos pos) {
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null || !areaLoaded(level, box)) return false;
		BlockPos key = canonical(level, ChestSorterLogic.destinations(level, box, in, data), pos);
		if (key == null) return false;
		data.storage.painted.remove(key.asLong());
		GolemData.save(golem, data);
		CACHE.remove(golem);
		MISPLACED.remove(golem);
		return true;
	}

	/** Sets the fill order and re-plans (false: the re-plan was refused, see {@link #replan}; the setting is stored anyway). */
	public static boolean setFillOrder(ServerLevel level, CopperGolem golem, FillOrder order) {
		GolemData data = GolemData.get(golem);
		data.storage.fillOrder = order;
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	/** Sets the spare fraction (0, 0.1, 0.2) and re-plans. */
	public static boolean setSpare(ServerLevel level, CopperGolem golem, float spare) {
		GolemData data = GolemData.get(golem);
		data.storage.spare = spare;
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	/** Sets even sorting and re-plans. */
	public static boolean setEven(ServerLevel level, CopperGolem golem, boolean even) {
		GolemData data = GolemData.get(golem);
		data.storage.even = even;
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	/** Sets a category's size multiplier (0.5, 1, 2, 4) and re-plans. */
	public static boolean setMultiplier(ServerLevel level, CopperGolem golem, int cat, float multiplier) {
		GolemData data = GolemData.get(golem);
		data.storage.setMultiplier(cat, multiplier);
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	// -- guards -----------------------------------------------------------------------------------------------------

	/** True when every chunk overlapping {@code box} is loaded according to {@code loaded(chunkX, chunkZ)}. */
	public static boolean allChunksLoaded(AABB box, BiPredicate<Integer, Integer> loaded) {
		for (int cx = Mth.floor(box.minX) >> 4; cx <= Mth.floor(box.maxX - 1e-6) >> 4; cx++) {
			for (int cz = Mth.floor(box.minZ) >> 4; cz <= Mth.floor(box.maxZ - 1e-6) >> 4; cz++) if (!loaded.test(cx, cz)) return false;
		}
		return true;
	}

	/** The area box plus a one block margin: a double chest on the edge has its other half just outside. */
	public static AABB guardBox(AABB box) {
		return box.inflate(1);
	}

	public static boolean areaLoaded(ServerLevel level, AABB box) {
		return allChunksLoaded(guardBox(box), (cx, cz) -> level.getChunkSource().getChunkNow(cx, cz) != null);
	}

	// -- keeping the plan in step with the area ---------------------------------------------------------------------

	/**
	 * Called by {@link ChestSorterLogic#destinations} when Auto sort is on: creates the plan when there is none, and
	 * re-plans the categories of chests that are gone. Only acts when every chunk of the area (plus a margin) is loaded: with
	 * part of it unloaded the chests there are merely not seen, so the plan stays as it is.
	 */
	static void sync(ServerLevel level, GolemData data, BlockPos input, AABB box, List<Dest> dests) {
		syncCore(level, data, input, dests, areaLoaded(level, box), level.getGameTime());
	}

	/** {@link #sync} with the loaded check and the time made by the caller (public so tests can force them). */
	public static void syncCore(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, boolean allLoaded, long now) {
		syncCore(level, data, input, dests, allLoaded, now, p -> ChestSorterLogic.otherHalf(level, p));
	}

	/** {@link #syncCore} with the double chest lookup supplied by the caller (tests without placed chests). */
	public static void syncCore(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, boolean allLoaded, long now, Function<BlockPos, BlockPos> otherHalf) {
		StoragePlanData sd = data.storage;
		long[] anchor = anchorOf(data, input);
		if (sd.anchor != null && !Arrays.equals(sd.anchor, anchor)) { // input or area re-assigned: the old plan is for another hall (paint stays where chests match)
			sd.plan.clear();
			sd.fresh.clear();
			sd.missing.clear();
		}
		sd.anchor = anchor;
		if (!allLoaded) return;
		if (!sd.hasPlan()) {
			if (!dests.isEmpty()) planAll(level, data, input, dests, otherHalf);
			return;
		}
		Set<Long> present = new HashSet<>();
		for (Dest d : dests) present.add(d.pos().asLong());
		moveDoubleChestKeys(sd, dests, present, otherHalf);
		Set<Long> absent = new HashSet<>();
		for (Long k : sd.plan.keySet()) if (!present.contains(k)) absent.add(k);
		sd.missing.keySet().retainAll(absent);
		List<Long> confirmed = new ArrayList<>();
		for (Long k : absent) {
			long since = sd.missing.computeIfAbsent(k, x -> now);
			if (now - since >= GONE_TICKS) confirmed.add(k);
		}
		if (confirmed.isEmpty()) return; // growth, or a chest that may come back: nothing to do
		if (confirmed.size() * 2 > sd.plan.size()) { // most of the plan is gone (another hall, a slot of another area): start over
			planAll(level, data, input, dests, otherHalf);
			return;
		}
		Map<Integer, Set<Integer>> lost = new TreeMap<>();
		Map<Integer, Integer> goneCount = new TreeMap<>();
		for (Long k : confirmed) {
			int code = sd.plan.remove(k);
			sd.painted.remove(k);
			sd.fresh.remove(k);
			sd.missing.remove(k);
			lost.computeIfAbsent(StoragePlanData.catOf(code), x -> new HashSet<>()).add(StoragePlanData.subOf(code));
			goneCount.merge(StoragePlanData.catOf(code), 1, Integer::sum);
		}
		shrink(level, data, input, dests, lost, goneCount, otherHalf);
	}

	private static long[] anchorOf(GolemData data, BlockPos input) {
		BlockPos a = data.assignments.get("area_a");
		BlockPos b = data.assignments.get("area_b");
		return new long[] {input.asLong(), a == null ? 0 : a.asLong(), b == null ? 0 : b.asLong()};
	}

	/**
	 * A chest that became (or stopped being) half of a double chest is listed under another position: move its plan and paint
	 * entries to the new key instead of treating it as gone plus a new chest.
	 */
	private static void moveDoubleChestKeys(StoragePlanData sd, List<Dest> dests, Set<Long> present, Function<BlockPos, BlockPos> otherHalf) {
		List<Long> orphans = new ArrayList<>();
		for (Long k : sd.plan.keySet()) if (!present.contains(k)) orphans.add(k);
		if (orphans.isEmpty()) return;
		List<Dest> unplanned = new ArrayList<>();
		for (Dest d : dests) if (!sd.plan.containsKey(d.pos().asLong())) unplanned.add(d);
		Set<Long> used = new HashSet<>();
		for (Long k : orphans) {
			BlockPos p = BlockPos.of(k);
			Dest to = null;
			for (Dest d : unplanned) { // a new double chest listed at a smaller position whose other half is the old key
				BlockPos other = otherHalf.apply(d.pos());
				if (!used.contains(d.pos().asLong()) && other != null && other.equals(p)) to = d;
			}
			if (to == null) { // a double chest whose listed half is gone: the other half is now a single chest next to the old key
				Dest only = null;
				int n = 0;
				for (Dest d : unplanned) {
					if (used.contains(d.pos().asLong())) continue;
					for (Direction dir : Direction.Plane.HORIZONTAL) if (d.pos().equals(p.relative(dir))) {
						only = d;
						n++;
					}
				}
				if (n == 1) to = only;
			}
			if (to == null) continue;
			long nk = to.pos().asLong();
			used.add(nk);
			sd.plan.put(nk, sd.plan.remove(k));
			Integer paint = sd.painted.remove(k);
			if (paint != null) sd.painted.put(nk, paint);
			if (sd.fresh.remove(k)) sd.fresh.add(nk);
			sd.missing.remove(k);
			present.add(nk);
		}
	}

	private static List<Chest> chestsOf(ServerLevel level, List<Dest> dests, Function<BlockPos, BlockPos> otherHalf) {
		List<Chest> out = new ArrayList<>();
		for (Dest d : dests) out.add(new Chest(d.pos(), otherHalf.apply(d.pos())));
		return out;
	}

	private static double[] weights(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests) {
		double[] stacks = new double[StorageCategories.FLAT_COUNT];
		List<Container> all = new ArrayList<>();
		double slots = 0;
		for (Dest d : dests) {
			all.add(d.container());
			slots += d.container().getContainerSize();
		}
		double perChest = dests.isEmpty() ? 27 : slots / dests.size(); // a double chest counts 54
		Container in = TransporterLogic.containerAt(level, input);
		if (in != null) all.add(in);
		for (Container c : all) {
			for (int i = 0; i < c.getContainerSize(); i++) {
				ItemStack st = c.getItem(i);
				if (st.isEmpty()) continue;
				stacks[StorageCategories.flat(StorageCategories.classify(st))] += st.getCount() / (double) st.getMaxStackSize();
			}
		}
		double[] measured = new double[stacks.length];
		for (int i = 0; i < stacks.length; i++) measured[i] = StoragePlanner.measuredChests(stacks[i], perChest);
		return StoragePlanner.weights(data.storage.multipliers, measured);
	}

	private static void planAll(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests) {
		planAll(level, data, input, dests, p -> ChestSorterLogic.otherHalf(level, p));
	}

	private static void planAll(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, Function<BlockPos, BlockPos> otherHalf) {
		StoragePlanData sd = data.storage;
		List<Block> blocks = StorageBlocks.detect(chestsOf(level, dests, otherHalf), input, sd.fillOrder);
		Set<Long> present = new HashSet<>();
		for (Dest d : dests) present.add(d.pos().asLong());
		sd.painted.keySet().retainAll(present);
		StoragePlanner.Result r = StoragePlanner.plan(blocks, sd.painted, weights(level, data, input, dests), sd.spare, sd.even);
		sd.plan = new LinkedHashMap<>(r.plan());
		sd.fresh.clear();
		sd.missing.clear();
		sd.anchor = anchorOf(data, input);
	}

	/**
	 * After chests are gone: a sub that lost its last chest gets one chest from the largest sub of its category (the others
	 * stay as they are); a category with no chest left takes Overflow chests, first in order ({@link #reassign}). Chests of
	 * the area not yet in the plan join as Overflow.
	 */
	private static void shrink(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, Map<Integer, Set<Integer>> lost,
		Map<Integer, Integer> goneCount, Function<BlockPos, BlockPos> otherHalf) {
		StoragePlanData sd = data.storage;
		List<Block> blocks = StorageBlocks.detect(chestsOf(level, dests, otherHalf), input, sd.fillOrder);
		List<BlockPos> order = new ArrayList<>();
		for (Block b : blocks) order.addAll(b.chests());
		for (BlockPos p : order) if (sd.plan.putIfAbsent(p.asLong(), StoragePlanData.code(StorageCategories.OVERFLOW, 0)) == null) sd.fresh.add(p.asLong());
		Map<Integer, Integer> empty = new TreeMap<>();
		for (Map.Entry<Integer, Set<Integer>> e : lost.entrySet()) {
			int cat = e.getKey();
			if (cat == StorageCategories.OVERFLOW) continue;
			List<BlockPos> chests = new ArrayList<>();
			for (BlockPos p : order) if (StoragePlanData.catOf(sd.plan.get(p.asLong())) == cat) chests.add(p);
			if (chests.isEmpty()) {
				empty.put(cat, goneCount.getOrDefault(cat, 1));
				continue;
			}
			for (int sub : e.getValue()) {
				int have = 0;
				for (BlockPos p : chests) if (StoragePlanData.subOf(sd.plan.get(p.asLong())) == sub) have++;
				if (have > 0) continue;
				int[] per = new int[StorageCategories.ALL.get(cat).subs().size()];
				for (BlockPos p : chests) per[StoragePlanData.subOf(sd.plan.get(p.asLong()))]++;
				int donor = 0;
				for (int j = 0; j < per.length; j++) if (per[j] > per[donor]) donor = j;
				if (per[donor] < 2) continue; // nothing to spare: the sub spills into its category's other chests
				for (int i = chests.size() - 1; i >= 0; i--) {
					if (StoragePlanData.subOf(sd.plan.get(chests.get(i).asLong())) == donor) {
						sd.plan.put(chests.get(i).asLong(), StoragePlanData.code(cat, sub));
						break;
					}
				}
			}
		}
		reassign(level, data, input, dests, empty, otherHalf);
	}

	/**
	 * Re-plans the categories in {@code need} (category to chests wanted if it has none): their chests (painted ones
	 * included) are split among the sub-categories again; a category with no chest takes Overflow chests, first in order.
	 * Chests of the area that are not in the plan join it as Overflow ("fresh") first. Entries of chests not in
	 * {@code dests} (unloaded chunks) are kept.
	 */
	private static void reassign(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, Map<Integer, Integer> need, Function<BlockPos, BlockPos> otherHalf) {
		StoragePlanData sd = data.storage;
		List<Block> blocks = StorageBlocks.detect(chestsOf(level, dests, otherHalf), input, sd.fillOrder);
		List<BlockPos> order = new ArrayList<>();
		for (Block b : blocks) order.addAll(b.chests());
		for (BlockPos p : order) if (sd.plan.putIfAbsent(p.asLong(), StoragePlanData.code(StorageCategories.OVERFLOW, 0)) == null) sd.fresh.add(p.asLong());
		if (!need.isEmpty()) {
			double[] w = weights(level, data, input, dests);
			for (Map.Entry<Integer, Integer> e : need.entrySet()) {
				int cat = e.getKey();
				List<BlockPos> chests = new ArrayList<>();
				for (BlockPos p : order) if (StoragePlanData.catOf(sd.plan.get(p.asLong())) == cat) chests.add(p);
				if (chests.isEmpty()) {
					for (BlockPos p : order) {
						if (chests.size() >= e.getValue()) break;
						if (StoragePlanData.catOf(sd.plan.get(p.asLong())) == StorageCategories.OVERFLOW && !sd.painted.containsKey(p.asLong())) chests.add(p);
					}
				}
				StoragePlanner.splitSubs(cat, chests, w, sd.plan);
				for (BlockPos p : chests) sd.fresh.remove(p.asLong());
			}
		}
		Map<Long, Integer> ordered = new LinkedHashMap<>();
		for (BlockPos p : order) ordered.put(p.asLong(), sd.plan.get(p.asLong()));
		for (Map.Entry<Long, Integer> e : sd.plan.entrySet()) ordered.putIfAbsent(e.getKey(), e.getValue());
		sd.plan = ordered;
	}

	private static Status status(Container c, int cat) {
		boolean any = false;
		for (int i = 0; i < c.getContainerSize(); i++) {
			ItemStack st = c.getItem(i);
			if (st.isEmpty()) continue;
			any = true;
			// Overflow chests hold whatever no category chest could take, by design: not wrong
			if (cat != StorageCategories.OVERFLOW && StorageCategories.classify(st).cat() != cat) return Status.WRONG;
		}
		return any ? Status.SORTED : Status.EMPTY;
	}

	// -- placement --------------------------------------------------------------------------------------------------

	/**
	 * Where {@code stack} may go in planned mode: planned chests of its (category, sub-category) with room; else other
	 * chests of its category with room (spill); else Overflow chests with room (chests not in the plan count as Overflow);
	 * else none (it stays in the input chest). Within the tier, chests already holding the item win; the caller picks the
	 * nearest. The tier is chosen by classification first, room is only asked for the chests of a tier.
	 */
	public static List<Dest> targets(List<Dest> dests, ItemStack stack, GolemData data) {
		StorageCategories.Slot s = StorageCategories.classify(stack);
		List<Dest> exact = new ArrayList<>();
		List<Dest> spill = new ArrayList<>();
		List<Dest> over = new ArrayList<>();
		for (Dest d : dests) {
			Integer code = data.storage.plan.get(d.pos().asLong());
			int cat = code == null ? StorageCategories.OVERFLOW : StoragePlanData.catOf(code);
			int sub = code == null ? 0 : StoragePlanData.subOf(code);
			if (cat == s.cat() && sub == s.sub()) exact.add(d);
			else if (cat == s.cat()) spill.add(d);
			else if (cat == StorageCategories.OVERFLOW) over.add(d);
		}
		for (List<Dest> tier : List.of(exact, spill, over)) {
			List<Dest> ok = new ArrayList<>();
			for (Dest d : tier) if (TransporterLogic.roomFor(d.container(), stack, ChestSorterLogic.store(data, d.container())) > 0) ok.add(d);
			if (ok.isEmpty()) continue;
			List<Dest> holding = new ArrayList<>();
			for (Dest d : ok) if (d.known().contains(stack.getItem())) holding.add(d);
			return holding.isEmpty() ? ok : holding;
		}
		return List.of();
	}
}

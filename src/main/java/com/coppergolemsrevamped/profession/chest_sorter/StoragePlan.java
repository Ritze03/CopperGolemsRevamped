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
import java.util.Collection;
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
	public record ChestView(BlockPos pos, int cat, int sub, boolean painted, Status status, boolean fresh, int unit) {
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
	public record BlockView(int index, List<ChestView> chests, int w, int h, int d, boolean xLong, int longSign, int otherSign) {}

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

	private record Cached(long tick, View view, int rev) {}

	private static final Map<CopperGolem, Cached> CACHE = new WeakHashMap<>();
	private record Misplaced(long tick, int stacks, int rev) {}
	private static final Map<CopperGolem, Misplaced> MISPLACED = new WeakHashMap<>();

	// -- public API -------------------------------------------------------------------------------------------------

	/**
	 * The golem's plan as the UI shows it. Empty blocks when the golem has no input chest or area. Note: this scans the area
	 * and, like {@link #paint} and {@link #replan}, may create or re-sync the plan (when Auto sort is on). The result is cached
	 * per golem for {@link #VIEW_TICKS} ticks, so highlight callers can ask every tick; any change through this class resets it.
	 */
	public static View get(ServerLevel level, CopperGolem golem) {
		Cached c = CACHE.get(golem);
		if (c != null && level.getGameTime() - c.tick() >= 0 && level.getGameTime() - c.tick() < VIEW_TICKS && c.rev() == GolemData.get(golem).storage.revision) return c.view();
		View v = build(level, golem);
		CACHE.put(golem, new Cached(level.getGameTime(), v, GolemData.get(golem).storage.revision));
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
		if (m != null && now - m.tick() >= 0 && now - m.tick() < VIEW_TICKS && m.rev() == GolemData.get(golem).storage.revision) return m.stacks();
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		int n = 0;
		if (in != null && box != null && data.autoSort) {
			List<Dest> dests = ChestSorterLogic.usableFor(level, golem, box, in, data);
			if (data.storage.hasPlan()) n = Reorder.count(Reorder.foreign(level, golem, data).filter(dests), data);
		}
		MISPLACED.put(golem, new Misplaced(now, n, data.storage.revision));
		return n;
	}

	/** Result of {@link #paint} / {@link #unpaint}: nothing is changed unless {@code OK}. */
	public enum EditResult { OK, NOT_LOADED, NOT_IN_AREA, NO_AREA, BAD_CATEGORY }

	/**
	 * A candidate plan made by {@link #preview}: {@code data} is a deep copy of the golem's {@link StoragePlanData} with the
	 * new plan in it ({@code data.plan}: chest position to code, in fill order; {@code data.anchor}),
	 * {@code categoryChests[cat]} the chests each category gets, {@code chests} the chests it was made for.
	 */
	public record Preview(StoragePlanData data, int[] categoryChests, Set<Long> chests, int revision, StoragePlanData source) {}

	/**
	 * The plan {@link #replan} would make now, as a {@link Preview}; nothing of the golem's is changed (the plan is made on a
	 * deep copy, so an exception cannot leave the live data half-modified; the area scan is the same one {@link #get} runs,
	 * which keeps the plan in step as every tick does). Null when the area is not fully loaded, there is no input or area, or
	 * no chest. {@link #apply} installs it.
	 */
	public static @Nullable Preview preview(ServerLevel level, CopperGolem golem) {
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null || !areaLoaded(level, box)) return null;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		if (dests.isEmpty()) return null;
		StoragePlanData cand = data.storage.copy();
		planInto(level, data, cand, in, dests, p -> ChestSorterLogic.otherHalf(level, p));
		int[] perCat = new int[StorageCategories.OVERFLOW + 1];
		for (int code : cand.plan.values()) perCat[StoragePlanData.catOf(code)]++;
		Set<Long> chests = new HashSet<>();
		for (Dest d : dests) chests.add(d.pos().asLong());
		return new Preview(cand, perCat, chests, data.storage.revision, data.storage);
	}

	/**
	 * Installs a {@link #preview} (its plan, painted chests, fresh set, missing map and anchor; the settings stay the golem's)
	 * if the input/area anchor and the set of chests are unchanged since it was made. False otherwise (the area is not loaded,
	 * a chest came or went, the input or area was re-assigned, or paint/unpaint/replan/a setting changed the plan data since): the caller previews again.
	 */
	public static boolean apply(ServerLevel level, CopperGolem golem, Preview pv) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return false;
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null || !areaLoaded(level, box)) return false;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		Set<Long> now = new HashSet<>();
		for (Dest d : dests) now.add(d.pos().asLong());
		if (data.storage != pv.source() || data.storage.revision != pv.revision() || !now.equals(pv.chests()) || !Arrays.equals(anchorOf(data, in), pv.data().anchor)) return false;
		StoragePlanData sd = data.storage;
		StoragePlanData c = pv.data().copy();
		sd.plan = c.plan;
		sd.painted = c.painted;
		sd.fresh = c.fresh;
		sd.missing.clear();
		sd.missing.putAll(c.missing);
		sd.anchor = c.anchor;
		sd.owners.clear(); // a re-plan assigns the items anew
		GolemData.save(golem, data);
		touch(golem);
		return true;
	}

	/** How many of {@code positions} (either half of a double chest) are chests of the golem's area: one area scan for all. */
	public static int countPresent(ServerLevel level, CopperGolem golem, Collection<BlockPos> positions) {
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null) return 0;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		int n = 0;
		for (BlockPos p : positions) if (canonical(level, dests, p) != null) n++;
		return n;
	}

	/** Loads layout slot {@code slot} over the plan and paint (bumps the revision, so earlier previews are stale); false when the slot is empty. */
	public static boolean loadSlot(CopperGolem golem, int slot) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return false;
		if (!data.storage.loadSlot(slot)) return false;
		GolemData.save(golem, data);
		touch(golem);
		return true;
	}

	/** A change through this class: bumps the revision (so a {@link Preview} made before it is stale) and drops the caches. */
	private static void touch(CopperGolem golem) {
		StoragePlanData sd = GolemData.get(golem).storage;
		sd.revision++;
		sd.rebalanceAt = -1; // the plan changed: the item assignment is due again
		invalidate(golem);
	}

	/** Clears the cached {@link #get} view and {@link #misplacedStacks} count, so the next call reads the world again. */
	public static void invalidate(CopperGolem golem) {
		CACHE.remove(golem);
		MISPLACED.remove(golem);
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
		List<Block> detected = StorageBlocks.detect(chestsOf(level, dests, p -> ChestSorterLogic.otherHalf(level, p)), sd.fillOrder, sd.direction, sd.across);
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
				views.add(new ChestView(p, cat, sub, sd.painted.containsKey(p.asLong()), status(at.get(p.asLong()).container(), cat), isFresh, bl.unit().get(views.size())));
			}
			blocks.add(new BlockView(b, List.copyOf(views), bl.w(), bl.h(), bl.d(), bl.xLong(), bl.longSign(), bl.otherSign()));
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
		if (!SorterTeam.canEdit(golem, data)) return false;
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null || !areaLoaded(level, box)) return false;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		if (dests.isEmpty()) return false;
		planAll(level, data, in, dests);
		GolemData.save(golem, data);
		touch(golem);
		return true;
	}

	/** {@link #paint(ServerLevel, CopperGolem, Collection, int)} for one chest; false unless it painted. */
	public static boolean paint(ServerLevel level, CopperGolem golem, BlockPos pos, int cat) {
		return paint(level, golem, List.of(pos), cat) == EditResult.OK;
	}

	/**
	 * Paints chests (either half of a double chest each) with a category (never a sub-category: the golem assigns those); one
	 * area scan and one redistribution of the sub-categories for all. All or nothing: a position that is not a chest of the
	 * area gives {@code NOT_IN_AREA} and paints none.
	 */
	public static EditResult paint(ServerLevel level, CopperGolem golem, Collection<BlockPos> positions, int cat) {
		if (cat < 0 || cat > StorageCategories.OVERFLOW) return EditResult.BAD_CATEGORY;
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return EditResult.NOT_LOADED;
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null) return EditResult.NO_AREA;
		if (!areaLoaded(level, box)) return EditResult.NOT_LOADED;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		List<BlockPos> keys = new ArrayList<>();
		for (BlockPos pos : positions) {
			BlockPos key = canonical(level, dests, pos);
			if (key == null) return EditResult.NOT_IN_AREA;
			keys.add(key);
		}
		StoragePlanData sd = data.storage;
		Map<Integer, Integer> need = new TreeMap<>();
		for (BlockPos key : keys) {
			sd.painted.put(key.asLong(), cat);
			if (!sd.hasPlan()) continue;
			Integer old = sd.plan.get(key.asLong());
			sd.plan.put(key.asLong(), StoragePlanData.code(cat, 0));
			sd.fresh.remove(key.asLong());
			need.merge(cat, 1, Integer::sum);
			if (old != null && StoragePlanData.catOf(old) != cat) need.merge(StoragePlanData.catOf(old), 1, Integer::sum);
		}
		if (sd.hasPlan()) reassign(level, data, in, dests, need, p -> ChestSorterLogic.otherHalf(level, p));
		GolemData.save(golem, data);
		touch(golem);
		return EditResult.OK;
	}

	/** {@link #unpaint(ServerLevel, CopperGolem, Collection)} for one chest; false unless it unpainted. */
	public static boolean unpaint(ServerLevel level, CopperGolem golem, BlockPos pos) {
		return unpaint(level, golem, List.of(pos)) == EditResult.OK;
	}

	/** Removes the paint of chests (either half); they keep their category until the next re-plan. One area scan; all or nothing like {@link #paint(ServerLevel, CopperGolem, Collection, int)}. */
	public static EditResult unpaint(ServerLevel level, CopperGolem golem, Collection<BlockPos> positions) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return EditResult.NOT_LOADED;
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null) return EditResult.NO_AREA;
		if (!areaLoaded(level, box)) return EditResult.NOT_LOADED;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		List<BlockPos> keys = new ArrayList<>();
		for (BlockPos pos : positions) {
			BlockPos key = canonical(level, dests, pos);
			if (key == null) return EditResult.NOT_IN_AREA;
			keys.add(key);
		}
		for (BlockPos key : keys) data.storage.painted.remove(key.asLong());
		GolemData.save(golem, data);
		touch(golem);
		return EditResult.OK;
	}

	/** Sets the fill order and re-plans (false: the re-plan was refused, see {@link #replan}; the setting is stored anyway). */
	public static boolean setFillOrder(ServerLevel level, CopperGolem golem, FillOrder order) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return false;
		data.storage.fillOrder = order;
		data.storage.revision++;
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	/** Sets the walk direction and re-plans (false: the re-plan was refused, see {@link #replan}; the setting is stored anyway). */
	public static boolean setDirection(ServerLevel level, CopperGolem golem, StoragePlanData.Direction direction) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return false;
		data.storage.direction = direction;
		data.storage.revision++;
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	/** Sets across the wall (the end of each wall the chests are filled from, see {@link StoragePlanData#acrossFor}) and re-plans. */
	public static boolean setAcross(ServerLevel level, CopperGolem golem, StoragePlanData.Direction across) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return false;
		data.storage.across = across;
		data.storage.revision++;
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	/** Sets the spare fraction (0, 0.1, 0.2) and re-plans. */
	public static boolean setSpare(ServerLevel level, CopperGolem golem, float spare) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return false;
		data.storage.spare = spare;
		data.storage.revision++;
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	/** Sets even sorting and re-plans. */
	public static boolean setEven(ServerLevel level, CopperGolem golem, boolean even) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return false;
		data.storage.even = even;
		data.storage.revision++;
		GolemData.save(golem, data);
		return replan(level, golem);
	}

	/** Sets a category's size multiplier (0.5, 1, 2, 4) and re-plans. */
	public static boolean setMultiplier(ServerLevel level, CopperGolem golem, int cat, float multiplier) {
		GolemData data = GolemData.get(golem);
		if (!SorterTeam.canEdit(golem, data)) return false;
		data.storage.setMultiplier(cat, multiplier);
		data.storage.revision++;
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
		int before = sd.plan.hashCode() * 31 + sd.fresh.hashCode();
		syncInner(level, data, input, dests, allLoaded, now, otherHalf);
		sd = data.storage; // syncInner may have swapped in a copy
		if (before != sd.plan.hashCode() * 31 + sd.fresh.hashCode()) {
			sd.revision++; // the cached views are stale now
			sd.rebalanceAt = -1;
		}
		if (allLoaded && sd.hasPlan() && !dests.isEmpty() && (sd.rebalanceAt < 0 || now - sd.rebalanceAt >= REBALANCE_TICKS)) rebalance(level, sd, input, dests, now, AutoSorters.carriedAt(level, input));
	}

	/** Ticks between two re-balances of the item assignment (a plan change makes it due at once). */
	public static final long REBALANCE_TICKS = 1200;

	/**
	 * Re-balances the item assignment ({@link ItemAssign}): per sub-category, the measured stock of every exact item (items in the
	 * area's chests and the input chest, like the chest counts) gives the items with a big stock their own chests and packs the
	 * small ones together. Items the hall's golems carry count too. The earlier assignment is the hysteresis, so only a stock that crosses a threshold by a margin changes it.
	 */
	public static void rebalance(ServerLevel level, StoragePlanData sd, BlockPos input, List<Dest> dests, long now, List<ItemStack> carried) {
		Set<Long> present = new HashSet<>();
		Map<Long, Container> containers = new HashMap<>();
		double slots = 0;
		List<Container> all = new ArrayList<>();
		for (Dest d : dests) {
			present.add(d.pos().asLong());
			containers.put(d.pos().asLong(), d.container());
			all.add(d.container());
			slots += d.container().getContainerSize();
		}
		double perChest = slots / dests.size();
		Container in = TransporterLogic.containerAt(level, input);
		if (in != null) all.add(in);
		Map<net.minecraft.world.item.Item, Double> stacks = new LinkedHashMap<>();
		for (ItemStack st : carried) stacks.merge(st.getItem(), st.getCount() / (double) st.getMaxStackSize(), Double::sum); // stock in flight counts
		for (Container c : all) {
			for (int i = 0; i < c.getContainerSize(); i++) {
				ItemStack st = c.getItem(i);
				if (!st.isEmpty()) stacks.merge(st.getItem(), st.getCount() / (double) st.getMaxStackSize(), Double::sum);
			}
		}
		Map<Integer, List<ItemAssign.Entry>> items = new HashMap<>();
		for (Map.Entry<net.minecraft.world.item.Item, Double> e : stacks.entrySet()) {
			StorageCategories.Slot s = StorageCategories.classify(e.getKey().getDefaultInstance());
			items.computeIfAbsent(StorageCategories.flat(s.cat(), s.sub()), k -> new ArrayList<>())
				.add(new ItemAssign.Entry(itemKey(e.getKey()), e.getValue() / perChest, ItemGroups.firstGroup(e.getKey())));
		}
		Map<Integer, List<Long>> bySub = new LinkedHashMap<>();
		for (Map.Entry<Long, Integer> e : sd.plan.entrySet()) {
			if (!present.contains(e.getKey())) continue;
			bySub.computeIfAbsent(StorageCategories.flat(StoragePlanData.catOf(e.getValue()), StoragePlanData.subOf(e.getValue())), k -> new ArrayList<>()).add(e.getKey());
		}
		Map<Long, List<String>> next = new LinkedHashMap<>();
		for (Map.Entry<Integer, List<Long>> e : bySub.entrySet()) {
			next.putAll(ItemAssign.assign(e.getValue(), items.getOrDefault(e.getKey(), List.of()), sd.owners, (c, k) -> {
				Container ch = containers.get(c);
				net.minecraft.world.item.Item it = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(k));
				return ch == null ? 0 : ChestContents.count(ch, it);
			}));
		}
		sd.rebalanceAt = now;
		if (!next.equals(sd.owners)) {
			sd.owners = next;
			sd.revision++; // the cached misplaced count is stale
		}
	}

	/** The registry id of an item as the assignment key. */
	public static String itemKey(net.minecraft.world.item.Item item) {
		return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
	}

	private static void syncInner(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, boolean allLoaded, long now, Function<BlockPos, BlockPos> otherHalf) {
		StoragePlanData sd = data.storage;
		long[] anchor = anchorOf(data, input);
		if (sd.anchor != null && !Arrays.equals(sd.anchor, anchor)) { // input or area re-assigned: the old plan is for another hall (paint stays where chests match)
			StoragePlanData own = sd.copy(); // copy on write: the old object may be a hall team's shared plan, never clear it in place
			own.revision = sd.revision + 1;
			data.storage = own;
			sd = own;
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

	private static double[] weights(ServerLevel level, StoragePlanData sd, BlockPos input, List<Dest> dests) {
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
		return StoragePlanner.weights(sd.multipliers, measured);
	}

	private static void planAll(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests) {
		planAll(level, data, input, dests, p -> ChestSorterLogic.otherHalf(level, p));
	}

	private static void planAll(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, Function<BlockPos, BlockPos> otherHalf) {
		planInto(level, data, data.storage, input, dests, otherHalf);
	}

	/** Plans into {@code sd} (the golem's own data, or a copy for {@link #preview}); {@code data} gives the anchor. */
	private static void planInto(ServerLevel level, GolemData data, StoragePlanData sd, BlockPos input, List<Dest> dests, Function<BlockPos, BlockPos> otherHalf) {
		List<Block> blocks = StorageBlocks.detect(chestsOf(level, dests, otherHalf), sd.fillOrder, sd.direction, sd.across);
		Set<Long> present = new HashSet<>();
		for (Dest d : dests) present.add(d.pos().asLong());
		sd.painted.keySet().retainAll(present);
		StoragePlanner.Result r = StoragePlanner.plan(blocks, sd.painted, weights(level, sd, input, dests), sd.spare, sd.even);
		sd.plan = new LinkedHashMap<>(r.plan());
		sd.owners.clear(); // a new plan assigns the items anew (no hysteresis from the old layout)
		sd.rebalanceAt = -1;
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
		List<Block> blocks = StorageBlocks.detect(chestsOf(level, dests, otherHalf), sd.fillOrder, sd.direction, sd.across);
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
		List<Block> blocks = StorageBlocks.detect(chestsOf(level, dests, otherHalf), sd.fillOrder, sd.direction, sd.across);
		List<BlockPos> order = new ArrayList<>();
		for (Block b : blocks) order.addAll(b.chests());
		for (BlockPos p : order) if (sd.plan.putIfAbsent(p.asLong(), StoragePlanData.code(StorageCategories.OVERFLOW, 0)) == null) sd.fresh.add(p.asLong());
		if (!need.isEmpty()) {
			double[] w = weights(level, data.storage, input, dests);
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
	 * Where {@code stack} may go in planned mode, best tier first (see {@link #tierOf}): chests of its (category, sub-category)
	 * that are its own, then shared chests assigned to it, then free ones, then chests that belong to another item; else other
	 * chests of its category with room (spill); else Overflow chests with room (chests not in the plan count as Overflow); else
	 * none (it stays in the input chest). Within the tier, chests already holding the item win; the caller picks the nearest.
	 * The tier is chosen by classification first, room is only asked for the chests of a tier.
	 */
	public static List<Dest> targets(List<Dest> dests, ItemStack stack, GolemData data) {
		return targets(dests, stack, data, null);
	}

	/** {@link #targets(List, ItemStack, GolemData)} never answering the chest at {@code skip} (null: none). */
	public static List<Dest> targets(List<Dest> dests, ItemStack stack, GolemData data, @Nullable BlockPos skip) {
		StorageCategories.Slot s = StorageCategories.classify(stack);
		String key = itemKey(stack.getItem());
		List<List<Dest>> tiers = new ArrayList<>();
		for (int i = 0; i < TIERS; i++) tiers.add(new ArrayList<>());
		for (Dest d : dests) {
			if (skip != null && d.pos().equals(skip)) continue;
			int t = tierOf(data.storage, d.pos(), s, key);
			if (t >= 0) tiers.get(t).add(d);
		}
		for (List<Dest> tier : tiers) {
			List<Dest> ok = new ArrayList<>();
			for (Dest d : tier) if (TransporterLogic.roomFor(d.container(), stack, ChestSorterLogic.store(data, d.container())) > 0) ok.add(d);
			if (ok.isEmpty()) continue;
			List<Dest> holding = new ArrayList<>();
			for (Dest d : ok) if (d.known().contains(stack.getItem())) holding.add(d);
			if (holding.size() > 1) { // the chest that holds the most of the item first (ties keep plan order): an item is gathered, not spread
				Map<Dest, Integer> held = new java.util.IdentityHashMap<>();
				for (Dest d : holding) held.put(d, ChestContents.count(d.container(), stack.getItem()));
				holding.sort((a, b) -> Integer.compare(held.get(b), held.get(a)));
			}
			return holding.isEmpty() ? ok : holding;
		}
		return List.of();
	}

	/** Tiers of {@link #tierOf}: own, shared (assigned), free, another item's own, category spill, Overflow. */
	static final int TIERS = 6;

	/**
	 * The placement tier of the chest at {@code pos} for an item of class {@code s} with registry id {@code key}: 0 its own
	 * chest, 1 a shared chest it is assigned to, 2 a free chest of its sub-category (or a shared chest of other small items),
	 * 3 a chest of its sub-category that belongs to another item alone, 4 another chest of its category, 5 an Overflow chest
	 * (also chests not in the plan); -1 a chest of another category (never a target). Without an assignment (a plan with no
	 * {@code owners}) every chest of the sub-category is tier 2, the earlier behaviour.
	 */
	static int tierOf(StoragePlanData sd, BlockPos pos, StorageCategories.Slot s, String key) {
		Integer code = sd.plan.get(pos.asLong());
		int cat = code == null ? StorageCategories.OVERFLOW : StoragePlanData.catOf(code);
		int sub = code == null ? 0 : StoragePlanData.subOf(code);
		if (cat == s.cat() && sub == s.sub()) {
			List<String> own = sd.owners.get(pos.asLong());
			if (own == null || own.isEmpty()) return 2;
			boolean otherOwn = false;
			for (String e : own) {
				int m = ItemAssign.match(e, key);
				if (m != 0) return m == 2 ? 1 : 0;
				if (!ItemAssign.shared(e)) otherOwn = true;
			}
			return otherOwn ? 3 : 2;
		}
		if (cat == s.cat()) return 4;
		return cat == StorageCategories.OVERFLOW ? 5 : -1;
	}
}

package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic.Dest;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Block;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Chest;
import com.coppergolemsrevamped.profession.cleaner.CleanerLogic;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiPredicate;

import net.minecraft.core.BlockPos;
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

	public enum Status { SORTED, WRONG, EMPTY }

	/** One chest: category and sub-category (indexes into {@link StorageCategories#ALL}), painted flag and content status. */
	public record ChestView(BlockPos pos, int cat, int sub, boolean painted, Status status) {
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
	 * @param newChestCount chests in the area that are not in the plan (they act as Overflow until re-planned)
	 * @param unplaced sub-categories that got no chest because the chests did not suffice
	 */
	public record View(boolean planned, List<BlockView> blocks, int newChestCount, List<StorageCategories.Slot> unplaced) {}

	// -- public API -------------------------------------------------------------------------------------------------

	/** The golem's plan as the UI shows it. Empty blocks when the golem has no input chest or area. */
	public static View get(ServerLevel level, CopperGolem golem) {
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
		List<Block> detected = StorageBlocks.detect(chestsOf(level, dests), in, sd.fillOrder);
		int fresh = 0;
		int[] perSub = new int[StorageCategories.FLAT_COUNT];
		for (int b = 0; b < detected.size(); b++) {
			Block bl = detected.get(b);
			List<ChestView> views = new ArrayList<>();
			for (BlockPos p : bl.chests()) {
				Integer code = sd.plan.get(p.asLong());
				if (planned && code == null) fresh++;
				int cat = code == null ? StorageCategories.OVERFLOW : StoragePlanData.catOf(code);
				int sub = code == null ? 0 : StoragePlanData.subOf(code);
				perSub[StorageCategories.flat(cat, sub)]++;
				views.add(new ChestView(p, cat, sub, sd.painted.containsKey(p.asLong()), status(at.get(p.asLong()).container(), cat)));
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
		return true;
	}

	/** Paints a chest with a category (never a sub-category: the golem assigns those). The category's sub-categories are redistributed. */
	public static boolean paint(ServerLevel level, CopperGolem golem, BlockPos pos, int cat) {
		if (cat < 0 || cat > StorageCategories.OVERFLOW) return false;
		GolemData data = GolemData.get(golem);
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		if (in == null || box == null) return false;
		List<Dest> dests = ChestSorterLogic.destinations(level, box, in, data);
		boolean known = false;
		for (Dest d : dests) known |= d.pos().equals(pos);
		if (!known) return false;
		StoragePlanData sd = data.storage;
		sd.painted.put(pos.asLong(), cat);
		if (sd.hasPlan()) {
			Integer old = sd.plan.get(pos.asLong());
			sd.plan.put(pos.asLong(), StoragePlanData.code(cat, 0));
			Map<Integer, Integer> need = new TreeMap<>();
			need.put(cat, 1);
			if (old != null && StoragePlanData.catOf(old) != cat) need.put(StoragePlanData.catOf(old), 1);
			reassign(level, data, in, dests, need);
		}
		GolemData.save(golem, data);
		return true;
	}

	/** Removes the paint of a chest; it keeps its category until the next re-plan. */
	public static void unpaint(CopperGolem golem, BlockPos pos) {
		GolemData data = GolemData.get(golem);
		data.storage.painted.remove(pos.asLong());
		GolemData.save(golem, data);
	}

	// -- guards -----------------------------------------------------------------------------------------------------

	/** True when every chunk overlapping {@code box} is loaded according to {@code loaded(chunkX, chunkZ)}. */
	public static boolean allChunksLoaded(AABB box, BiPredicate<Integer, Integer> loaded) {
		for (int cx = Mth.floor(box.minX) >> 4; cx <= Mth.floor(box.maxX - 1e-6) >> 4; cx++) {
			for (int cz = Mth.floor(box.minZ) >> 4; cz <= Mth.floor(box.maxZ - 1e-6) >> 4; cz++) if (!loaded.test(cx, cz)) return false;
		}
		return true;
	}

	public static boolean areaLoaded(ServerLevel level, AABB box) {
		return allChunksLoaded(box, (cx, cz) -> level.getChunkSource().getChunkNow(cx, cz) != null);
	}

	// -- keeping the plan in step with the area ---------------------------------------------------------------------

	/**
	 * Called by {@link ChestSorterLogic#destinations} when Auto sort is on: creates the plan when there is none, and
	 * re-plans the categories of chests that are gone. Only acts when every chunk of the area is loaded: with part of it
	 * unloaded the chests there are merely not seen, so the plan stays as it is.
	 */
	static void sync(ServerLevel level, GolemData data, BlockPos input, AABB box, List<Dest> dests) {
		syncCore(level, data, input, dests, areaLoaded(level, box));
	}

	/** {@link #sync} with the loaded check made by the caller (public so tests can force "not loaded"). */
	public static void syncCore(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, boolean allLoaded) {
		if (!allLoaded) return;
		StoragePlanData sd = data.storage;
		if (!sd.hasPlan()) {
			if (!dests.isEmpty()) planAll(level, data, input, dests);
			return;
		}
		Set<Long> present = new HashSet<>();
		for (Dest d : dests) present.add(d.pos().asLong());
		Map<Integer, Integer> gone = new TreeMap<>();
		for (Map.Entry<Long, Integer> e : sd.plan.entrySet()) if (!present.contains(e.getKey())) gone.merge(StoragePlanData.catOf(e.getValue()), 1, Integer::sum);
		if (gone.isEmpty()) return; // growth: chests not in the plan act as Overflow, see ChestSorterLogic targets
		sd.plan.keySet().removeIf(k -> !present.contains(k));
		sd.painted.keySet().removeIf(k -> !present.contains(k));
		gone.remove(StorageCategories.OVERFLOW);
		reassign(level, data, input, dests, gone);
	}

	private static List<Chest> chestsOf(ServerLevel level, List<Dest> dests) {
		List<Chest> out = new ArrayList<>();
		for (Dest d : dests) out.add(new Chest(d.pos(), ChestSorterLogic.otherHalf(level, d.pos())));
		return out;
	}

	private static double[] weights(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests) {
		double[] stacks = new double[StorageCategories.FLAT_COUNT];
		List<Container> all = new ArrayList<>();
		for (Dest d : dests) all.add(d.container());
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
		for (int i = 0; i < stacks.length; i++) measured[i] = StoragePlanner.measuredChests(stacks[i]);
		return StoragePlanner.weights(data.storage.multipliers, measured);
	}

	private static void planAll(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests) {
		StoragePlanData sd = data.storage;
		List<Block> blocks = StorageBlocks.detect(chestsOf(level, dests), input, sd.fillOrder);
		Set<Long> present = new HashSet<>();
		for (Dest d : dests) present.add(d.pos().asLong());
		sd.painted.keySet().retainAll(present);
		StoragePlanner.Result r = StoragePlanner.plan(blocks, sd.painted, weights(level, data, input, dests), sd.spare, sd.even);
		sd.plan = new LinkedHashMap<>(r.plan());
	}

	/**
	 * Re-plans only the categories in {@code need} (category to chests wanted if it has none): their chests (painted ones
	 * included) are split among the sub-categories again; a category with no chest takes Overflow chests, first in order.
	 * Chests of the area that are not in the plan join it as Overflow first.
	 */
	private static void reassign(ServerLevel level, GolemData data, BlockPos input, List<Dest> dests, Map<Integer, Integer> need) {
		StoragePlanData sd = data.storage;
		List<Block> blocks = StorageBlocks.detect(chestsOf(level, dests), input, sd.fillOrder);
		List<BlockPos> order = new ArrayList<>();
		for (Block b : blocks) order.addAll(b.chests());
		for (BlockPos p : order) sd.plan.putIfAbsent(p.asLong(), StoragePlanData.code(StorageCategories.OVERFLOW, 0));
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
		}
		Map<Long, Integer> ordered = new LinkedHashMap<>();
		for (BlockPos p : order) ordered.put(p.asLong(), sd.plan.get(p.asLong()));
		sd.plan = ordered;
	}

	private static Status status(Container c, int cat) {
		boolean any = false;
		for (int i = 0; i < c.getContainerSize(); i++) {
			ItemStack st = c.getItem(i);
			if (st.isEmpty()) continue;
			any = true;
			if (StorageCategories.classify(st).cat() != cat) return Status.WRONG;
		}
		return any ? Status.SORTED : Status.EMPTY;
	}

	// -- placement --------------------------------------------------------------------------------------------------

	/**
	 * Where {@code stack} may go in planned mode: planned chests of its (category, sub-category) with room; else other
	 * chests of its category with room (spill); else Overflow chests with room (chests not in the plan count as Overflow);
	 * else none (it stays in the input chest). Within the tier, chests already holding the item win; the caller picks the nearest.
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
			if (TransporterLogic.roomFor(d.container(), stack, ChestSorterLogic.store(data, d.container())) <= 0) continue;
			if (cat == s.cat() && sub == s.sub()) exact.add(d);
			else if (cat == s.cat()) spill.add(d);
			else if (cat == StorageCategories.OVERFLOW) over.add(d);
		}
		List<Dest> tier = !exact.isEmpty() ? exact : !spill.isEmpty() ? spill : over;
		List<Dest> holding = new ArrayList<>();
		for (Dest d : tier) if (d.known().contains(stack.getItem())) holding.add(d);
		return holding.isEmpty() ? tier : holding;
	}
}

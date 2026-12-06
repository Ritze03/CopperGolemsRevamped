package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.StoragePlanData;
import com.coppergolemsrevamped.profession.chest_sorter.StorageBlocks.Block;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;

/**
 * The pure plan algorithm (superdoc/features/storage-plan.md, Plan): chest positions in, a category and sub-category per
 * chest out. No level access, so it is unit-testable.
 */
public final class StoragePlanner {
	private StoragePlanner() {}

	/** Items per chest: 27 slots of 64. */
	public static final int CHEST_ITEMS = 27 * 64;

	/**
	 * A plan: chest position to entry code ({@link StoragePlanData#code}) in plan order (block order, fill order), and the
	 * flat sub-category indexes that got no chest because the chests did not suffice.
	 */
	public record Result(Map<Long, Integer> plan, List<Integer> unplaced) {}

	/**
	 * Sub-category weights (flat, {@link StorageCategories#flat}): {@code max(default weight x category multiplier,
	 * measured)}, where {@code measured} is the number of chests the items already stored of it fill
	 * ({@link #measuredChests}). So a hall that already holds a lot of one thing plans enough chests for it.
	 */
	public static double[] weights(float[] multipliers, double[] measured) {
		double[] w = new double[StorageCategories.FLAT_COUNT];
		for (int c = 0; c < StorageCategories.ALL.size(); c++) {
			float mult = c < multipliers.length ? multipliers[c] : 1f;
			List<StorageCategories.Sub> subs = StorageCategories.ALL.get(c).subs();
			for (int j = 0; j < subs.size(); j++) {
				int f = StorageCategories.flat(c, j);
				w[f] = Math.max(subs.get(j).weight() * mult, measured == null ? 0 : measured[f]);
			}
		}
		return w;
	}

	/** Chests worth of {@code stackEquivalents} full stacks: {@code ceil(stacks / slotsPerChest)} (27 for a single chest; the caller passes the average, so double chests count 54). */
	public static double measuredChests(double stackEquivalents, double slotsPerChest) {
		return Math.ceil(stackEquivalents / Math.max(1, slotsPerChest));
	}

	/** {@code total} split over {@code w} proportionally by the largest remainder method (ties: lower index). */
	static int[] shares(int total, double[] w) {
		int n = w.length;
		int[] out = new int[n];
		double sum = 0;
		for (double x : w) sum += x;
		if (total <= 0 || n == 0 || sum <= 0) {
			if (total > 0 && n > 0) out[0] = total;
			return out;
		}
		double[] frac = new double[n];
		int used = 0;
		for (int i = 0; i < n; i++) {
			double exact = total * w[i] / sum;
			out[i] = (int) Math.floor(exact);
			frac[i] = exact - out[i];
			used += out[i];
		}
		Integer[] idx = new Integer[n];
		for (int i = 0; i < n; i++) idx[i] = i;
		Arrays.sort(idx, (a, b) -> frac[a] != frac[b] ? Double.compare(frac[b], frac[a]) : Integer.compare(a, b));
		for (int k = 0; used < total; k++, used++) out[idx[k % n]]++;
		return out;
	}

	/** Chest count per sub of {@code cat} when it owns {@code m} chests: each at least 1, the rest by weight; with fewer chests than subs the first {@code m} subs get one. */
	static int[] subCounts(int cat, int m, double[] weights) {
		List<StorageCategories.Sub> subs = StorageCategories.ALL.get(cat).subs();
		int k = subs.size();
		int[] out = new int[k];
		if (m < k) { // not enough chests: the heaviest subs get one each (ties: table order), the others spill into them at placement
			Integer[] idx = new Integer[k];
			for (int j = 0; j < k; j++) idx[j] = j;
			Arrays.sort(idx, (a, b) -> weights[StorageCategories.flat(cat, a)] != weights[StorageCategories.flat(cat, b)]
				? Double.compare(weights[StorageCategories.flat(cat, b)], weights[StorageCategories.flat(cat, a)]) : Integer.compare(a, b));
			for (int j = 0; j < m; j++) out[idx[j]] = 1;
			return out;
		}
		double[] w = new double[k];
		for (int j = 0; j < k; j++) w[j] = weights[StorageCategories.flat(cat, j)];
		int[] extra = shares(m - k, w);
		for (int j = 0; j < k; j++) out[j] = 1 + extra[j];
		return out;
	}

	/**
	 * Splits the chests of one category (in order) among its sub-categories in contiguous runs in table order; puts the
	 * result into {@code into} as entry codes.
	 */
	public static void splitSubs(int cat, List<BlockPos> chests, double[] weights, Map<Long, Integer> into) {
		int[] counts = subCounts(cat, chests.size(), weights);
		int p = 0;
		for (int j = 0; j < counts.length; j++) {
			for (int k = 0; k < counts[j] && p < chests.size(); k++) into.put(chests.get(p++).asLong(), StoragePlanData.code(cat, j));
		}
	}

	/** {@code seg}: the walk segment (a new one starts at each {@link Block#restart()} block). */
	private record Seq(BlockPos pos, int block, int unit, int seg) {}

	/** The packing result: owner category per unpainted chest of the sequence (-1: nobody, becomes Overflow) and whether every category got all it wanted. */
	private record Pack(int[] owner, boolean fits) {}

	/**
	 * Packs {@code counts} (chests per non-Overflow category, table order) into the sequence: a category that does not fit
	 * in the rest of the current block starts at the next block when it fits in one block or the rest is tiny
	 * ({@code < min(4, count / 3)}), the skipped chests going to the previous category. Likewise a category that does not fit
	 * in the rest of the current walk segment starts after the walk's jump back ({@link Block#restart()}), so no category
	 * lies on both sides of the input. With {@code even}, a category
	 * also takes the rest of the row (column) its last chest is in. It fits when every category got its chests and
	 * {@code reserve} chests are left over (the spare).
	 */
	private static Pack pack(List<Seq> seq, int[] counts, boolean even, int reserve) {
		int n = seq.size();
		int[] owner = new int[n];
		Arrays.fill(owner, -1);
		int[] blockSize = new int[(n == 0 ? 0 : seq.get(n - 1).block()) + 1];
		for (Seq s : seq) blockSize[s.block()]++;
		int biggest = 0;
		for (int b : blockSize) biggest = Math.max(biggest, b);
		int lim = Math.max(0, n - reserve); // the last `reserve` chests are never handed out
		int p = 0;
		int prev = -1;
		boolean fits = true;
		for (int r = 0; r < counts.length; r++) {
			int cat = StorageCategories.ORDER[r]; // importance order, not id order
			int want = counts[cat];
			if (want <= 0) continue;
			if (p >= lim) {
				fits = false;
				continue;
			}
			// a category that does not fit before the walk jumps back starts after the jump (skipped chests: previous category)
			int restSeg = 0;
			while (p + restSeg < n && seq.get(p + restSeg).seg() == seq.get(p).seg()) restSeg++;
			boolean atSegStart = p == 0 || seq.get(p - 1).seg() != seq.get(p).seg();
			if (!atSegStart && want > restSeg && p + restSeg < lim) {
				for (int k = 0; k < restSeg; k++) owner[p + k] = prev;
				p += restSeg;
			}
			boolean atStart = p == 0 || seq.get(p - 1).block() != seq.get(p).block();
			int rest = 0;
			while (p + rest < n && seq.get(p + rest).block() == seq.get(p).block()) rest++;
			if (!atStart && want > rest && (want <= biggest || rest < Math.min(4, want / 3.0))) {
				rest = Math.min(rest, lim - p);
				for (int k = 0; k < rest; k++) owner[p + k] = prev;
				p += rest;
				if (p >= lim) {
					fits = false;
					continue;
				}
			}
			int take = Math.min(want, lim - p);
			for (int k = 0; k < take; k++) owner[p + k] = cat;
			p += take;
			if (take < want) fits = false;
			if (even && take > 0) {
				Seq last = seq.get(p - 1);
				while (p < lim && seq.get(p).block() == last.block() && seq.get(p).unit() == last.unit()) owner[p++] = cat;
			}
			prev = cat;
		}
		return new Pack(owner, fits);
	}

	private static int[] categoryCounts(double[] catW, int[] paintedPer, int extra, int pct, boolean perCategory) {
		int cats = catW.length;
		int[] counts = new int[cats];
		int[] sh = StoragePlanner.shares(extra * pct / 100, catW);
		for (int cat = 0; cat < cats; cat++) counts[cat] = Math.max(0, 1 + sh[cat] - paintedPer[cat]);
		return counts;
	}

	/**
	 * Tries the extra share from 100% down in 5% steps; returns the first packing that fits, null when none does.
	 * {@code perCategory}: {@code w} shares are per category (a hall smaller than the number of subs), else per sub.
	 */
	private static Pack attempt(List<Seq> seq, double[] shareW, double[][] w, int[] paintedPer, int extra, boolean even, int reserve, boolean perCategory) {
		int cats = w.length;
		for (int pct = 100; pct >= 0; pct -= 5) {
			int[] counts;
			if (perCategory) {
				counts = categoryCounts(shareW, paintedPer, extra, pct, true);
			} else {
				int[] sub = shares(extra * pct / 100, shareW);
				counts = new int[cats];
				for (int cat = 0; cat < cats; cat++) {
					int n = 0;
					for (int j = 0; j < w[cat].length; j++) n += 1 + sub[StorageCategories.flat(cat, j)];
					counts[cat] = Math.max(0, n - paintedPer[cat]);
				}
			}
			Pack p = pack(seq, counts, even, Math.min(seq.size(), reserve));
			if (p.fits()) return p;
		}
		return null;
	}

	/**
	 * Plans a whole hall.
	 *
	 * @param blocks ordered blocks with ordered chests ({@link StorageBlocks#detect})
	 * @param painted chest position to category the player painted; stays in that category
	 * @param weights flat sub-category weights ({@link #weights})
	 * @param spare fraction of the chests kept free (they end up as Overflow)
	 * @param even categories end on a full row (column) of their block
	 */
	public static Result plan(List<Block> blocks, Map<Long, Integer> painted, double[] weights, double spare, boolean even) {
		List<BlockPos> all = new ArrayList<>();
		List<Seq> seq = new ArrayList<>(); // the unpainted chests, block by block
		Map<Long, Integer> order = new HashMap<>();
		int seg = 0;
		for (int b = 0; b < blocks.size(); b++) {
			Block bl = blocks.get(b);
			if (bl.restart()) seg++;
			for (int i = 0; i < bl.chests().size(); i++) {
				BlockPos p = bl.chests().get(i);
				order.put(p.asLong(), all.size());
				all.add(p);
				if (!painted.containsKey(p.asLong())) seq.add(new Seq(p, b, bl.unit().get(i), seg));
			}
		}
		int c = all.size();
		int cats = StorageCategories.OVERFLOW;
		int[] paintedPer = new int[cats + 1];
		for (BlockPos p : all) {
			Integer pc = painted.get(p.asLong());
			if (pc != null && pc >= 0 && pc <= cats) paintedPer[pc]++;
		}
		int minimum = 0; // one chest per non-Overflow sub-category
		double[][] w = new double[cats][];
		for (int cat = 0; cat < cats; cat++) {
			int k = StorageCategories.ALL.get(cat).subs().size();
			minimum += k;
			w[cat] = new double[k];
			for (int j = 0; j < k; j++) w[cat][j] = weights[StorageCategories.flat(cat, j)];
		}
		int spareChests = (int) Math.floor(c * spare);
		int target = c - spareChests;
		double[] flatW = new double[StorageCategories.FLAT_COUNT - 1];
		System.arraycopy(weights, 0, flatW, 0, flatW.length);
		double[] catW = new double[cats];
		for (int cat = 0; cat < cats; cat++) for (double x : w[cat]) catW[cat] += x;
		// 1) one chest per sub plus the weighted rest; 2) the same without even sorting; 3) too small a hall (fewer chests than
		// subs): plan per category (each at least one chest, Overflow keeps at least one), the subs split inside, uncovered subs spill
		Pack best = null;
		if (target >= minimum) {
			best = attempt(seq, flatW, w, paintedPer, target - minimum, even, spareChests, false);
			if (best == null && even) best = attempt(seq, flatW, w, paintedPer, target - minimum, false, spareChests, false);
		}
		if (best == null) {
			int reserve = Math.max(1, spareChests);
			int avail = Math.max(0, Math.min(seq.size(), c) - reserve);
			best = attempt(seq, catW, w, paintedPer, Math.max(0, avail - cats), even, reserve, true);
			if (best == null && even) best = attempt(seq, catW, w, paintedPer, Math.max(0, avail - cats), false, reserve, true);
			if (best == null) best = pack(seq, categoryCounts(catW, paintedPer, Math.min(cats, avail), 0, true), false, reserve);
		}
		// chests per category, in plan order
		List<List<BlockPos>> perCat = new ArrayList<>();
		for (int i = 0; i <= cats; i++) perCat.add(new ArrayList<>());
		for (BlockPos p : all) {
			Integer pc = painted.get(p.asLong());
			if (pc != null && pc >= 0 && pc <= cats) perCat.get(pc).add(p);
		}
		for (int i = 0; i < seq.size(); i++) {
			int o = best == null ? -1 : best.owner()[i];
			perCat.get(o < 0 ? cats : o).add(seq.get(i).pos());
		}
		Map<Long, Integer> byPos = new HashMap<>();
		List<Integer> unplaced = new ArrayList<>();
		for (int cat = 0; cat <= cats; cat++) {
			List<BlockPos> chests = perCat.get(cat);
			chests.sort((x, y) -> Integer.compare(order.get(x.asLong()), order.get(y.asLong())));
			splitSubs(cat, chests, weights, byPos);
			if (cat < cats) {
				int[] counts = subCounts(cat, chests.size(), weights);
				for (int j = 0; j < counts.length; j++) if (counts[j] == 0) unplaced.add(StorageCategories.flat(cat, j));
			}
		}
		Map<Long, Integer> plan = new LinkedHashMap<>();
		for (BlockPos p : all) plan.put(p.asLong(), byPos.get(p.asLong()));
		return new Result(plan, unplaced);
	}
}

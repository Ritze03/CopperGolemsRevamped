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

	/** Chests worth of {@code items} stack-equivalents (a full stack of any item counts as 64 items): {@code ceil(items / (27 * 64))}. */
	public static double measuredChests(double stackEquivalents) {
		return Math.ceil(stackEquivalents * 64 / CHEST_ITEMS);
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
		if (m < k) {
			for (int j = 0; j < m; j++) out[j] = 1;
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

	private record Seq(BlockPos pos, int block, int unit) {}

	/** The packing result: owner category per unpainted chest of the sequence (-1: nobody, becomes Overflow) and whether every category got all it wanted. */
	private record Pack(int[] owner, boolean fits) {}

	/**
	 * Packs {@code counts} (chests per non-Overflow category, table order) into the sequence: a category that does not fit
	 * in the rest of the current block starts at the next block when it fits in one block or the rest is tiny
	 * ({@code < min(4, count / 3)}), the skipped chests going to the previous category. With {@code even}, a category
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
		int p = 0;
		int prev = -1;
		boolean fits = true;
		for (int cat = 0; cat < counts.length; cat++) {
			int want = counts[cat];
			if (want <= 0) continue;
			if (p >= n) {
				fits = false;
				continue;
			}
			boolean atStart = p == 0 || seq.get(p - 1).block() != seq.get(p).block();
			int rest = 0;
			while (p + rest < n && seq.get(p + rest).block() == seq.get(p).block()) rest++;
			if (!atStart && want > rest && (want <= biggest || rest < Math.min(4, want / 3.0))) {
				for (int k = 0; k < rest; k++) owner[p + k] = prev;
				p += rest;
				if (p >= n) {
					fits = false;
					continue;
				}
			}
			int take = Math.min(want, n - p);
			for (int k = 0; k < take; k++) owner[p + k] = cat;
			p += take;
			if (take < want) fits = false;
			if (even && take > 0) {
				Seq last = seq.get(p - 1);
				while (p < n && seq.get(p).block() == last.block() && seq.get(p).unit() == last.unit()) owner[p++] = cat;
			}
			prev = cat;
		}
		return new Pack(owner, fits && n - p >= reserve);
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
		for (int b = 0; b < blocks.size(); b++) {
			Block bl = blocks.get(b);
			for (int i = 0; i < bl.chests().size(); i++) {
				BlockPos p = bl.chests().get(i);
				order.put(p.asLong(), all.size());
				all.add(p);
				if (!painted.containsKey(p.asLong())) seq.add(new Seq(p, b, bl.unit().get(i)));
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
		int target = c - (int) Math.floor(c * spare);
		int extra = Math.max(0, target - minimum);
		double[] flatW = new double[StorageCategories.FLAT_COUNT - 1];
		System.arraycopy(weights, 0, flatW, 0, flatW.length);
		Pack best = null;
		for (int pct = 100; pct >= 0; pct -= 5) {
			int[] sub = shares(extra * pct / 100, flatW);
			int[] counts = new int[cats];
			for (int cat = 0; cat < cats; cat++) {
				int n = 0;
				for (int j = 0; j < w[cat].length; j++) n += 1 + sub[StorageCategories.flat(cat, j)];
				counts[cat] = Math.max(0, n - paintedPer[cat]);
			}
			best = pack(seq, counts, even, Math.min(seq.size(), (int) Math.floor(c * spare)));
			if (best.fits()) break;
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

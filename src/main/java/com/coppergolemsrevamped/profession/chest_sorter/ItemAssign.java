package com.coppergolemsrevamped.profession.chest_sorter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One item per chest (superdoc/features/storage-plan.md, "One item per chest"): inside one sub-category's chests, every exact
 * item with a big stock gets its own chest(s), sized by its stock; the small ones share the remaining chests, related items
 * together. Pure: chest ids and measured amounts in, an assignment out, so it is unit-testable and never touches the level.
 * <p>
 * An assignment maps a chest to entry strings: {@code key} = the chest belongs to that item alone, {@code ~key} = a shared
 * chest the item is packed into. A chest with no entry is free (any item of the sub-category may use it).
 */
public final class ItemAssign {
	private ItemAssign() {}

	/** An item with at least this many chests of stock (stacks / stacks per chest) gets its own chest(s). */
	public static final double OWN = 0.5;
	/** An item that already has its own chest keeps it until its stock falls under this (hysteresis: no flip-flop at {@link #OWN}). */
	public static final double KEEP = 0.35;
	/** A chest of a shared group is "full" at this much stock (the next small item goes to a related or emptier chest). */
	public static final double SHARED_CAP = 1.0;
	/** An item keeps its count of own chests while the stock-proportional share stays within this of it. */
	public static final double COUNT_MARGIN = 0.75;

	/** A measured item: registry id, stock in chests, and the relatedness group (items with the same group are packed together; sort key). */
	public record Entry(String key, double units, int group) {}

	public static boolean shared(String entry) {
		return entry.startsWith("~");
	}

	public static String key(String entry) {
		return shared(entry) ? entry.substring(1) : entry;
	}

	/** 0 = {@code entry} is not about {@code key}, 1 = the item's own chest, 2 = a shared chest it is packed into (no substring made). */
	public static int match(String entry, String key) {
		int n = key.length();
		if (entry.length() == n) return entry.equals(key) ? 1 : 0;
		return entry.length() == n + 1 && entry.charAt(0) == '~' && entry.regionMatches(1, key, 0, n) ? 2 : 0;
	}

	/**
	 * Marker entry {@code ~#k} on a shared chest that is kept free for small items that may come back; k = assignments it
	 * still survives. Why: a stray small item appearing and disappearing would otherwise take a chest from the biggest item
	 * and give it back every round.
	 */
	static final String MARK = "~#";
	public static final int RESERVE_ROUNDS = 5;

	/**
	 * @param chests the sub-category's chests in plan order (front first)
	 * @param items measured items of the sub-category (stock 0 or less is ignored)
	 * @param prev the earlier assignment (any chests); its own chests give the hysteresis, its shared chests keep small items put
	 */
	public static Map<Long, List<String>> assign(List<Long> chests, List<Entry> items, Map<Long, List<String>> prev) {
		return assign(chests, items, prev, (c, k) -> 0);
	}

	/** Own chests an item keeps while its stock stays above (chests - 1 - this): no flip between k and k+1 chests at an integer stock. */
	public static final double CAP_MARGIN = 0.25;

	/** As above; {@code held} says how many items of a key a chest holds: when an item gives chests back, it keeps the ones holding the most. */
	public static Map<Long, List<String>> assign(List<Long> chests, List<Entry> items, Map<Long, List<String>> prev, java.util.function.ToDoubleBiFunction<Long, String> held) {
		Map<Long, List<String>> out = new LinkedHashMap<>();
		int n = chests.size();
		List<Entry> sorted = new ArrayList<>();
		for (Entry e : items) if (e.units() > 0) sorted.add(e);
		if (n == 0 || sorted.isEmpty()) return out;
		sorted.sort(Comparator.comparingDouble(Entry::units).reversed().thenComparing(Entry::key));

		Map<String, List<Long>> ownedBefore = new HashMap<>();
		Map<String, Long> pooledBefore = new HashMap<>();
		int reserveLeft = 0; // rounds left of a kept-free shared chest of the earlier assignment
		for (Long c : chests) {
			for (String e : prev.getOrDefault(c, List.of())) {
				if (e.startsWith(MARK)) {
					try {
						reserveLeft = Math.max(reserveLeft, Integer.parseInt(e.substring(MARK.length())));
					} catch (NumberFormatException bad) {
						// a damaged marker is just no reserve
					}
				} else if (shared(e)) {
					pooledBefore.put(key(e), c);
				} else {
					ownedBefore.computeIfAbsent(e, k -> new ArrayList<>()).add(c);
				}
			}
		}
		List<Entry> big = new ArrayList<>();
		List<Entry> small = new ArrayList<>();
		for (Entry e : sorted) {
			if (e.units() >= OWN || (ownedBefore.containsKey(e.key()) && e.units() >= KEEP)) big.add(e);
			else small.add(e);
		}
		boolean pooledGone = false; // a small item that had a shared chest has vanished (a promoted one is not gone)
		for (String k : pooledBefore.keySet()) if (sorted.stream().noneMatch(e -> e.key().equals(k))) pooledGone = true;
		// every big item needs a chest and the shared items one: big ones give way when there are not enough chests; the ones that
		// do not own a chest yet go first and the smaller first, so a tie never flips an owner out
		while (!big.isEmpty() && big.size() + (small.isEmpty() && !(pooledGone || reserveLeft > 1) ? 0 : 1) > n) {
			int drop = 0;
			for (int i = 1; i < big.size(); i++) {
				boolean ownI = ownedBefore.containsKey(big.get(i).key());
				boolean ownD = ownedBefore.containsKey(big.get(drop).key());
				if (ownI != ownD ? !ownI : big.get(i).units() < big.get(drop).units()) drop = i;
			}
			small.add(big.remove(drop));
		}
		// a shared chest that existed stays reserved for a few rounds after the last small item left
		boolean reserved = small.isEmpty() && (pooledGone || reserveLeft > 1);

		double total = 0;
		for (Entry e : sorted) total += e.units();
		int poolMin = small.isEmpty() && !reserved ? 0 : 1;
		int[] cnt = new int[big.size()];
		int[] cap = new int[big.size()]; // never more own chests than the stock needs (ceil), spare chests stay free instead of splitting an item
		double[] want = new double[big.size()];
		int sum = 0;
		for (int i = 0; i < cnt.length; i++) {
			want[i] = big.get(i).units() * n / total;
			int p = ownedBefore.getOrDefault(big.get(i).key(), List.of()).size();
			cap[i] = Math.max(1, (int) Math.ceil(big.get(i).units() - 1e-6));
			if (p > cap[i] && big.get(i).units() > p - 1 - CAP_MARGIN) cap[i] = p; // hysteresis: keep the count a little longer
			cnt[i] = Math.min(cap[i], p > 0 && Math.abs(want[i] - p) < COUNT_MARGIN ? p : Math.max(1, (int) Math.round(want[i])));
			sum += cnt[i];
		}
		while (sum > n - poolMin) { // too many: the one furthest over its share gives one back
			int pick = -1;
			for (int i = 0; i < cnt.length; i++) if (cnt[i] > 1 && (pick < 0 || cnt[i] - want[i] > cnt[pick] - want[pick])) pick = i;
			cnt[pick]--;
			sum--;
		}
		while (poolMin == 0 && sum < n && cnt.length > 0) { // nothing shared: spare chests go to the biggest shares, but only up to ceil(stock)
			int pick = -1;
			for (int i = 0; i < cnt.length; i++) if (cnt[i] < cap[i] && (pick < 0 || want[i] - cnt[i] > want[pick] - cnt[pick])) pick = i;
			if (pick < 0) break; // every item has all the chests its stock needs; the rest stay free
			cnt[pick]++;
			sum++;
		}

		java.util.Set<Long> taken = new java.util.HashSet<>();
		List<List<Long>> mine = new ArrayList<>();
		for (int i = 0; i < cnt.length; i++) { // chests it already owns stay its own
			List<Long> keep = new ArrayList<>();
			String key = big.get(i).key();
			List<Long> mineBefore = new ArrayList<>();
			for (Long c : chests) if (ownedBefore.getOrDefault(key, List.of()).contains(c)) mineBefore.add(c);
			mineBefore.sort((x, y) -> Double.compare(held.applyAsDouble(y, key), held.applyAsDouble(x, key))); // stable: plan order among equals
			for (Long c : mineBefore) if (keep.size() < cnt[i]) keep.add(c);
			taken.addAll(keep);
			mine.add(keep);
		}
		for (int i = 0; i < cnt.length; i++) { // the rest: the first free chests, biggest item first
			for (Long c : chests) {
				if (mine.get(i).size() >= cnt[i]) break;
				if (taken.add(c)) mine.get(i).add(c);
			}
		}
		for (int i = 0; i < cnt.length; i++) for (Long c : mine.get(i)) out.put(c, new ArrayList<>(List.of(big.get(i).key())));

		List<Long> pool = new ArrayList<>();
		for (Long c : chests) if (!taken.contains(c)) pool.add(c);
		if (small.isEmpty()) {
			if (reserved && !pool.isEmpty()) out.put(pool.get(0), new ArrayList<>(List.of(MARK + (pooledGone ? RESERVE_ROUNDS : reserveLeft - 1))));
			return out;
		}
		if (pool.isEmpty()) return out;
		small.sort(Comparator.comparingInt(Entry::group).thenComparing(Entry::key));
		Map<Long, Double> load = new HashMap<>();
		Map<String, Long> placed = new HashMap<>();
		Map<Integer, Long> groupChest = new HashMap<>();
		for (Entry e : small) { // small items stay where they were
			Long c = pooledBefore.get(e.key());
			if (c != null && pool.contains(c)) {
				placed.put(e.key(), c);
				load.merge(c, e.units(), Double::sum);
				groupChest.putIfAbsent(e.group(), c);
			}
		}
		for (Entry e : small) {
			if (placed.containsKey(e.key())) continue;
			Long c = groupChest.get(e.group());
			if (c == null || load.getOrDefault(c, 0.0) + e.units() > SHARED_CAP) {
				c = null;
				for (Long p : pool) if (load.getOrDefault(p, 0.0) + e.units() <= SHARED_CAP) {
					c = p;
					break;
				}
				if (c == null) for (Long p : pool) if (c == null || load.getOrDefault(p, 0.0) < load.getOrDefault(c, 0.0)) c = p;
			}
			placed.put(e.key(), c);
			load.merge(c, e.units(), Double::sum);
			groupChest.put(e.group(), c);
		}
		for (Entry e : small) out.computeIfAbsent(placed.get(e.key()), k -> new ArrayList<>()).add("~" + e.key());
		return out;
	}
}

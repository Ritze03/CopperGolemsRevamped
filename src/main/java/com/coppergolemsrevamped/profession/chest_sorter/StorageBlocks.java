package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.core.StoragePlanData.Direction;
import com.coppergolemsrevamped.core.StoragePlanData.FillOrder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;

/**
 * Pure block detection for the storage plan (superdoc/features/storage-plan.md, Blocks): chests that touch by a face
 * (6 neighbours, up and down included; both halves of a double chest count) form one block. Aisles, pillars and walls
 * split blocks. Blocks are ordered as a walk: the block at the start side's edge of the area (never the input chest)
 * first, then always the nearest unvisited block to the current one; the chests inside a block by the fill order.
 */
public final class StorageBlocks {
	private StorageBlocks() {}

	/** One destination: its position (a double chest: the smaller half) and, for a double chest, the other half. */
	public record Chest(BlockPos pos, @Nullable BlockPos other) {}

	/**
	 * A block: its chests in fill order, for each chest its row (columns order: column) number within the block
	 * ({@code unit}, equal numbers share a row: rows order = same y and same face, i.e. same depth position), and the bounding size: {@code w} along the longer horizontal axis,
	 * {@code h} in y, {@code d} along the other horizontal axis.
	 * {@code xLong}: the long axis is x (else z); {@code longSign}/{@code otherSign}: +1 when the fill starts at the low end of that axis, -1 at the high end (see the side rule in {@code block}).
	 * {@code restart}: the walk jumps back here (this block lies nearer to an earlier block than to the one before it, e.g. a
	 * hall that is not one line); the planner does not let a category run across such a jump.
	 */
	public record Block(List<BlockPos> chests, List<Integer> unit, int w, int h, int d, boolean xLong, int longSign, int otherSign, boolean restart) {
		public Block(List<BlockPos> chests, List<Integer> unit, int w, int h, int d, boolean xLong, int longSign, int otherSign) {
			this(chests, unit, w, h, d, xLong, longSign, otherSign, false);
		}

		Block withRestart() {
			return new Block(chests, unit, w, h, d, xLong, longSign, otherSign, true);
		}
	}

	private static int find(int[] parent, int i) {
		while (parent[i] != i) {
			parent[i] = parent[parent[i]];
			i = parent[i];
		}
		return i;
	}

	/**
	 * @param chests the destinations in reading order (ties of the block order are broken by it)
	 * @param side the edge of the area the walk starts at (north = lowest z, south = highest z, west = lowest x, east =
	 *        highest x); the input chest takes no part, see superdoc/features/storage-plan.md, Blocks.
	 */
	public static List<Block> detect(List<Chest> chests, FillOrder order, Direction side) {
		return detect(chests, order, side, Direction.WEST);
	}

	/**
	 * As above; {@code across} (east or south = the high end, else the low end of the axis perpendicular to {@code side}) is
	 * the end of each wall the chests inside a block are filled from, see storage-plan.md, "Across the wall".
	 */
	public static List<Block> detect(List<Chest> chests, FillOrder order, Direction side, Direction across) {
		int n = chests.size();
		Map<Long, Integer> cell = new HashMap<>();
		for (int i = 0; i < n; i++) {
			cell.put(chests.get(i).pos().asLong(), i);
			if (chests.get(i).other() != null) cell.put(chests.get(i).other().asLong(), i);
		}
		int[] parent = new int[n];
		for (int i = 0; i < n; i++) parent[i] = i;
		for (int i = 0; i < n; i++) {
			for (BlockPos c : cells(chests.get(i))) {
				for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
					Integer j = cell.get(c.relative(dir).asLong());
					if (j != null) parent[find(parent, i)] = find(parent, j);
				}
			}
		}
		Map<Integer, List<Integer>> groups = new HashMap<>();
		for (int i = 0; i < n; i++) groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(i);
		// block order, a walk: the block at the start edge first (the extreme min z / max z / min x / max x of its bounding box;
		// ties: the lower coordinate of the other horizontal axis, then reading order), then always the nearest unvisited block
		// to the current one (gap between bounding boxes; ties: reading order). Why: see storage-plan.md.
		List<List<Integer>> groupList = new ArrayList<>(groups.values());
		groupList.sort(Comparator.comparing(g -> g.get(0)));
		int m = groupList.size();
		int[][] box = new int[m][];
		for (int k = 0; k < m; k++) box[k] = bounds(chests, groupList.get(k));
		int first = 0;
		for (int k = 1; k < m; k++) if (edge(box[k], side) < edge(box[first], side)) first = k;
		boolean[] used = new boolean[m];
		List<Block> out = new ArrayList<>();
		int cur = -1;
		for (int step = 0; step < m; step++) {
			int best = -1;
			if (cur < 0) best = first;
			else for (int k = 0; k < m; k++) {
				if (used[k]) continue;
				if (best < 0 || gap(box[cur], box[k]) < gap(box[cur], box[best])) best = k;
			}
			long bestGap = cur < 0 ? 0 : gap(box[cur], box[best]);
			boolean restart = false;
			if (cur >= 0) for (int k = 0; k < m; k++) if (used[k] && k != cur && gap(box[k], box[best]) < bestGap) restart = true;
			used[best] = true;
			Block b = block(chests, groupList.get(best), side, across, order);
			out.add(restart ? b.withRestart() : b);
			cur = best;
		}
		return out;
	}

	/**
	 * How far a block's box lies from the start side, as one sortable key: a smaller key is nearer that edge; ties go to the
	 * lower coordinate of the other horizontal axis (the key's low digits).
	 */
	private static long edge(int[] b, Direction side) {
		long primary = switch (side) {
			case NORTH -> b[2];
			case SOUTH -> -b[5];
			case WEST -> b[0];
			case EAST -> -b[3];
		};
		long secondary = side == Direction.NORTH || side == Direction.SOUTH ? b[0] : b[2];
		return primary * (1L << 32) + secondary;
	}

	/** {minX, minY, minZ, maxX, maxY, maxZ} over both halves of the group's chests. */
	private static int[] bounds(List<Chest> chests, List<Integer> g) {
		int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
		for (int i : g) {
			for (BlockPos c : cells(chests.get(i))) {
				int[] v = {c.getX(), c.getY(), c.getZ()};
				for (int a = 0; a < 3; a++) {
					b[a] = Math.min(b[a], v[a]);
					b[a + 3] = Math.max(b[a + 3], v[a]);
				}
			}
		}
		return b;
	}

	/** Squared gap between two bounding boxes (0 when they overlap on every axis). */
	private static long gap(int[] a, int[] b) {
		long s = 0;
		for (int k = 0; k < 3; k++) {
			long d = Math.max(0, Math.max(a[k] - b[k + 3], b[k] - a[k + 3]));
			s += d * d;
		}
		return s;
	}

	private static List<BlockPos> cells(Chest c) {
		return c.other() == null ? List.of(c.pos()) : List.of(c.pos(), c.other());
	}

	private static Block block(List<Chest> chests, List<Integer> g, Direction side, Direction across, FillOrder order) {
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
		for (int i : g) {
			for (BlockPos c : cells(chests.get(i))) {
				minX = Math.min(minX, c.getX());
				maxX = Math.max(maxX, c.getX());
				minY = Math.min(minY, c.getY());
				maxY = Math.max(maxY, c.getY());
				minZ = Math.min(minZ, c.getZ());
				maxZ = Math.max(maxZ, c.getZ());
			}
		}
		boolean xLong = maxX - minX >= maxZ - minZ;
		int longMin = xLong ? minX : minZ, longMax = xLong ? maxX : maxZ;
		int otherMin = xLong ? minZ : minX, otherMax = xLong ? maxZ : maxX;
		// fill starts at the start side's end of its own axis (the low end, except south (z) and east (x)) and, on the other axis,
		// at the across side's end (the low end unless across is east / south)
		boolean sideNs = side == Direction.NORTH || side == Direction.SOUTH;
		boolean acrossHigh = com.coppergolemsrevamped.core.StoragePlanData.high(across);
		int xSign = sideNs ? (acrossHigh ? -1 : 1) : (side == Direction.EAST ? -1 : 1);
		int zSign = sideNs ? (side == Direction.SOUTH ? -1 : 1) : (acrossHigh ? -1 : 1);
		int longSign = xLong ? xSign : zSign;
		int otherSign = xLong ? zSign : xSign;
		boolean rows = order == FillOrder.ROWS;
		List<int[]> keyed = new ArrayList<>(); // {chest index, first key, second key, third key}
		for (int i : g) {
			BlockPos p = chests.get(i).pos();
			int l = (xLong ? p.getX() : p.getZ()) * longSign;
			int o = (xLong ? p.getZ() : p.getX()) * otherSign;
			keyed.add(rows ? new int[] {i, -p.getY(), o, l} : new int[] {i, l, -p.getY(), o});
		}
		keyed.sort((a, b) -> {
			for (int k = 1; k < 4; k++) if (a[k] != b[k]) return Integer.compare(a[k], b[k]);
			return 0;
		});
		List<BlockPos> list = new ArrayList<>();
		List<Integer> unit = new ArrayList<>();
		int u = -1;
		long last = Long.MIN_VALUE;
		for (int[] k : keyed) {
			// a row is a layer and a face (y, depth position); a column is one position along the long axis
			long rowKey = rows ? ((long) k[1] << 32) ^ (k[2] & 0xffffffffL) : k[1];
			if (u < 0 || rowKey != last) {
				u++;
				last = rowKey;
			}
			list.add(chests.get(k[0]).pos());
			unit.add(u);
		}
		return new Block(List.copyOf(list), List.copyOf(unit), longMax - longMin + 1, maxY - minY + 1, otherMax - otherMin + 1, xLong, longSign, otherSign);
	}
}

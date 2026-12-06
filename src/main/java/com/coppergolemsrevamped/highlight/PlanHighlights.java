package com.coppergolemsrevamped.highlight;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.BlockView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The storage plan's {@link PlanHighlightSource}: for the Show modes Categories and Sorting status it outlines the chests of
 * every Auto sort Chest Sorter hall the player stands in (the whole hall once the player is within range of its area). See
 * superdoc/features/highlights.md.
 */
public final class PlanHighlights implements PlanHighlightSource {
	public static final int SORTED = 0xFF55FF55, WRONG = 0xFFFF5555, EMPTY = 0xFFAAAAAA, FRESH = 0xFFFFFF55;

	/** Hysteresis: the halls each player was shown, kept until the player is farther than range + {@link #HYSTERESIS} (no flicker at the edge). */
	static final double HYSTERESIS = 2;
	private static final Map<UUID, Set<UUID>> shownHalls = new HashMap<>();

	/** Drops a player's remembered halls (disconnect). */
	static void forget(UUID player) {
		shownHalls.remove(player);
	}

	/** Drops every remembered hall (server stopping). */
	static void forgetAll() {
		shownHalls.clear();
	}

	@Override
	public List<Highlight> collect(ServerPlayer player, HighlightSettings s) {
		List<Highlight> out = new ArrayList<>();
		if (s.show() == Show.OFF || !(player.level() instanceof ServerLevel level)) {
			shownHalls.remove(player.getUUID());
			return out;
		}
		Vec3 me = player.position();
		Set<UUID> was = shownHalls.getOrDefault(player.getUUID(), Set.of());
		Set<UUID> now = new HashSet<>();
		Set<BlockPos> seen = new HashSet<>(); // overlapping halls: one highlight per chest, or two colours would z-fight
		Set<Highlight> labelSeen = new HashSet<>();
		Set<Long> labelSpots = new HashSet<>();
		// halls come from the registry (the golem can be anywhere); ServerLevel.getEntity only sees loaded chunks, it never loads one
		for (AutoSorters.Entry e : AutoSorters.halls(level, new AABB(me, me).inflate(s.range() + HYSTERESIS), null)) {
			AABB box = e.box();
			// within range of the hall: the whole hall shows; once shown it stays until range + HYSTERESIS
			double d = distanceTo(box, me);
			if (d > s.range() + (was.contains(e.golem()) ? HYSTERESIS : 0)) continue;
			if (!(level.getEntity(e.golem()) instanceof CopperGolem golem) || !golem.isAlive()) continue;
			GolemData data = GolemData.get(golem);
			if (!ChestSorterProfession.ID.equals(data.profession) || !data.autoSort) continue;
			// a hall that is not fully loaded is skipped: StoragePlan.get would scan and could sync a plan from partial data
			if (!StoragePlan.areaLoaded(level, box)) continue;
			View v = StoragePlan.get(level, golem);
			if (!v.planned()) continue;
			now.add(e.golem());
			// labels only while the player's feet block is within one block of the area's Y range (not through floors)
			boolean labelsInHeight = Highlights.labelHeightVisible((int) Math.floor(box.minY), (int) Math.ceil(box.maxY) - 1, player.blockPosition().getY());
			for (BlockView b : v.blocks()) {
				List<ChestView> shown = new ArrayList<>();
				for (ChestView c : b.chests()) {
					if (s.category() >= 0 && c.cat() != s.category()) continue;
					shown.add(c); // labels are decided per run over all chests, empty ones included
					if (s.hideEmpty() && c.status() == StoragePlan.Status.EMPTY) continue;
					int color = colorOf(c, s.show());
					add(out, seen, Highlight.block(c.pos(), color, true));
					BlockPos other = otherHalf(level, c.pos());
					if (other != null) add(out, seen, Highlight.block(other, color, true));
				}
				if (s.labels() && labelsInHeight) {
					for (Highlight l : labels(shown, s.show(), p -> otherHalf(level, p), s.hideEmpty())) {
						if (!labelSeen.add(l)) continue; // overlapping halls: the same label once
						Vec3 at = l.at();
						while (at != null && !labelSpots.add(Math.round(at.x * 4) * 73856093L ^ Math.round(at.y * 4) * 19349663L ^ Math.round(at.z * 4) * 83492791L)) {
							at = at.add(0, LABEL_NUDGE, 0); // two labels on one spot (two halls): stack them
						}
						out.add(at == null || at.equals(l.at()) ? l : Highlight.text(at, l.text(), l.argb()));
					}
				}
			}
		}
		if (now.isEmpty()) shownHalls.remove(player.getUUID());
		else shownHalls.put(player.getUUID(), now);
		return out;
	}

	static final double LABEL_NUDGE = 0.3;

	/**
	 * One text label per run of one top-level category (fresh Overflow chests apart; sub-categories do not split a run) in one block, where a run is connected by faces (6
	 * neighbours) over all cells, both halves of a double chest included ({@code otherHalf} may be null). The label floats half a
	 * block above the centre of the run's whole bounding box, in the category colour. Text: the category name, "Overflow",
	 * "New — Overflow"; the Sorting status mode appends " · N wrong" when the run holds chests with misplaced items.
	 */
	public static List<Highlight> labels(List<ChestView> chests, Show show, java.util.function.Function<BlockPos, BlockPos> otherHalf) {
		return labels(chests, show, otherHalf, false);
	}

	/** As above; with {@code hideEmpty} a run made only of empty chests gets no label (runs are still computed over all chests, so hidden empties never split a label). */
	public static List<Highlight> labels(List<ChestView> chests, Show show, java.util.function.Function<BlockPos, BlockPos> otherHalf, boolean hideEmpty) {
		int n = chests.size();
		Map<BlockPos, Integer> cell = new HashMap<>();
		List<List<BlockPos>> cells = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			List<BlockPos> cs = new ArrayList<>(2);
			cs.add(chests.get(i).pos());
			BlockPos o = otherHalf == null ? null : otherHalf.apply(chests.get(i).pos());
			if (o != null) cs.add(o);
			cells.add(cs);
			for (BlockPos c : cs) cell.put(c, i);
		}
		int[] parent = new int[n];
		for (int i = 0; i < n; i++) parent[i] = i;
		for (int i = 0; i < n; i++) {
			ChestView a = chests.get(i);
			for (BlockPos c : cells.get(i)) {
				for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
					Integer j = cell.get(c.relative(dir));
					if (j == null) continue;
					ChestView b = chests.get(j);
					if (a.cat() == b.cat() && (a.cat() != StorageCategories.OVERFLOW || a.fresh() == b.fresh())) parent[find(parent, i)] = find(parent, j);
				}
			}
		}
		Map<Integer, List<Integer>> runs = new java.util.LinkedHashMap<>();
		for (int i = 0; i < n; i++) runs.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(i);
		List<Highlight> out = new ArrayList<>();
		for (List<Integer> run : runs.values()) {
			if (hideEmpty && run.stream().allMatch(i -> chests.get(i).status() == StoragePlan.Status.EMPTY)) continue;
			ChestView first = chests.get(run.get(0));
			int x0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
			int wrong = 0;
			for (int i : run) {
				for (BlockPos c : cells.get(i)) {
					x0 = Math.min(x0, c.getX());
					x1 = Math.max(x1, c.getX());
					z0 = Math.min(z0, c.getZ());
					z1 = Math.max(z1, c.getZ());
					y1 = Math.max(y1, c.getY());
				}
				if (chests.get(i).status() == StoragePlan.Status.WRONG) wrong++;
			}
			String text = first.cat() == StorageCategories.OVERFLOW ? (first.fresh() ? "New \u2014 Overflow" : "Overflow")
				: first.catName();
			if (show == Show.STATUS && wrong > 0) text += " \u00b7 " + wrong + " wrong";
			out.add(Highlight.text(new Vec3((x0 + x1 + 1) / 2.0, y1 + 1.5, (z0 + z1 + 1) / 2.0), text, 0xFF000000 | first.color().getTextureDiffuseColor()));
		}
		return out;
	}

	private static int find(int[] parent, int i) {
		while (parent[i] != i) {
			parent[i] = parent[parent[i]];
			i = parent[i];
		}
		return i;
	}

	/** Distance from {@code p} to the nearest point of {@code box} (0 inside). */
	static double distanceTo(AABB box, Vec3 p) {
		double dx = Math.max(Math.max(box.minX - p.x, 0), p.x - box.maxX);
		double dy = Math.max(Math.max(box.minY - p.y, 0), p.y - box.maxY);
		double dz = Math.max(Math.max(box.minZ - p.z, 0), p.z - box.maxZ);
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private static void add(List<Highlight> out, Set<BlockPos> seen, Highlight h) {
		if (seen.add(h.a())) out.add(h);
	}

	/** The other half of a double chest at {@code pos} (the plan lists only one half), or null. */
	private static BlockPos otherHalf(ServerLevel level, BlockPos pos) {
		BlockState st = level.getBlockState(pos);
		if (!(st.getBlock() instanceof ChestBlock) || st.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
		return pos.relative(ChestBlock.getConnectedDirection(st));
	}

	/** Categories: the category's dye colour; Sorting status: green sorted, red wrong, grey empty, yellow never planned. */
	public static int colorOf(ChestView c, Show show) {
		if (show == Show.STATUS) {
			if (c.fresh()) return FRESH;
			return switch (c.status()) {
				case SORTED -> SORTED;
				case WRONG -> WRONG;
				case EMPTY -> EMPTY;
			};
		}
		return 0xFF000000 | c.color().getTextureDiffuseColor();
	}
}

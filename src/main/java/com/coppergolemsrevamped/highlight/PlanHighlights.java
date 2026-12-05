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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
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

	@Override
	public List<Highlight> collect(ServerPlayer player, HighlightSettings s) {
		List<Highlight> out = new ArrayList<>();
		if (s.show() == Show.OFF || !(player.level() instanceof ServerLevel level)) return out;
		Vec3 me = player.position();
		Set<BlockPos> seen = new HashSet<>();
		Set<BlockPos> labelSeen = new HashSet<>(); // overlapping halls: one highlight per chest, or two colours would z-fight
		// halls come from the registry (the golem can be anywhere); ServerLevel.getEntity only sees loaded chunks, it never loads one
		for (AutoSorters.Entry e : AutoSorters.near(level, new AABB(me, me).inflate(s.range()), null)) {
			AABB box = e.box();
			if (distanceTo(box, me) > s.range()) continue; // within range of the hall: the whole hall shows
			if (!(level.getEntity(e.golem()) instanceof CopperGolem golem) || !golem.isAlive()) continue;
			GolemData data = GolemData.get(golem);
			if (!ChestSorterProfession.ID.equals(data.profession) || !data.autoSort) continue;
			// a hall that is not fully loaded is skipped: StoragePlan.get would scan and could sync a plan from partial data
			if (!StoragePlan.areaLoaded(level, box)) continue;
			View v = StoragePlan.get(level, golem);
			if (!v.planned()) continue;
			for (BlockView b : v.blocks()) {
				List<ChestView> shown = new ArrayList<>();
				for (ChestView c : b.chests()) {
					if (s.category() >= 0 && c.cat() != s.category()) continue;
					shown.add(c);
					int color = colorOf(c, s.show());
					add(out, seen, Highlight.block(c.pos(), color, true));
					BlockPos other = otherHalf(level, c.pos());
					if (other != null) add(out, seen, Highlight.block(other, color, true));
				}
				if (s.labels()) {
					for (Highlight l : labels(shown, s.show())) if (labelSeen.add(l.a())) out.add(l);
				}
			}
		}
		return out;
	}

	/**
	 * One text label per contiguous run (chests within two blocks of each other, so both halves of a double chest and plain
	 * neighbours join) of one sub-category (fresh chests apart) in one block: floating one block above the run's
	 * bounding-box centre, in the category colour. Text: "Category \u203a Sub-category", "Overflow", "New \u2014 Overflow"; the Sorting
	 * status mode appends " - N wrong" when the run holds chests with misplaced items.
	 */
	public static List<Highlight> labels(List<ChestView> chests, Show show) {
		List<Highlight> out = new ArrayList<>();
		boolean[] done = new boolean[chests.size()];
		for (int i = 0; i < chests.size(); i++) {
			if (done[i]) continue;
			ChestView first = chests.get(i);
			List<ChestView> run = new ArrayList<>();
			Deque<Integer> todo = new ArrayDeque<>();
			todo.add(i);
			done[i] = true;
			while (!todo.isEmpty()) {
				ChestView cur = chests.get(todo.poll());
				run.add(cur);
				for (int j = 0; j < chests.size(); j++) {
					ChestView o = chests.get(j);
					if (done[j] || o.cat() != first.cat() || o.sub() != first.sub() || o.fresh() != first.fresh()) continue;
					if (cur.pos().distManhattan(o.pos()) > 2) continue;
					done[j] = true;
					todo.add(j);
				}
			}
			int x0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
			int wrong = 0;
			for (ChestView c : run) {
				x0 = Math.min(x0, c.pos().getX());
				x1 = Math.max(x1, c.pos().getX());
				z0 = Math.min(z0, c.pos().getZ());
				z1 = Math.max(z1, c.pos().getZ());
				y1 = Math.max(y1, c.pos().getY());
				if (c.status() == StoragePlan.Status.WRONG) wrong++;
			}
			String text = first.cat() == StorageCategories.OVERFLOW ? (first.fresh() ? "New \u2014 Overflow" : "Overflow")
				: first.catName() + " \u203a " + first.subName();
			if (show == Show.STATUS && wrong > 0) text += " \u00b7 " + wrong + " wrong";
			out.add(Highlight.text(new BlockPos((x0 + x1) / 2, y1 + 1, (z0 + z1) / 2), text, 0xFF000000 | first.color().getTextureDiffuseColor()));
		}
		return out;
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

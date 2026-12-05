package com.coppergolemsrevamped.highlight;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;
import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.BlockView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.View;

import java.util.ArrayList;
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
		Set<BlockPos> seen = new HashSet<>(); // overlapping halls: one highlight per chest, or two colours would z-fight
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
				for (ChestView c : b.chests()) {
					if (s.category() >= 0 && c.cat() != s.category()) continue;
					int color = colorOf(c, s.show());
					add(out, seen, Highlight.block(c.pos(), color, true));
					BlockPos other = otherHalf(level, c.pos());
					if (other != null) add(out, seen, Highlight.block(other, color, true));
				}
			}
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

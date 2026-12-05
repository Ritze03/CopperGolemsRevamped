package com.coppergolemsrevamped.highlight;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.BlockView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.ChestView;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan.View;
import com.coppergolemsrevamped.profession.cleaner.CleanerLogic;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The storage plan's {@link PlanHighlightSource}: for the Show modes Categories and Sorting status it outlines the chests of
 * every Auto sort Chest Sorter hall the player stands in (area inflated by the player's range). See
 * superdoc/features/highlights.md.
 */
public final class PlanHighlights implements PlanHighlightSource {
	/** Golems this far from the player are looked at (areas are at most 64x64, so a hall around the player has its golem within this). */
	static final double SEARCH = 96;
	public static final int SORTED = 0xFF55FF55, WRONG = 0xFFFF5555, EMPTY = 0xFFAAAAAA, FRESH = 0xFFFFFF55;

	@Override
	public List<Highlight> collect(ServerPlayer player, HighlightSettings s) {
		List<Highlight> out = new ArrayList<>();
		if (s.show() == Show.OFF || !(player.level() instanceof ServerLevel level)) return out;
		Vec3 me = player.position();
		// getEntitiesOfClass only sees loaded chunks: it never loads one
		for (CopperGolem golem : level.getEntitiesOfClass(CopperGolem.class, player.getBoundingBox().inflate(SEARCH))) {
			GolemData data = GolemData.get(golem);
			if (!ChestSorterProfession.ID.equals(data.profession) || !data.autoSort) continue;
			AABB box = CleanerLogic.box(data);
			// a hall that is not fully loaded is skipped: StoragePlan.get would scan and could sync a plan from partial data
			if (box == null || !box.inflate(s.range()).contains(me) || !StoragePlan.areaLoaded(level, box)) continue;
			View v = StoragePlan.get(level, golem);
			if (!v.planned()) continue;
			for (BlockView b : v.blocks()) {
				for (ChestView c : b.chests()) {
					if (s.category() >= 0 && c.cat() != s.category()) continue;
					Highlight h = Highlight.block(c.pos(), colorOf(c, s.show()), true);
					if (Highlights.inRange(h, me, s.range())) out.add(h);
				}
			}
		}
		return out;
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

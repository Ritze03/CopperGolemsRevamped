package com.coppergolemsrevamped.highlight;

import com.coppergolemsrevamped.ai.Interact;
import com.coppergolemsrevamped.ai.WalkTo;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.profession.Profession;
import com.coppergolemsrevamped.profession.Profession.AssignSpec;
import com.coppergolemsrevamped.profession.ProfessionStatus;
import com.coppergolemsrevamped.profession.Professions;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.pathfinder.Path;

/**
 * What the player's Debug mode setting shows (see superdoc/features/highlights.md, "Debug mode"): for each golem with
 * a profession within {@link #RADIUS} blocks, its navigation path as dots, the block it heads to in white, its assigned
 * targets and a text line with its status. Always through walls.
 */
public final class DebugHighlights {
	private DebugHighlights() {}

	public static final double RADIUS = 32;
	public static final int WHITE = 0xFFFFFFFE, PATH = 0xFF55FFFF, TARGET = 0xFFFFAA00, TEXT = 0xFFFFFFFF;
	/** Path dots per golem (the rest of a long path is cut). */
	static final int MAX_PATH = 32;

	public static List<Highlight> collect(ServerLevel level, ServerPlayer player) {
		List<Highlight> out = new ArrayList<>();
		for (CopperGolem g : level.getEntitiesOfClass(CopperGolem.class, player.getBoundingBox().inflate(RADIUS))) {
			if (g.distanceToSqr(player) > RADIUS * RADIUS) continue;
			collect(level, g, out);
		}
		return out;
	}

	public static void collect(ServerLevel level, CopperGolem g, List<Highlight> out) {
		GolemData data = GolemData.get(g);
		Profession p = Professions.get(data.profession);
		if (p == null) return;
		Path path = g.getNavigation().getPath();
		if (path != null) {
			int end = Math.min(path.getNodeCount(), path.getNextNodeIndex() + MAX_PATH);
			for (int i = path.getNextNodeIndex(); i < end; i++) out.add(Highlight.dot(path.getNodePos(i), PATH));
		}
		BlockPos heading = Interact.headingTo(g);
		if (heading == null) heading = WalkTo.current(g);
		if (heading != null) out.add(Highlight.block(heading, WHITE, true, 0.02));
		for (AssignSpec a : p.assigns()) {
			if (a.kind() == Profession.Kind.AREA) {
				BlockPos c1 = data.assignments.get(a.key() + "_a"), c2 = data.assignments.get(a.key() + "_b");
				if (c1 != null && c2 != null) out.add(Highlight.box(c1, c2, TARGET, true));
			} else {
				BlockPos t = data.assignments.get(a.key());
				if (t != null) out.add(Highlight.block(t, TARGET, true));
			}
		}
		out.add(Highlight.text(g.blockPosition().above(2), ProfessionStatus.doing(level, g, data, p), TEXT));
	}
}

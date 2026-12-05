package com.coppergolemsrevamped.highlight;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * One thing to draw for a player: a block outline, a box (area) outline, a dot or a text line. Value-equal highlights
 * are the same entity(ies) on the client, which is what makes {@link Highlights#diff} cheap. {@code argb} is the glow
 * colour (through walls) or is matched to the nearest stained glass (not through walls). For a TEXT highlight
 * {@code text} is the line (drawn in {@code argb}) and {@code a} the block it floats over (or {@code at}, the exact point, when set); for a BOX {@code a}/{@code b} are the two corner
 * blocks (any order, both inclusive).
 */
public record Highlight(Kind kind, BlockPos a, BlockPos b, int argb, String text, boolean throughWalls, double inflate, @Nullable Vec3 at) {
	/** Without a text position override. */
	public Highlight(Kind kind, BlockPos a, BlockPos b, int argb, String text, boolean throughWalls, double inflate) {
		this(kind, a, b, argb, text, throughWalls, inflate, null);
	}

	public enum Kind { BLOCK, BOX, DOT, TEXT }

	/** Default cube growth (blocks) of a BLOCK outline; roles that can overlap use different values so they never z-fight. */
	public static final double INFLATE = 0.002;

	public static Highlight block(BlockPos pos, int argb, boolean throughWalls) {
		return block(pos, argb, throughWalls, INFLATE);
	}

	/** A block outline whose cube is {@code inflate} blocks larger than the block (use another value per role). */
	public static Highlight block(BlockPos pos, int argb, boolean throughWalls, double inflate) {
		return new Highlight(Kind.BLOCK, pos.immutable(), pos.immutable(), argb, "", throughWalls, inflate);
	}

	public static Highlight box(BlockPos a, BlockPos b, int argb, boolean throughWalls) {
		return new Highlight(Kind.BOX, a.immutable(), b.immutable(), argb, "", throughWalls, INFLATE);
	}

	/** A small marker (path node); always glowing, i.e. through walls. */
	public static Highlight dot(BlockPos pos, int argb) {
		return new Highlight(Kind.DOT, pos.immutable(), pos.immutable(), argb, "", true, INFLATE);
	}

	/** A text line, billboarded towards the viewer, floating at the centre of {@code pos}. */
	public static Highlight text(BlockPos pos, String text, int argb) {
		return new Highlight(Kind.TEXT, pos.immutable(), pos.immutable(), argb, text, true, INFLATE);
	}

	/** A text line floating at the exact point {@code at} (the storage labels centre on a whole run). */
	public static Highlight text(Vec3 at, String text, int argb) {
		BlockPos p = BlockPos.containing(at);
		return new Highlight(Kind.TEXT, p, p, argb, text, true, INFLATE, at);
	}

	public Highlight withThroughWalls(boolean walls) {
		return kind == Kind.TEXT || kind == Kind.DOT || walls == throughWalls ? this
			: new Highlight(kind, a, b, argb, text, walls, inflate);
	}

	/** Fake entities this highlight costs (a box is 12 edges); the per-player cap counts these. */
	public int entityCount() {
		return kind == Kind.BOX ? 12 : 1;
	}

	/** Squared distance from (x, y, z) to the nearest point of the highlighted blocks. */
	public double distanceSqr(double x, double y, double z) {
		double dx = gap(x, Math.min(a.getX(), b.getX()), Math.max(a.getX(), b.getX()) + 1);
		double dy = gap(y, Math.min(a.getY(), b.getY()), Math.max(a.getY(), b.getY()) + 1);
		double dz = gap(z, Math.min(a.getZ(), b.getZ()), Math.max(a.getZ(), b.getZ()) + 1);
		return dx * dx + dy * dy + dz * dz;
	}

	private static double gap(double v, double lo, double hi) {
		return v < lo ? lo - v : v > hi ? v - hi : 0;
	}
}

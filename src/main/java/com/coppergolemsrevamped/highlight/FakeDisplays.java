package com.coppergolemsrevamped.highlight;

import com.coppergolemsrevamped.mixin.BlockDisplayAccess;
import com.coppergolemsrevamped.mixin.DisplayAccess;
import com.coppergolemsrevamped.mixin.TextDisplayAccess;
import com.mojang.math.Transformation;

import java.util.ArrayList;
import java.util.List;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Builds the fake display entities of a {@link Highlight}: real {@code Display} instances that are never added to a
 * level. Only their id (from the entity id counter), type, position and synced data are used, to build the add and
 * data packets. Why: nothing is saved, ticked or tracked server side, and a vanilla client renders them like any
 * display entity. See superdoc/features/highlights.md.
 */
public final class FakeDisplays {
	private FakeDisplays() {}

	/** Extra growth of a non-glowing glass cube, so it does not z-fight with the block faces it covers. */
	static final float GLASS_EXTRA = 0.008f;
	static final float EDGE = 0.06f, DOT = 0.15f;

	/** A fake entity ready to send: its id and the two packets that create it on the client. */
	public record Piece(int id, List<Packet<? super ClientGamePacketListener>> add) {}

	public static List<Piece> build(ServerLevel level, Highlight h) {
		return build(level, h, 2f);
	}

	/** {@code minView}: the least view range (in 64-block units) of every piece, so a far highlight still renders. */
	public static List<Piece> build(ServerLevel level, Highlight h, float minView) {
		List<Piece> out = new ArrayList<>();
		switch (h.kind()) {
			case BLOCK -> out.add(block(level, h, h.a().getX(), h.a().getY(), h.a().getZ(), 1, 1, 1, minView));
			case DOT -> {
				Display.BlockDisplay d = blockDisplay(level, h, true);
				place(d, h.a().getX() + 0.5 - DOT / 2, h.a().getY() + 0.5 - DOT / 2, h.a().getZ() + 0.5 - DOT / 2, DOT, DOT, DOT, minView);
				out.add(piece(d));
			}
			case BOX -> box(level, h, out, minView);
			case TEXT -> {
				Display.TextDisplay t = new Display.TextDisplay(EntityTypes.TEXT_DISPLAY, level);
				if (h.at() != null) t.setPos(h.at().x, h.at().y, h.at().z);
				else t.setPos(h.a().getX() + 0.5, h.a().getY() + 0.5, h.a().getZ() + 0.5);
				((DisplayAccess) t).cgr$setBillboard(Display.BillboardConstraints.CENTER);
				((DisplayAccess) t).cgr$setViewRange(minView);
				// text is hidden by blocks unless it is flagged see-through
				((TextDisplayAccess) t).cgr$setFlags(h.throughWalls() ? Display.TextDisplay.FLAG_SEE_THROUGH : 0);
				((DisplayAccess) t).cgr$setBrightness(Brightness.FULL_BRIGHT);
				((TextDisplayAccess) t).cgr$setText(Component.literal(h.text()).withColor(h.argb() & 0xFFFFFF));
				((TextDisplayAccess) t).cgr$setBackground(0x66000000);
				out.add(piece(t));
			}
		}
		return out;
	}

	private static Piece block(ServerLevel level, Highlight h, double x, double y, double z, float sx, float sy, float sz, float view) {
		Display.BlockDisplay d = blockDisplay(level, h, false);
		float grow = (float) h.inflate() + (h.throughWalls() ? 0 : GLASS_EXTRA);
		place(d, x - grow / 2, y - grow / 2, z - grow / 2, sx + grow, sy + grow, sz + grow, view);
		return piece(d);
	}

	private static void box(ServerLevel level, Highlight h, List<Piece> out, float minView) {
		int x0 = Math.min(h.a().getX(), h.b().getX()), x1 = Math.max(h.a().getX(), h.b().getX()) + 1;
		int y0 = Math.min(h.a().getY(), h.b().getY()), y1 = Math.max(h.a().getY(), h.b().getY()) + 1;
		int z0 = Math.min(h.a().getZ(), h.b().getZ()), z1 = Math.max(h.a().getZ(), h.b().getZ()) + 1;
		float t = EDGE;
		float view = Math.max(minView, (float) Math.ceil(Math.max(x1 - x0, Math.max(y1 - y0, z1 - z0)) / 64.0) + 1);
		// x edges run the full length; y and z edges stop at the x/y edges so no two edges overlap in a corner
		for (int yi = 0; yi < 2; yi++) {
			for (int zi = 0; zi < 2; zi++) {
				out.add(edge(level, h, x0, (yi == 0 ? y0 : y1 - t), (zi == 0 ? z0 : z1 - t), x1 - x0, t, t, view));
			}
		}
		for (int xi = 0; xi < 2; xi++) {
			for (int zi = 0; zi < 2; zi++) {
				out.add(edge(level, h, (xi == 0 ? x0 : x1 - t), y0 + t, (zi == 0 ? z0 : z1 - t), t, Math.max(t, y1 - y0 - 2 * t), t, view));
			}
		}
		for (int xi = 0; xi < 2; xi++) {
			for (int yi = 0; yi < 2; yi++) {
				out.add(edge(level, h, (xi == 0 ? x0 : x1 - t), (yi == 0 ? y0 : y1 - t), z0 + t, t, t, Math.max(t, z1 - z0 - 2 * t), view));
			}
		}
	}

	private static Piece edge(ServerLevel level, Highlight h, double x, double y, double z, float sx, float sy, float sz, float view) {
		Display.BlockDisplay d = blockDisplay(level, h, false);
		place(d, x, y, z, sx, sy, sz, view);
		return piece(d);
	}

	/** A block display with the highlight's look: glowing glass (through walls) or bright stained glass (not). */
	private static Display.BlockDisplay blockDisplay(ServerLevel level, Highlight h, boolean alwaysGlow) {
		Display.BlockDisplay d = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
		// stained glass in both looks: every texel has alpha, so the glow outline is a clean silhouette (plain glass
		// has a frame and streaks and leaves specks); through walls the face is tinted like the outline, a hair see-through
		if (h.throughWalls() || alwaysGlow) {
			d.setGlowingTag(true);
			((DisplayAccess) d).cgr$setGlowColor(h.argb());
		}
		((BlockDisplayAccess) d).cgr$setBlockState(glassFor(h.argb()));
		((DisplayAccess) d).cgr$setBrightness(Brightness.FULL_BRIGHT);
		return d;
	}

	/** Position at the box corner, scale = size: the entity renders a unit cube stretched over the box. */
	private static void place(Display d, double x, double y, double z, float sx, float sy, float sz, float view) {
		d.setPos(x, y, z);
		((DisplayAccess) d).cgr$setViewRange(view);
		((DisplayAccess) d).cgr$setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(sx, sy, sz), new Quaternionf()));
	}

	private static Piece piece(Entity e) {
		List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
		packets.add(new ClientboundAddEntityPacket(e.getId(), e.getUUID(), e.getX(), e.getY(), e.getZ(), 0f, 0f, e.getType(), 0, Vec3.ZERO, 0.0));
		packets.add(new ClientboundSetEntityDataPacket(e.getId(), e.getEntityData().getNonDefaultValues()));
		return new Piece(e.getId(), packets);
	}

	/** The stained glass whose dye colour is nearest (RGB distance) to {@code argb}. */
	static BlockState glassFor(int argb) {
		DyeColor best = DyeColor.WHITE;
		long bestD = Long.MAX_VALUE;
		for (DyeColor c : DyeColor.values()) {
			int rgb = c.getTextureDiffuseColor();
			long dr = ((argb >> 16) & 255) - ((rgb >> 16) & 255), dg = ((argb >> 8) & 255) - ((rgb >> 8) & 255), db = (argb & 255) - (rgb & 255);
			long d = dr * dr + dg * dg + db * db;
			if (d < bestD) {
				bestD = d;
				best = c;
			}
		}
		return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(best.getSerializedName() + "_stained_glass")).defaultBlockState();
	}
}

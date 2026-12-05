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
import net.minecraft.world.level.block.Blocks;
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

	/** Cube scale when drawn through walls (a glow outline) and when drawn as glass (a hair larger so it never z-fights). */
	static final float WALLS_SCALE = 1.002f, GLASS_SCALE = 1.01f;
	static final float EDGE = 0.06f, DOT = 0.15f;

	/** A fake entity ready to send: its id and the two packets that create it on the client. */
	public record Piece(int id, List<Packet<? super ClientGamePacketListener>> add) {}

	public static List<Piece> build(ServerLevel level, Highlight h) {
		List<Piece> out = new ArrayList<>();
		switch (h.kind()) {
			case BLOCK -> out.add(block(level, h, h.a().getX(), h.a().getY(), h.a().getZ(), 1, 1, 1));
			case DOT -> {
				Display.BlockDisplay d = blockDisplay(level, h, true);
				place(d, h.a().getX() + 0.5 - DOT / 2, h.a().getY() + 0.5 - DOT / 2, h.a().getZ() + 0.5 - DOT / 2, DOT, DOT, DOT);
				out.add(piece(d));
			}
			case BOX -> box(level, h, out);
			case TEXT -> {
				Display.TextDisplay t = new Display.TextDisplay(EntityTypes.TEXT_DISPLAY, level);
				t.setPos(h.a().getX() + 0.5, h.a().getY() + 0.5, h.a().getZ() + 0.5);
				((DisplayAccess) t).cgr$setBillboard(Display.BillboardConstraints.CENTER);
				((DisplayAccess) t).cgr$setBrightness(Brightness.FULL_BRIGHT);
				((TextDisplayAccess) t).cgr$setText(Component.literal(h.text()));
				((TextDisplayAccess) t).cgr$setBackground(0x66000000);
				out.add(piece(t));
			}
		}
		return out;
	}

	private static Piece block(ServerLevel level, Highlight h, double x, double y, double z, float sx, float sy, float sz) {
		Display.BlockDisplay d = blockDisplay(level, h, false);
		float s = h.throughWalls() ? WALLS_SCALE : GLASS_SCALE;
		float grow = s - 1;
		place(d, x - grow / 2, y - grow / 2, z - grow / 2, sx + grow, sy + grow, sz + grow);
		return piece(d);
	}

	private static void box(ServerLevel level, Highlight h, List<Piece> out) {
		int x0 = Math.min(h.a().getX(), h.b().getX()), x1 = Math.max(h.a().getX(), h.b().getX()) + 1;
		int y0 = Math.min(h.a().getY(), h.b().getY()), y1 = Math.max(h.a().getY(), h.b().getY()) + 1;
		int z0 = Math.min(h.a().getZ(), h.b().getZ()), z1 = Math.max(h.a().getZ(), h.b().getZ()) + 1;
		float t = EDGE;
		for (int yi = 0; yi < 2; yi++) {
			for (int zi = 0; zi < 2; zi++) {
				// edges along x
				out.add(edge(level, h, x0, (yi == 0 ? y0 : y1 - t), (zi == 0 ? z0 : z1 - t), x1 - x0, t, t));
			}
		}
		for (int xi = 0; xi < 2; xi++) {
			for (int zi = 0; zi < 2; zi++) {
				out.add(edge(level, h, (xi == 0 ? x0 : x1 - t), y0, (zi == 0 ? z0 : z1 - t), t, y1 - y0, t));
			}
		}
		for (int xi = 0; xi < 2; xi++) {
			for (int yi = 0; yi < 2; yi++) {
				out.add(edge(level, h, (xi == 0 ? x0 : x1 - t), (yi == 0 ? y0 : y1 - t), z0, t, t, z1 - z0));
			}
		}
	}

	private static Piece edge(ServerLevel level, Highlight h, double x, double y, double z, float sx, float sy, float sz) {
		Display.BlockDisplay d = blockDisplay(level, h, false);
		place(d, x, y, z, sx, sy, sz);
		return piece(d);
	}

	/** A block display with the highlight's look: glowing glass (through walls) or bright stained glass (not). */
	private static Display.BlockDisplay blockDisplay(ServerLevel level, Highlight h, boolean alwaysGlow) {
		Display.BlockDisplay d = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
		BlockState state;
		if (h.throughWalls() || alwaysGlow) {
			state = Blocks.GLASS.defaultBlockState();
			d.setGlowingTag(true);
			((DisplayAccess) d).cgr$setGlowColor(h.argb());
		} else {
			state = glassFor(h.argb());
		}
		((BlockDisplayAccess) d).cgr$setBlockState(state);
		((DisplayAccess) d).cgr$setBrightness(Brightness.FULL_BRIGHT);
		return d;
	}

	/** Position at the box corner, scale = size: the entity renders a unit cube stretched over the box. */
	private static void place(Display d, double x, double y, double z, float sx, float sy, float sz) {
		d.setPos(x, y, z);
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

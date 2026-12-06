package com.coppergolemsrevamped.highlight;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;

/**
 * A player's highlight settings: one set for every storage hall and golem (see superdoc/features/highlights.md).
 * {@code category} is -1 for all categories.
 */
public record HighlightSettings(Show show, int range, boolean throughWalls, boolean debug, int category, boolean labels, boolean hideEmpty) {
	/** Labels on, empty chests shown (the defaults). */
	public HighlightSettings(Show show, int range, boolean throughWalls, boolean debug, int category) {
		this(show, range, throughWalls, debug, category, true, false);
	}

	/** Empty chests shown (the default). */
	public HighlightSettings(Show show, int range, boolean throughWalls, boolean debug, int category, boolean labels) {
		this(show, range, throughWalls, debug, category, labels, false);
	}

	public enum Show implements StringRepresentable {
		OFF("off", "Off"), CATEGORIES("categories", "Categories"), STATUS("status", "Sorting status");

		public static final Codec<Show> CODEC = StringRepresentable.fromEnum(Show::values);
		private final String id;
		public final String label;

		Show(String id, String label) {
			this.id = id;
			this.label = label;
		}

		@Override
		public String getSerializedName() {
			return id;
		}

		/** The mode with this id, or null. */
		public static Show byId(String id) {
			for (Show s : values()) if (s.id.equals(id)) return s;
			return null;
		}
	}

	public static final int MIN_RANGE = 4, MAX_RANGE = 32, STEP = 2, DEFAULT_RANGE = 12;
	public static final HighlightSettings DEFAULT = new HighlightSettings(Show.CATEGORIES, DEFAULT_RANGE, false, false, -1, true, false);

	public static final Codec<HighlightSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
		Show.CODEC.lenientOptionalFieldOf("show", Show.CATEGORIES).forGetter(HighlightSettings::show),
		Codec.INT.lenientOptionalFieldOf("range", DEFAULT_RANGE).forGetter(HighlightSettings::range),
		Codec.BOOL.lenientOptionalFieldOf("through_walls", false).forGetter(HighlightSettings::throughWalls),
		Codec.BOOL.lenientOptionalFieldOf("debug", false).forGetter(HighlightSettings::debug),
		Codec.INT.lenientOptionalFieldOf("category", -1).forGetter(HighlightSettings::category),
		Codec.BOOL.lenientOptionalFieldOf("labels", true).forGetter(HighlightSettings::labels),
		Codec.BOOL.lenientOptionalFieldOf("hide_empty", false).forGetter(HighlightSettings::hideEmpty)
	).apply(i, (s, r, w, d, c, l, h) -> new HighlightSettings(s, snap(r), w, d, c >= 0 && c < com.coppergolemsrevamped.profession.chest_sorter.StorageCategories.ALL.size() ? c : -1, l, h)));

	/** Persistent on the player, copied on respawn. */
	public static final AttachmentType<HighlightSettings> ATTACHMENT = AttachmentRegistry.create(
		CopperGolemsRevamped.id("highlight_settings"), b -> b.persistent(CODEC).copyOnDeath());

	/** Called from the mod initializer: the attachment type must exist before the first player's data is read. */
	public static void init() {
		ATTACHMENT.identifier();
	}

	/** Clamps to 4..32 and rounds to the 2-block step. */
	public static int snap(double range) {
		long r = Math.round(range / STEP) * STEP;
		return (int) Math.max(MIN_RANGE, Math.min(MAX_RANGE, r));
	}

	public static HighlightSettings get(ServerPlayer player) {
		return player.getAttachedOrElse(ATTACHMENT, DEFAULT);
	}

	public static void set(ServerPlayer player, HighlightSettings s) {
		player.setAttached(ATTACHMENT, s);
	}

	public HighlightSettings withCategory(int category) {
		return new HighlightSettings(show, range, throughWalls, debug, category, labels, hideEmpty);
	}

	public HighlightSettings withHideEmpty(boolean hideEmpty) {
		return new HighlightSettings(show, range, throughWalls, debug, category, labels, hideEmpty);
	}

	public HighlightSettings withLabels(boolean labels) {
		return new HighlightSettings(show, range, throughWalls, debug, category, labels, hideEmpty);
	}

	public HighlightSettings with(Show show, int range, boolean walls, boolean debug) {
		return new HighlightSettings(show, snap(range), walls, debug, category, labels, hideEmpty);
	}
}

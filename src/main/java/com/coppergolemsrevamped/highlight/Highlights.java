package com.coppergolemsrevamped.highlight;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.highlight.HighlightSettings.Show;

import it.unimi.dsi.fastutil.ints.IntArrayList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * The per-player highlighter (see superdoc/features/highlights.md). Callers state what a player should see, grouped in
 * named channels ({@link #set}, {@link #flash}); every {@link #TICK_INTERVAL} ticks the service sends only the
 * difference to what the client already shows, as fake display entities that exist for that player alone.
 */
public final class Highlights {
	private Highlights() {}

	public static final int TICK_INTERVAL = 10;
	/** Fake entities per player (a box counts 12); beyond it the farthest are dropped. */
	public static final int MAX_ENTITIES = 1024;
	/** Plan channel: what the registered {@link PlanHighlightSource}s want shown to the player. */
	public static final String PLAN = "plan";
	public static final String DEBUG = "debug";
	/** Timed one-shot highlights ({@link #flash}). */
	public static final String FLASH = "flash";
	private static final long FOREVER = Long.MAX_VALUE;

	private static final class PlayerState {
		ResourceKey<Level> dimension;
		/** The player object: a respawn makes a new one and the client forgot every entity. */
		ServerPlayer owner;
		/** channel -> highlight -> expiry game time. */
		final Map<String, Map<Highlight, Long>> channels = new LinkedHashMap<>();
		/** What the client shows now: highlight -> its entity ids. */
		final Map<Highlight, IntArrayList> sent = new LinkedHashMap<>();
	}

	private static final Map<UUID, PlayerState> STATES = new HashMap<>();
	private static final List<PlanHighlightSource> SOURCES = new CopyOnWriteArrayList<>();

	public static void init() {
		registerSource(new PlanHighlights());
		ServerTickEvents.END_SERVER_TICK.register(Highlights::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			STATES.clear();
			PlanHighlights.forgetAll();
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			STATES.remove(handler.getPlayer().getUUID());
			PlanHighlights.forget(handler.getPlayer().getUUID());
		});
		// reset at once (not at the next tick) so a quick A -> B -> A trip or a respawn leaves no ghosts
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> state(newPlayer));
		ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, destination) -> state(player));
	}

	// ---- API ----

	/** Registers a data source for the Show modes (the sorter registers its plan here). */
	public static void registerSource(PlanHighlightSource source) {
		SOURCES.add(source);
	}

	public static void unregisterSource(PlanHighlightSource source) {
		SOURCES.remove(source);
	}

	/** Replaces everything in {@code channel} for {@code player}; an empty list clears the channel. Applied at the next tick of the service. */
	public static void set(ServerPlayer player, String channel, Collection<Highlight> highlights) {
		if (channel.equals(FLASH)) throw new IllegalArgumentException("the flash channel is reserved for flash()");
		put(player, channel, highlights);
	}

	private static void put(ServerPlayer player, String channel, Collection<Highlight> highlights) {
		PlayerState st = state(player);
		if (highlights.isEmpty()) {
			st.channels.remove(channel);
			return;
		}
		Map<Highlight, Long> m = new LinkedHashMap<>();
		for (Highlight h : highlights) m.put(h, FOREVER);
		st.channels.put(channel, m);
	}

	public static void clear(ServerPlayer player, String channel) {
		set(player, channel, List.of());
	}

	/** Shows {@code highlights} for {@code ticks} ticks, on top of everything else (the "flash" channel; re-flashing renews the time). */
	public static void flash(ServerPlayer player, Collection<Highlight> highlights, int ticks) {
		long until = player.level().getGameTime() + ticks;
		Map<Highlight, Long> m = state(player).channels.computeIfAbsent(FLASH, k -> new LinkedHashMap<>());
		for (Highlight h : highlights) m.put(h, until);
	}

	/** Drops exactly these highlights from the player's flash channel (others, e.g. the Show flash, stay). */
	public static void unflash(ServerPlayer player, Collection<Highlight> highlights) {
		PlayerState st = STATES.get(player.getUUID());
		Map<Highlight, Long> m = st == null ? null : st.channels.get(FLASH);
		if (m == null) return;
		m.keySet().removeAll(highlights);
		if (m.isEmpty()) st.channels.remove(FLASH);
	}

	/** The highlights that should be on screen for the player now (all channels, expired dropped, capped). */
	public static List<Highlight> wanted(ServerPlayer player) {
		PlayerState st = STATES.get(player.getUUID());
		return st == null ? List.of() : wanted(st, player.level().getGameTime(), player.position());
	}

	/** The highlights the client has been sent and not yet told to remove. */
	public static Set<Highlight> sent(ServerPlayer player) {
		PlayerState st = STATES.get(player.getUUID());
		return st == null ? Set.of() : new LinkedHashSet<>(st.sent.keySet());
	}

	/** Entity ids sent and still alive on the player's client. */
	public static int sentEntityCount(ServerPlayer player) {
		PlayerState st = STATES.get(player.getUUID());
		return st == null ? 0 : st.sent.values().stream().mapToInt(IntArrayList::size).sum();
	}

	// ---- pure logic ----

	/** Plan labels show only within this angle of the player's look direction (user request: only when looking in the general direction). */
	public static final double LABEL_CONE_DEGREES = 50;
	public static final double LABEL_CONE_COS = Math.cos(Math.toRadians(LABEL_CONE_DEGREES));
	/** Labels this close (blocks) always show. */
	public static final double LABEL_NEAR = 3;

	/** Whether a label at {@code at} is shown to a viewer at {@code eye} looking along {@code look}: near, or within the cone. */
	public static boolean labelVisible(Vec3 eye, Vec3 look, Vec3 at) {
		Vec3 d = at.subtract(eye);
		double len = d.length();
		if (len <= LABEL_NEAR) return true;
		double ll = look.length();
		return ll > 0 && d.dot(look) / (len * ll) >= LABEL_CONE_COS;
	}

	/** Labels of a hall show only while {@code lowestY - 1 <= playerY <= highestY + 1} (area block Y range; not through floors). */
	public static boolean labelHeightVisible(int lowestY, int highestY, int playerY) {
		return lowestY - 1 <= playerY && playerY <= highestY + 1;
	}

	public record Diff<T>(List<T> add, List<T> remove) {}

	/** What to send to go from {@code sent} to {@code wanted}: new items to add, vanished items to remove. */
	public static <T> Diff<T> diff(Collection<T> sent, Collection<T> wanted) {
		Set<T> have = new HashSet<>(sent), want = new HashSet<>(wanted);
		List<T> add = new ArrayList<>(), remove = new ArrayList<>();
		for (T t : new LinkedHashSet<>(wanted)) if (!have.contains(t)) add.add(t);
		for (T t : sent) if (!want.contains(t)) remove.add(t);
		return new Diff<>(add, remove);
	}

	/** Keeps the nearest highlights to {@code from} while their entity cost fits {@code maxEntities}; the rest is dropped. */
	public static List<Highlight> cap(Collection<Highlight> all, int maxEntities, Vec3 from) {
		List<Highlight> sorted = new ArrayList<>(all);
		sorted.sort(Comparator.comparingDouble(h -> h.distanceSqr(from.x, from.y, from.z)));
		List<Highlight> kept = new ArrayList<>();
		int used = 0;
		for (int pass = 0; pass < 2; pass++) { // outlines first, text labels after: a full budget drops labels before outlines
			for (Highlight h : sorted) {
				if ((h.kind() == Highlight.Kind.TEXT) != (pass == 1)) continue;
				if (used + h.entityCount() > maxEntities) continue;
				used += h.entityCount();
				kept.add(h);
			}
		}
		return kept;
	}

	// ---- service ----

	private static PlayerState state(ServerPlayer player) {
		PlayerState st = STATES.computeIfAbsent(player.getUUID(), k -> new PlayerState());
		ResourceKey<Level> dim = player.level().dimension();
		if (st.owner != player || (st.dimension != null && !st.dimension.equals(dim))) {
			// a respawn in the same dimension keeps the client's level, so tell it to drop what it still shows
			if (!st.sent.isEmpty()) {
				IntArrayList ids = new IntArrayList();
				for (IntArrayList l : st.sent.values()) ids.addAll(l);
				send(player, new ClientboundRemoveEntitiesPacket(ids));
			}
			st.channels.clear();
			st.sent.clear();
		}
		st.dimension = dim;
		st.owner = player;
		return st;
	}

	private static List<Highlight> wanted(PlayerState st, long now, Vec3 from) {
		for (Map<Highlight, Long> m : st.channels.values()) m.values().removeIf(t -> t <= now);
		st.channels.values().removeIf(Map::isEmpty);
		// the Show flash has priority over everything else in the budget
		Map<Highlight, Long> fl = st.channels.get(FLASH);
		List<Highlight> flash = fl == null ? List.of() : cap(fl.keySet(), MAX_ENTITIES, from);
		Set<Highlight> rest = new LinkedHashSet<>();
		// focus mode: while a flash is on, the plan outlines and labels are hidden so only the flashed chest(s) show
		for (Map.Entry<String, Map<Highlight, Long>> en : st.channels.entrySet()) {
			if (fl != null && en.getKey().equals(PLAN)) continue;
			rest.addAll(en.getValue().keySet());
		}
		rest.removeAll(flash);
		int used = 0;
		for (Highlight f : flash) used += f.entityCount();
		List<Highlight> out = new ArrayList<>(flash);
		out.addAll(cap(rest, MAX_ENTITIES - used, from));
		return out;
	}

	static void tick(MinecraftServer server) {
		if (server.getTickCount() % TICK_INTERVAL != 0) return;
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			try {
				update(p);
			} catch (RuntimeException e) {
				CopperGolemsRevamped.LOGGER.warn("Highlight update failed for a player", e);
			}
		}
	}

	/** One service step for a player: refresh the plan and debug channels from the settings, then send the difference. */
	public static void update(ServerPlayer player) {
		if (!(player.level() instanceof ServerLevel level)) return;
		HighlightSettings s = HighlightSettings.get(player);
		PlayerState cur = STATES.get(player.getUUID());
		if (s.show() == Show.OFF && !s.debug() && (cur == null || (cur.channels.isEmpty() && cur.sent.isEmpty()))) return;
		if (s.show() != Show.OFF && !SOURCES.isEmpty()) {
			List<Highlight> plan = new ArrayList<>();
			for (PlanHighlightSource src : SOURCES) plan.addAll(src.collect(player, s));
			// no per-highlight range filter: the sources apply the range to the whole hall (the entity cap still applies)
			plan.replaceAll(h -> h.withThroughWalls(s.throughWalls()));
			Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
			plan.removeIf(h -> h.kind() == Highlight.Kind.TEXT && !labelVisible(eye, look, h.at() != null ? h.at() : Vec3.atCenterOf(h.a())));
			put(player, PLAN, plan);
		} else {
			STATES.computeIfPresent(player.getUUID(), (k, v) -> {
				v.channels.remove(PLAN);
				return v;
			});
		}
		if (s.debug()) put(player, DEBUG, DebugHighlights.collect(level, player));
		else STATES.computeIfPresent(player.getUUID(), (k, v) -> {
			v.channels.remove(DEBUG);
			return v;
		});
		sync(player);
	}

	/** Sends the adds and removes that bring the client to {@link #wanted}. */
	public static void sync(ServerPlayer player) {
		if (!(player.level() instanceof ServerLevel level)) return;
		PlayerState st = state(player);
		Diff<Highlight> d = diff(st.sent.keySet(), wanted(st, level.getGameTime(), player.position()));
		List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
		if (!d.remove().isEmpty()) {
			IntArrayList ids = new IntArrayList();
			for (Highlight h : d.remove()) ids.addAll(st.sent.remove(h));
			packets.add(new ClientboundRemoveEntitiesPacket(ids));
		}
		for (Highlight h : d.add()) {
			IntArrayList ids = new IntArrayList();
			// view range grows with the distance (units of 64 blocks) so a far flash renders as far as the client allows
			float view = Math.max(2f, (float) Math.ceil(Math.sqrt(h.distanceSqr(player.getX(), player.getY(), player.getZ())) / 64.0) + 1);
			List<FakeDisplays.Piece> pieces = FakeDisplays.build(level, h, view);
			for (FakeDisplays.Piece piece : pieces) {
				ids.add(piece.id());
				packets.addAll(piece.add());
			}
			st.sent.put(h, ids); // recorded before sending, so nothing sent is ever forgotten
		}
		for (int i = 0; i < packets.size(); i += BUNDLE) {
			send(player, new ClientboundBundlePacket(packets.subList(i, Math.min(packets.size(), i + BUNDLE))));
		}
	}

	/** Packets per bundle (the protocol limit is 4096). */
	private static final int BUNDLE = 4000;

	/** Forgets a player's state without sending anything (tests, after the player is gone). */
	public static void forget(ServerPlayer player) {
		STATES.remove(player.getUUID());
	}

	private static void send(ServerPlayer player, Packet<? super ClientGamePacketListener> packet) {
		if (player.connection != null) player.connection.send(packet);
	}

}

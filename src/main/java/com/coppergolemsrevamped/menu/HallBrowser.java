package com.coppergolemsrevamped.menu;

import com.coppergolemsrevamped.profession.chest_sorter.AutoSorters;
import com.coppergolemsrevamped.profession.chest_sorter.StorageCategories;
import com.coppergolemsrevamped.profession.chest_sorter.StoragePlan;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The data side of the storage hall browser ({@link HallMenu}): finds the nearest Auto-sort hall and aggregates what its
 * containers hold. Read-only and never loads a chunk. See superdoc/features/hall-browser.md.
 */
public final class HallBrowser {
	/** A hall is offered when its area is within this many blocks of the player. */
	public static final double RANGE = 128;
	/** An open browser keeps its hall until the player is this far from it (hysteresis, so the edge does not flicker). */
	public static final double KEEP_RANGE = 160;
	/** The listing of a hall is shared between viewers and rebuilt at most this often. */
	public static final int CACHE_TICKS = 20;
	/** Cached listings older than this are dropped (halls nobody looks at any more). */
	static final int EVICT_TICKS = 200;

	private HallBrowser() {}

	/** A container of the hall: its position, the other half of a double chest (or null) and the live container. */
	public record Chest(BlockPos pos, @Nullable BlockPos other, Container container) {}

	/** One distinct item (item + components): total count, stacks, and the count per chest holding it (indices into {@link Listing#chests}). */
	public static final class Entry {
		public final ItemStack proto;
		public long total;
		public int stacks;
		public final Map<Integer, Integer> perChest = new LinkedHashMap<>();
		final String name;
		final String id;

		Entry(ItemStack proto) {
			this.proto = proto;
			this.name = proto.getHoverName().getString();
			this.id = BuiltInRegistries.ITEM.getKey(proto.getItem()).toString();
		}

		public String name() {
			return name;
		}

		/** Name substring; the registry id path, or the full id when the query has a ':' (so "mine" does not match every vanilla item). */
		boolean matches(String lowerQuery) {
			if (lowerQuery.isEmpty() || name.toLowerCase(Locale.ROOT).contains(lowerQuery)) return true;
			return (lowerQuery.indexOf(':') >= 0 ? id : id.substring(id.indexOf(':') + 1)).contains(lowerQuery);
		}
	}

	/** The aggregated contents of a hall at one moment. {@code entries} is in first-seen order; sort with {@link #sorted}. */
	public record Listing(UUID golem, BlockPos input, AABB box, long tick, List<Chest> chests, List<Entry> entries) {}

	/** The hall found for a player: the registry entry plus its (cached) listing. */
	public record Found(AutoSorters.Entry hall, Listing listing, double distance) {}

	private static final Map<UUID, Listing> CACHE = new HashMap<>();

	/** Drops cached listings (tests, server stop). */
	public static void clearCache() {
		CACHE.clear();
	}

	/** Distance from {@code p} to the nearest point of {@code box} (0 inside). */
	static double distanceTo(AABB box, Vec3 p) {
		double dx = Math.max(Math.max(box.minX - p.x, 0), p.x - box.maxX);
		double dy = Math.max(Math.max(box.minY - p.y, 0), p.y - box.maxY);
		double dz = Math.max(Math.max(box.minZ - p.z, 0), p.z - box.maxZ);
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	/**
	 * The nearest Auto-sort hall of the player's dimension whose area is within {@code range} blocks and fully loaded
	 * (never loads chunks), or null. Ties go to the smaller golem UUID.
	 */
	public static AutoSorters.@Nullable Entry nearest(ServerPlayer player, double range) {
		if (!(player.level() instanceof ServerLevel level)) return null;
		Vec3 me = player.position();
		AutoSorters.Entry best = null;
		double bestD = Double.MAX_VALUE;
		for (AutoSorters.Entry e : AutoSorters.halls(level, new AABB(me, me).inflate(range), null)) {
			double d = distanceTo(e.box(), me);
			if (d > range || !StoragePlan.areaLoaded(level, e.box())) continue;
			if (d < bestD || (d == bestD && best != null && e.golem().compareTo(best.golem()) < 0)) {
				best = e;
				bestD = d;
			}
		}
		return best;
	}

	/**
	 * The hall for a browser: {@code current} while it is still registered, loaded and within {@link #KEEP_RANGE}, else the
	 * nearest hall within {@link #RANGE}, else null ("No storage hall nearby").
	 */
	public static @Nullable Found resolve(ServerPlayer player, @Nullable UUID current) {
		if (!(player.level() instanceof ServerLevel level)) return null;
		Vec3 me = player.position();
		AutoSorters.Entry e = null;
		if (current != null) {
			for (AutoSorters.Entry c : AutoSorters.halls(level, new AABB(me, me).inflate(KEEP_RANGE), null)) {
				if (c.golem().equals(current) && distanceTo(c.box(), me) <= KEEP_RANGE && StoragePlan.areaLoaded(level, c.box())) e = c;
			}
		}
		if (e == null) e = nearest(player, RANGE);
		if (e == null) return null;
		return new Found(e, listing(level, e), distanceTo(e.box(), me));
	}

	/** The hall's listing, cached for {@link #CACHE_TICKS} ticks and shared between viewers. */
	public static Listing listing(ServerLevel level, AutoSorters.Entry hall) {
		long now = level.getGameTime();
		Listing l = CACHE.get(hall.golem());
		if (l != null && now >= l.tick() && now - l.tick() < CACHE_TICKS && l.box().equals(hall.box())) return l;
		CACHE.values().removeIf(c -> now < c.tick() || now - c.tick() > EVICT_TICKS);
		l = scan(level, hall, now);
		CACHE.put(hall.golem(), l);
		return l;
	}

	/**
	 * Scans every chest and barrel of the area (plus the input chest, which is part of the hall; a double chest is one
	 * container with both halves listed) and merges equal stacks (same item and components) into entries.
	 */
	static Listing scan(ServerLevel level, AutoSorters.Entry hall, long now) {
		AABB box = hall.box();
		List<Chest> chests = new ArrayList<>();
		Set<Long> seen = new HashSet<>();
		List<BlockPos> candidates = new ArrayList<>();
		for (int cx = (int) Math.floor(box.minX) >> 4; cx <= (int) Math.floor(box.maxX - 1e-6) >> 4; cx++) {
			for (int cz = (int) Math.floor(box.minZ) >> 4; cz <= (int) Math.floor(box.maxZ - 1e-6) >> 4; cz++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
				if (chunk == null) continue;
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					BlockPos p = be.getBlockPos();
					if ((be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity) && box.contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5)) candidates.add(p.immutable());
				}
			}
		}
		if (hall.input() != null) candidates.add(hall.input());
		candidates.sort(Comparator.comparingLong(BlockPos::asLong)); // stable listing order
		for (BlockPos p : candidates) {
			if (seen.contains(p.asLong())) continue;
			if (!com.coppergolemsrevamped.ai.Interact.loaded(level, p)) continue;
			BlockPos other = otherHalf(level, p);
			if (other != null && level.getChunkSource().getChunkNow(other.getX() >> 4, other.getZ() >> 4) == null) continue; // never load the other half's chunk
			Container c = TransporterLogic.containerAt(level, p);
			if (c == null) continue;
			seen.add(p.asLong());
			if (other != null) seen.add(other.asLong());
			chests.add(new Chest(p, other, c));
		}
		Map<Integer, List<Entry>> buckets = new HashMap<>();
		List<Entry> entries = new ArrayList<>();
		for (int i = 0; i < chests.size(); i++) {
			Container c = chests.get(i).container();
			for (int s = 0; s < c.getContainerSize(); s++) {
				ItemStack st = c.getItem(s);
				if (st.isEmpty()) continue;
				List<Entry> bucket = buckets.computeIfAbsent(ItemStack.hashItemAndComponents(st), k -> new ArrayList<>(1));
				Entry e = null;
				for (Entry b : bucket) {
					if (ItemStack.isSameItemSameComponents(b.proto, st)) {
						e = b;
						break;
					}
				}
				if (e == null) {
					e = new Entry(st.copyWithCount(1));
					bucket.add(e);
					entries.add(e);
				}
				e.total += st.getCount();
				e.stacks++;
				e.perChest.merge(i, st.getCount(), Integer::sum);
			}
		}
		return new Listing(hall.golem(), hall.input() == null ? BlockPos.ZERO : hall.input(), box, now, chests, entries);
	}

	private static @Nullable BlockPos otherHalf(ServerLevel level, BlockPos p) {
		BlockState st = level.getBlockState(p);
		if (!(st.getBlock() instanceof ChestBlock) || !st.hasProperty(ChestBlock.TYPE) || st.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
		BlockPos o = p.relative(ChestBlock.getConnectedDirection(st));
		BlockState os = level.getBlockState(o);
		boolean pair = os.is(st.getBlock()) && os.getValue(ChestBlock.TYPE) == st.getValue(ChestBlock.TYPE).getOpposite()
			&& os.getValue(ChestBlock.FACING) == st.getValue(ChestBlock.FACING);
		return pair ? o : null;
	}

	// ---- search and sort ----

	public enum Sort {
		CATEGORY("Category"), COUNT("Count"), NAME("A-Z");

		public final String label;

		Sort(String label) {
			this.label = label;
		}

		public Sort next() {
			return values()[(ordinal() + 1) % values().length];
		}

		public Sort previous() {
			return values()[(ordinal() + values().length - 1) % values().length];
		}
	}

	/** Entries matching {@code search} (case-insensitive substring of the name or registry id; blank = all) in {@code sort} order. */
	public static List<Entry> sorted(Listing l, String search, Sort sort) {
		String q = search.trim().toLowerCase(Locale.ROOT);
		List<Entry> out = new ArrayList<>();
		for (Entry e : l.entries()) if (e.matches(q)) out.add(e);
		Comparator<Entry> byName = Comparator.comparing((Entry e) -> e.name.toLowerCase(Locale.ROOT)).thenComparing(e -> e.id);
		out.sort(switch (sort) {
			case CATEGORY -> Comparator.<Entry>comparingInt(e -> {
				StorageCategories.Slot s = StorageCategories.classify(e.proto);
				return s.cat() * 1000 + s.sub();
			}).thenComparing(byName);
			case COUNT -> Comparator.<Entry>comparingLong(e -> -e.total).thenComparing(byName);
			case NAME -> byName;
		});
		return out;
	}

	/** Positions of the chests holding {@code e}, both halves of a double chest. */
	public static List<BlockPos> positions(Listing l, Entry e) {
		List<BlockPos> out = new ArrayList<>();
		for (int i : e.perChest.keySet()) {
			Chest c = l.chests().get(i);
			out.add(c.pos());
			if (c.other() != null) out.add(c.other());
		}
		return out;
	}
}

package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.ai.Interact;
import com.coppergolemsrevamped.ai.TransferBudget;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.profession.cleaner.CleanerLogic;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.animal.golem.CopperGolem;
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
 * Chest Sorter work loop: input chest -> carry -> an area chest that holds, or was seen holding, the item.
 * It only takes what it can place, so the carry never holds something without a home. The Transporter's helpers do the
 * moving (carry slots, budgeted take/insert, Keep layout, lid, walking).
 */
public final class ChestSorterLogic {
	private ChestSorterLogic() {}

	static final int RETRY_TICKS = 40;
	static final double SPEED = 1.0;
	/** Vertical reach in blocks (above or below): stacks of chests 5-6 high work from the floor. See chest-sorter.md, Reach. */
	static final int REACH = ChestSorterProfession.REACH;

	private enum Mode { TAKE, DELIVER, BACK }

	/** Transient per-golem state; the persistent state is only GolemData items + assignments. */
	private static final class State {
		int cooldown;
		@Nullable BlockPos target;
		Mode mode = Mode.TAKE;
		/** A take cut short by the transfer budget goes on before the carry is delivered. */
		boolean loading;
		final Interact.Approach walk = new Interact.Approach();
	}

	private static final Map<CopperGolem, State> STATES = new WeakHashMap<>();

	/** Drops this golem's transient state ({@link com.coppergolemsrevamped.profession.Profession.Forget}). */
	public static void forget(CopperGolem golem) {
		STATES.remove(golem);
	}

	/**
	 * A container in the area (both halves of a double chest are one). {@code held} are the containers whose contents
	 * count for matching and {@code seen} the item ids remembered for it: just its own, or with "Stack vertically" those
	 * of its whole vertical stack (see {@link #destinations}). Room is always {@code container}'s own.
	 */
	public record Dest(BlockPos pos, Container container, Set<Identifier> seen, List<Container> held) {}

	/** The sorter's carry slots: a live view of the first {@link ChestSorterProfession#CARRY_SLOTS} items. */
	public static List<ItemStack> carry(GolemData data) {
		return data.items.subList(0, Math.min(ChestSorterProfession.CARRY_SLOTS, data.items.size()));
	}

	public static void tick(ServerLevel level, CopperGolem golem, GolemData data) {
		State s = STATES.computeIfAbsent(golem, g -> new State());
		if (s.cooldown > 0) {
			s.cooldown--;
			return;
		}
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		Container src = in == null ? null : TransporterLogic.containerAt(level, in);
		if (src == null || box == null) {
			golem.getNavigation().stop();
			s.target = null;
			s.cooldown = RETRY_TICKS;
			return;
		}
		List<ItemStack> carry = carry(data);
		if (s.target == null) {
			if (s.loading || TransporterLogic.isEmpty(carry)) {
				s.mode = Mode.TAKE;
				s.target = in;
			} else {
				Dest d = pick(golem, carry, destinations(level, box, in, data), data);
				s.mode = d == null ? Mode.BACK : Mode.DELIVER; // nothing in the area takes the carry any more: back to the input
				s.target = d == null ? in : d.pos();
			}
		}
		BlockPos target = s.target;
		if (!Interact.approach(level, golem, target, s.walk, SPEED, REACH)) return;
		golem.getLookControl().setLookAt(Vec3.atCenterOf(target));
		switch (s.mode) {
			case TAKE -> take(level, golem, data, s, src, in, box, carry);
			case DELIVER -> deliver(level, golem, data, s, box, in, carry);
			case BACK -> insertBack(level, golem, s, src, in, carry);
		}
		GolemData.save(golem, data);
	}

	private static void take(ServerLevel level, CopperGolem golem, GolemData data, State s, Container src, BlockPos in, AABB box, List<ItemStack> carry) {
		boolean loading = s.loading;
		boolean moved = takePlaceable(level, golem, src, carry, destinations(level, box, in, data), data) > 0;
		if (moved) Interact.openChest(level, golem, in, Interact.Action.TAKE, Interact.TALL_CLOSE_DIST);
		if (TransferBudget.exhausted(level, golem)) {
			// budget used up, not "chest empty": stay, keep the lid open and go on next window
			s.loading = true;
			Interact.openChest(level, golem, in, Interact.Action.TAKE, Interact.TALL_CLOSE_DIST);
			s.cooldown = TransferBudget.waitTicks(level);
			return;
		}
		s.loading = false;
		s.cooldown = moved || loading ? Interact.OPEN_TICKS : RETRY_TICKS;
		s.target = null;
		if (moved || loading) s.walk.reset();
	}

	private static void deliver(ServerLevel level, CopperGolem golem, GolemData data, State s, AABB box, BlockPos in, List<ItemStack> carry) {
		BlockPos pos = s.target;
		List<Dest> dests = destinations(level, box, in, data);
		Dest here = null;
		for (Dest d : dests) if (d.pos().equals(pos)) here = d;
		// the carry stacks that belong in this container (others wait for their own trip)
		List<Integer> idx = new ArrayList<>();
		List<ItemStack> sub = new ArrayList<>();
		if (here != null) {
			for (int i = 0; i < carry.size(); i++) {
				ItemStack st = carry.get(i);
				if (st.isEmpty()) continue;
				for (Dest t : targets(dests, st, data)) {
					if (t.pos().equals(pos)) {
						idx.add(i);
						sub.add(st);
					}
				}
			}
		}
		boolean fresh = here != null && data.autoSort && here.container().isEmpty();
		if (fresh && !sub.isEmpty()) { // an empty chest takes one group (or one ungrouped item type) only in auto mode
			ItemStack first = sub.get(0);
			for (int k = sub.size() - 1; k > 0; k--) {
				if (!sameKind(sub.get(k), first)) {
					sub.remove(k);
					idx.remove(k);
				}
			}
		}
		if (sub.isEmpty()) { // the chest changed meanwhile: choose again
			s.target = null;
			s.walk.reset();
			s.cooldown = 5;
			return;
		}
		int moved = TransferBudget.insert(level, golem, sub, here.container(), store(data, here.container()));
		for (int k = 0; k < idx.size(); k++) carry.set(idx.get(k), sub.get(k));
		if (moved > 0) Interact.openChest(level, golem, pos, Interact.Action.INSERT, Interact.TALL_CLOSE_DIST);
		if (TransporterLogic.isEmpty(sub)) {
			s.target = null;
			s.walk.reset();
			s.cooldown = Interact.OPEN_TICKS;
		} else if (TransferBudget.exhausted(level, golem)) { // cut short, not "chest full": go on next window
			Interact.openChest(level, golem, pos, Interact.Action.INSERT, Interact.TALL_CLOSE_DIST);
			s.cooldown = TransferBudget.waitTicks(level);
		} else { // the chest filled up meanwhile: choose again
			s.target = null;
			s.walk.reset();
			s.cooldown = moved > 0 ? Interact.OPEN_TICKS : 5;
		}
	}

	private static void insertBack(ServerLevel level, CopperGolem golem, State s, Container src, BlockPos in, List<ItemStack> carry) {
		if (TransferBudget.insert(level, golem, carry, src, false) > 0) Interact.openChest(level, golem, in, Interact.Action.INSERT, Interact.TALL_CLOSE_DIST);
		if (TransporterLogic.isEmpty(carry)) {
			s.target = null;
			s.walk.reset();
			s.cooldown = Interact.OPEN_TICKS;
		} else if (TransferBudget.exhausted(level, golem)) {
			Interact.openChest(level, golem, in, Interact.Action.INSERT, Interact.TALL_CLOSE_DIST);
			s.cooldown = TransferBudget.waitTicks(level);
		} else {
			s.cooldown = RETRY_TICKS; // the input chest is full too: the stacks stay and are retried
			s.target = null;
		}
	}

	/**
	 * Takes from {@code src} only items some area chest can place, and at most what fits there (minus what is already
	 * carried of that type); Keep layout (taking) leaves 1 per slot. Budgeted. Returns the number of items moved.
	 */
	static int takePlaceable(ServerLevel level, CopperGolem golem, Container src, List<ItemStack> carry, List<Dest> dests, GolemData data) {
		int total = 0;
		// auto sort: at most one group (or ungrouped item type) that has no holding chest yet (it needs an empty chest) per
		// trip, so one empty chest is never promised to two groups; a type already in the carry that has no holder counts too
		ItemStack homeless = ItemStack.EMPTY;
		if (data.autoSort) for (ItemStack c : carry) if (!c.isEmpty() && holders(dests, c, data).isEmpty()) homeless = c;
		for (int i = 0; i < src.getContainerSize() && !TransferBudget.exhausted(level, golem); i++) {
			ItemStack in = src.getItem(i);
			if (in.isEmpty()) continue;
			if (data.autoSort && holders(dests, in, data).isEmpty()) {
				if (!homeless.isEmpty() && !sameKind(homeless, in)) continue;
				homeless = in;
			}
			int avail = TransporterLogic.takeable(src, in, data.keepLayoutTake);
			int fit = room(dests, in, data) - carried(carry, in);
			int n = Math.min(Math.min(avail, fit), TransferBudget.remaining(level, golem));
			if (n <= 0) continue;
			SimpleContainer tmp = new SimpleContainer(1);
			tmp.setItem(0, in.copyWithCount(n));
			int moved = TransporterLogic.takeAll(tmp, carry, n);
			if (moved <= 0) continue;
			src.setItem(i, moved == in.getCount() ? ItemStack.EMPTY : in.copyWithCount(in.getCount() - moved));
			TransferBudget.spend(level, golem, moved);
			total += moved;
		}
		if (total > 0) src.setChanged();
		return total;
	}

	/** Auto sort: same item type, or the same primary group ({@link ItemGroups#primary}); they share one home chest. */
	private static boolean sameKind(ItemStack a, ItemStack b) {
		if (ItemStack.isSameItem(a, b)) return true;
		Object g = ItemGroups.primary(a);
		return g != null && g == ItemGroups.primary(b);
	}

	private static int carried(List<ItemStack> carry, ItemStack like) {
		int n = 0;
		for (ItemStack c : carry) if (!c.isEmpty() && ItemStack.isSameItemSameComponents(c, like)) n += c.getCount();
		return n;
	}

	/** True when some slot of {@code c} holds the same item type ({@link ItemStack#isSameItem}, as vanilla's sorter). */
	static boolean holds(Container c, ItemStack stack) {
		for (int i = 0; i < c.getContainerSize(); i++) {
			ItemStack cur = c.getItem(i);
			if (!cur.isEmpty() && ItemStack.isSameItem(cur, stack)) return true;
		}
		return false;
	}

	private static Identifier id(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem());
	}

	/** The containers {@code stack} may go to by content: those that hold the item type now or were seen holding it, and have room. */
	static List<Dest> holders(List<Dest> dests, ItemStack stack, GolemData data) {
		List<Dest> same = new ArrayList<>();
		for (Dest d : dests) if (matches(d, stack, data.groupSimilar && !data.autoSort) && TransporterLogic.roomFor(d.container(), stack, store(data, d.container())) > 0) same.add(d);
		if (!data.autoSort || !same.isEmpty()) return same;
		// auto sort: a chest is one group, so with no exact holder any chest holding an item of the group will do
		for (Dest d : dests) if (matches(d, stack, true) && TransporterLogic.roomFor(d.container(), stack, store(data, d.container())) > 0) same.add(d);
		return same;
	}

	/** {@link #holders}; with Auto sort and no holder with room, the one empty "home" chest ({@link #home}) if there is one. */
	static List<Dest> targets(List<Dest> dests, ItemStack stack, GolemData data) {
		List<Dest> same = holders(dests, stack, data);
		if (!same.isEmpty() || !data.autoSort) return same;
		Dest home = home(dests, stack);
		return home == null ? same : List.of(home);
	}

	/** Keep layout (storing) applies, except that Auto sort may fill an empty chest (Store protects non-empty chests' layouts). */
	private static boolean store(GolemData data, Container c) {
		return data.keepLayoutStore && !(data.autoSort && c.isEmpty());
	}

	/** An empty destination: nothing in it or its vertical stack, and nothing remembered for it. */
	private static boolean free(Dest d) {
		if (!d.seen().isEmpty()) return false;
		for (Container c : d.held()) if (!c.isEmpty()) return false;
		return true;
	}

	/** The lowest creative-order index among the items {@code d} holds or remembers (what the chest "is" for ordering). */
	private static int type(Dest d) {
		int t = Integer.MAX_VALUE;
		for (Container c : d.held()) for (int i = 0; i < c.getContainerSize(); i++) if (!c.getItem(i).isEmpty()) t = Math.min(t, ItemOrder.of(c.getItem(i).getItem()));
		for (Identifier id : d.seen()) t = Math.min(t, ItemOrder.of(BuiltInRegistries.ITEM.getValue(id)));
		return t;
	}

	/**
	 * Auto sort: the empty chest that becomes the home of {@code stack}; {@code dests} is in reading order
	 * ({@link #destinations}). Overflow (a chest holds the item or one of its group): the first empty chest after the last such chest, else
	 * the first empty one. New type: the first empty chest between the last occupied chest whose type sorts before the item
	 * (pred) and the first occupied one whose type sorts after it (succ); none there: the first empty after pred, else the
	 * last empty before pred. Null when no chest is empty.
	 */
	private static @Nullable Dest home(List<Dest> dests, ItemStack stack) {
		int n = dests.size();
		int ox = ItemOrder.of(stack.getItem());
		int last = -1;
		int pred = -1;
		int succ = n;
		for (int i = 0; i < n; i++) {
			Dest d = dests.get(i);
			if (free(d)) continue;
			if (matches(d, stack, true)) last = i; // the item's group (an ungrouped item: itself)
			int t = type(d);
			if (t < ox) pred = i;
			else if (t > ox && succ == n) succ = i;
		}
		if (last >= 0) {
			for (int i = last + 1; i < n; i++) if (free(dests.get(i))) return dests.get(i);
			for (int i = 0; i < last; i++) if (free(dests.get(i))) return dests.get(i);
			return null;
		}
		for (int i = pred + 1; i < succ; i++) if (free(dests.get(i))) return dests.get(i);
		for (int i = succ; i < n; i++) if (free(dests.get(i))) return dests.get(i); // nothing between: after pred, anywhere later
		for (int i = pred - 1; i >= 0; i--) if (free(dests.get(i))) return dests.get(i);
		return null;
	}

	/** Reading order key of {@code p}: along the area's longer horizontal axis from {@code area_a}, then the other axis, then y top to bottom. */
	private static long[] readingKey(BlockPos p, BlockPos a, BlockPos b) {
		int dx = b.getX() - a.getX();
		int dz = b.getZ() - a.getZ();
		boolean xFirst = Math.abs(dx) >= Math.abs(dz);
		long px = (long) (p.getX() - a.getX()) * (dx < 0 ? -1 : 1);
		long pz = (long) (p.getZ() - a.getZ()) * (dz < 0 ? -1 : 1);
		return new long[] {xFirst ? px : pz, xFirst ? pz : px, -p.getY()};
	}

	/** The exact item is held or remembered; with {@code grouped} also any item of a shared {@link ItemGroups group}. */
	private static boolean matches(Dest d, ItemStack stack, boolean grouped) {
		for (Container c : d.held()) if (holds(c, stack)) return true;
		if (d.seen().contains(id(stack))) return true;
		if (!grouped) return false;
		for (Container c : d.held()) {
			for (int i = 0; i < c.getContainerSize(); i++) {
				ItemStack cur = c.getItem(i);
				if (!cur.isEmpty() && ItemGroups.similar(cur, stack)) return true;
			}
		}
		for (Identifier seen : d.seen()) if (ItemGroups.similar(BuiltInRegistries.ITEM.getValue(seen).getDefaultInstance(), stack)) return true;
		return false;
	}

	/** Total room for {@code stack} in its {@link #targets}. */
	static int room(List<Dest> dests, ItemStack stack, GolemData data) {
		int n = 0;
		for (Dest d : targets(dests, stack, data)) n += TransporterLogic.roomFor(d.container(), stack, store(data, d.container()));
		return n;
	}

	/** The nearest target of the first carried stack that has one, or null when none of the carry can be placed. */
	private static @Nullable Dest pick(CopperGolem golem, List<ItemStack> carry, List<Dest> dests, GolemData data) {
		for (ItemStack st : carry) {
			if (st.isEmpty()) continue;
			Dest best = null;
			double bd = Double.MAX_VALUE;
			for (Dest d : targets(dests, st, data)) {
				double dd = golem.distanceToSqr(Vec3.atCenterOf(d.pos()));
				if (dd < bd) {
					bd = dd;
					best = d;
				}
			}
			if (best != null) return best;
		}
		return null;
	}

	/**
	 * Every chest and barrel block entity inside the area box in loaded chunks ({@link ChestBlockEntity} covers regular,
	 * trapped and copper chests; hoppers, furnaces, shulker boxes etc. are ignored), except the input chest. A double chest is listed once.
	 * With {@code data.stackVertically}, destinations in one x/z column with contiguous y (by listed position, so a double
	 * chest by its smaller half) share what they hold and remember ({@link Dest#held}, {@link Dest#seen}).
	 */
	public static List<Dest> destinations(ServerLevel level, AABB box, BlockPos input, GolemData data) {
		List<Dest> raw = new ArrayList<>();
		for (int cx = Mth.floor(box.minX) >> 4; cx <= Mth.floor(box.maxX - 1e-6) >> 4; cx++) {
			for (int cz = Mth.floor(box.minZ) >> 4; cz <= Mth.floor(box.maxZ - 1e-6) >> 4; cz++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
				if (chunk == null) continue;
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					BlockPos p = be.getBlockPos();
					if (!(be instanceof ChestBlockEntity || be instanceof BarrelBlockEntity) || !box.contains(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5)) continue;
					BlockPos other = otherHalf(level, p);
					if (p.equals(input) || input.equals(other)) continue;
					// a double chest counts once: keep the half with the smaller position
					if (other != null && other.asLong() < p.asLong() && box.contains(other.getX() + 0.5, other.getY() + 0.5, other.getZ() + 0.5)) continue;
					Container c = TransporterLogic.containerAt(level, p);
					if (c == null) continue;
					Set<Identifier> seen = Set.of();
					if (data.rememberItems) {
						seen = data.seenItems.computeIfAbsent(p.asLong(), k -> new HashSet<>());
						for (int i = 0; i < c.getContainerSize(); i++) if (!c.getItem(i).isEmpty()) seen.add(id(c.getItem(i)));
					}
					raw.add(new Dest(p.immutable(), c, seen, List.of(c)));
				}
			}
		}
		BlockPos ca = data.assignments.get("area_a");
		BlockPos cb = data.assignments.get("area_b");
		if (ca == null || cb == null) {
			ca = BlockPos.containing(box.minX, box.minY, box.minZ);
			cb = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
		}
		final BlockPos ra = ca;
		final BlockPos rb = cb;
		raw.sort((x, y) -> Arrays.compare(readingKey(x.pos(), ra, rb), readingKey(y.pos(), ra, rb)));
		if (data.autoSort) ItemOrder.ensure(level);
		if (!data.stackVertically) return raw;
		Map<BlockPos, Dest> at = new HashMap<>();
		for (Dest d : raw) at.put(d.pos(), d);
		List<Dest> out = new ArrayList<>();
		for (Dest d : raw) {
			List<Container> held = new ArrayList<>();
			Set<Identifier> seen = new HashSet<>();
			for (int dir : new int[] {1, -1}) {
				for (Dest o = d; o != null; o = at.get(o.pos().offset(0, dir, 0))) {
					if (dir == 1 || o != d) { held.add(o.container()); seen.addAll(o.seen()); }
				}
			}
			out.add(new Dest(d.pos(), d.container(), seen, held));
		}
		return out;
	}

	private static @Nullable BlockPos otherHalf(ServerLevel level, BlockPos p) {
		BlockState st = level.getBlockState(p);
		if (!(st.getBlock() instanceof ChestBlock) || !st.hasProperty(ChestBlock.TYPE) || st.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
		return p.relative(ChestBlock.getConnectedDirection(st));
	}

	/** Status line for the Status tab. */
	public static String status(CopperGolem golem) {
		State s = STATES.get(golem);
		if (s == null) return "Sorting items into the area's chests";
		return switch (s.mode) {
			case TAKE -> "Taking placeable items from the input chest";
			case DELIVER -> "Putting items into the area's chests";
			case BACK -> "Returning items to the input chest";
		};
	}
}

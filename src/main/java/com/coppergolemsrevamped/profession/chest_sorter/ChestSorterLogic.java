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
import net.minecraft.world.item.Item;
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

	private enum Mode { TAKE, DELIVER, BACK, REORDER, SORT }

	/** Transient per-golem state; the persistent state is only GolemData items + assignments. */
	private static final class State {
		int cooldown;
		@Nullable BlockPos target;
		/** The target the walk watch is counting for. */
		@Nullable BlockPos lastTarget;
		Mode mode = Mode.TAKE;
		/** A take cut short by the transfer budget goes on before the carry is delivered. */
		boolean loading;
		final Interact.Approach walk = new Interact.Approach();
		/** Gives up on destinations the golem cannot reach ({@link WalkWatch}). */
		final WalkWatch watch = new WalkWatch();
		/** Game time before which no reorder trip is looked for (idle scans are at most every {@link #RETRY_TICKS}). */
		long reorderAt;
		/** The chest a reorder trip took from: what cannot be delivered goes back there. Null outside a reorder trip. */
		@Nullable BlockPos reorderFrom;
		/** Other Auto-sort golems' chests, refreshed at each reorder scan (never reordered, see {@link Reorder.Foreign}). */
		Reorder.Foreign foreign = Reorder.Foreign.NONE;
		/** Content sorting (see {@link #findUnsorted}): the next chest index to check, chests checked in the running pass, and whether a pass is under way. */
		int sortCursor;
		int sortChecked;
		boolean sortPass;
		/** Game time before which no sort pass is started (a pass that found everything in order rests {@link #SORT_REST} ticks). */
		long sortAt;
	}

	private static final Map<CopperGolem, State> STATES = new WeakHashMap<>();

	/** Drops this golem's transient state ({@link com.coppergolemsrevamped.profession.Profession.Forget}). */
	public static void forget(CopperGolem golem) {
		STATES.remove(golem);
		AutoSorters.remove(golem);
	}

	/**
	 * A container in the area (both halves of a double chest are one). {@code held} are the containers whose contents
	 * count for matching and {@code seen} the item ids remembered for it: just its own, or with "Stack vertically" those
	 * of its whole vertical stack (see {@link #destinations}). Room is always {@code container}'s own.
	 * {@code known} are the items held or remembered (what matching asks) and {@code groups} the {@link ItemGroups#mask}
	 * union of them, both precomputed once per scan so a decision does no per-slot work.
	 */
	public record Dest(BlockPos pos, Container container, Set<Identifier> seen, List<Container> held, Set<Item> known, long groups) {}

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
		if (data.role == com.coppergolemsrevamped.core.SorterRole.SUPPORTER
			&& (SorterTeam.state(golem, data) == SorterTeam.Bind.UNBOUND || !data.storage.hasPlan())) { // no leader yet, or the leader has not planned: nothing to do
			com.coppergolemsrevamped.chunk.GolemChunkLoader.keepArea(level, golem, Set.of()); // no hall: the old area needs no tickets
			BlockPos in0 = data.assignments.get(ChestSorterProfession.INPUT);
			Container src0 = in0 == null ? null : TransporterLogic.containerAt(level, in0);
			List<ItemStack> carry0 = carry(data);
			if (src0 != null && !TransporterLogic.isEmpty(carry0)) { // what it carries goes back to the input first, nothing is lost
				s.mode = Mode.BACK;
				s.target = in0;
				if (Interact.approach(level, golem, in0, s.walk, SPEED, REACH)) {
					golem.getLookControl().setLookAt(Vec3.atCenterOf(in0));
					insertBack(level, golem, s, src0, in0, carry0);
					GolemData.save(golem, data);
				}
				return;
			}
			golem.getNavigation().stop();
			s.target = null;
			s.cooldown = 5;
			return;
		}
		BlockPos in = data.assignments.get(ChestSorterProfession.INPUT);
		AABB box = CleanerLogic.box(data);
		Container src = in == null ? null : TransporterLogic.containerAt(level, in);
		keepAreaLoaded(level, golem, data, box);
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
				if (!s.loading) {
					s.reorderFrom = null;
					SorterTeam.releaseClaims(golem);
					if (planned(data) && level.getGameTime() >= s.reorderAt) { // the input has priority; only when it holds nothing placeable
						List<Dest> dests = usable(level, box, in, data, s);
						Dest r = null;
						boolean idle = !placeable(src, dests, data);
						if (idle && !s.sortPass) {
							s.foreign = Reorder.foreign(level, golem, data);
							r = Reorder.findSource(golem, s.foreign.filter(dests), data, p -> SorterTeam.claimedByOther(level, golem, p));
						}
						if (r != null) {
							s.mode = Mode.REORDER;
							s.target = r.pos();
							s.reorderFrom = r.pos();
							SorterTeam.claim(level, golem, r.pos());
						} else if (idle && sortsContents(data) && (s.sortPass || level.getGameTime() >= s.sortAt)) { // nothing to move: put the chests' contents in order, a few chests checked per tick
							Dest u = findUnsorted(level, golem, s, s.foreign.filter(dests));
							if (u != null) {
								s.mode = Mode.SORT;
								s.target = u.pos();
								SorterTeam.claim(level, golem, u.pos());
							} else if (!s.sortPass) { // a whole pass found everything in order
								s.sortAt = level.getGameTime() + SORT_REST;
								s.reorderAt = level.getGameTime() + RETRY_TICKS;
							}
						} else {
							s.sortPass = false;
							s.reorderAt = level.getGameTime() + RETRY_TICKS;
						}
					}
				}
			} else {
				List<Dest> dests = usable(level, box, in, data, s);
				Dest d = s.reorderFrom != null ? pickReorder(golem, carry, s.foreign.filter(dests), s.reorderFrom, data) : pick(golem, carry, dests, data);
				if (d != null) {
					s.mode = Mode.DELIVER;
					s.target = d.pos();
				} else { // nothing in the area takes the carry any more: back to where it came from (reorder) or the input
					s.mode = Mode.BACK;
					s.target = s.reorderFrom != null && TransporterLogic.containerAt(level, s.reorderFrom) != null ? s.reorderFrom : in;
				}
			}
		}
		if (s.target != s.lastTarget) {
			s.lastTarget = s.target;
			s.watch.reset();
		}
		BlockPos target = s.target;
		if (!Interact.approach(level, golem, target, s.walk, SPEED, REACH)) {
			boolean blockable = s.mode != Mode.TAKE && !(s.mode == Mode.BACK && target.equals(in));
			if (s.watch.failed(target.asLong(), blockable, level.getGameTime())) { // unreachable: choose another chest
				if (s.mode == Mode.BACK || s.mode == Mode.REORDER) s.reorderFrom = null; // the source is out: the input takes the carry
				s.target = null;
				s.walk.reset();
			}
			return;
		}
		s.watch.arrived();
		golem.getLookControl().setLookAt(Vec3.atCenterOf(target));
		switch (s.mode) {
			case TAKE -> take(level, golem, data, s, src, in, box, carry);
			case DELIVER -> deliver(level, golem, data, s, box, in, carry);
			case BACK -> {
				Container to = target.equals(in) ? src : TransporterLogic.containerAt(level, target);
				if (to == null) { // the reorder source is gone: the input takes it
					s.target = null;
					s.reorderFrom = null;
				} else {
					insertBack(level, golem, s, to, target, carry);
				}
			}
			case REORDER -> reorderTake(level, golem, data, s, box, in, carry);
			case SORT -> sortHere(level, golem, data, s, box, in);
		}
		GolemData.save(golem, data);
	}

	/**
	 * With Auto sort the area (plus a one block margin) is kept loaded for this golem: the plan is only made or changed when
	 * every chunk of the area is loaded, and the golem's own ticket (radius 3) can leave a 64 long area partly unloaded.
	 */
	private static void keepAreaLoaded(ServerLevel level, CopperGolem golem, GolemData data, @Nullable AABB box) {
		java.util.Set<net.minecraft.world.level.ChunkPos> chunks = new HashSet<>();
		if (data.autoSort && box != null) {
			AABB g = StoragePlan.guardBox(box);
			for (int cx = Mth.floor(g.minX) >> 4; cx <= Mth.floor(g.maxX - 1e-6) >> 4; cx++) {
				for (int cz = Mth.floor(g.minZ) >> 4; cz <= Mth.floor(g.maxZ - 1e-6) >> 4; cz++) chunks.add(new net.minecraft.world.level.ChunkPos(cx, cz));
			}
		}
		com.coppergolemsrevamped.chunk.GolemChunkLoader.keepArea(level, golem, chunks);
	}

	private static void take(ServerLevel level, CopperGolem golem, GolemData data, State s, Container src, BlockPos in, AABB box, List<ItemStack> carry) {
		boolean loading = s.loading;
		boolean moved = takePlaceable(level, golem, src, carry, usable(level, box, in, data, s), data) > 0;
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
		List<Dest> dests = usable(level, box, in, data, s);
		Dest here = null;
		for (Dest d : dests) if (d.pos().equals(pos)) here = d;
		// the carry stacks that belong in this container (others wait for their own trip)
		List<Integer> idx = new ArrayList<>();
		List<ItemStack> sub = new ArrayList<>();
		if (here != null) {
			Map<Item, List<Dest>> memo = new HashMap<>();
			java.util.function.Function<ItemStack, List<Dest>> where = carryTargets(dests, s, data);
			for (int i = 0; i < carry.size(); i++) {
				ItemStack st = carry.get(i);
				if (st.isEmpty()) continue;
				for (Dest t : memo.computeIfAbsent(st.getItem(), k -> where.apply(st))) {
					if (t.pos().equals(pos)) {
						idx.add(i);
						sub.add(st);
					}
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

	/**
	 * Where carried stacks may go: normally by the plan; on a reorder trip only to chests strictly better than the source
	 * ({@link Reorder#targets}), so a stack never goes where it would be "wrong" again and pick and deliver always agree.
	 */
	private static java.util.function.Function<ItemStack, List<Dest>> carryTargets(List<Dest> dests, State s, GolemData data) {
		if (s.reorderFrom == null) return st -> targets(dests, st, data);
		List<Dest> rd = s.foreign.filter(dests);
		Dest from = null;
		for (Dest d : rd) if (d.pos().equals(s.reorderFrom)) from = d;
		if (from == null) return st -> List.of();
		final Dest f = from;
		Reorder.Memo rm = new Reorder.Memo();
		return st -> Reorder.targets(rd, f, st, data, rm);
	}

	private static @Nullable Dest pickReorder(CopperGolem golem, List<ItemStack> carry, List<Dest> dests, BlockPos from, GolemData data) {
		Dest src = null;
		for (Dest d : dests) if (d.pos().equals(from)) src = d;
		if (src == null) return null;
		Reorder.Memo rm = new Reorder.Memo();
		for (ItemStack st : carry) {
			if (st.isEmpty()) continue;
			Dest best = choose(golem, Reorder.targets(dests, src, st, data, rm), st);
			if (best != null) return best;
		}
		return null;
	}

	/** A reorder trip's pick-up: takes what the plan puts elsewhere (and has room there) out of the chest {@code s.target}. */
	private static void reorderTake(ServerLevel level, CopperGolem golem, GolemData data, State s, AABB box, BlockPos in, List<ItemStack> carry) {
		BlockPos pos = s.target;
		List<Dest> dests = s.foreign.filter(usable(level, box, in, data, s));
		Dest here = null;
		for (Dest d : dests) if (d.pos().equals(pos)) here = d;
		boolean loading = s.loading;
		int moved = 0;
		if (here != null) {
			final Dest src = here;
			Reorder.Memo rm = new Reorder.Memo();
			moved = takeWith(level, golem, src.container(), carry, dests, data, st -> Reorder.targets(dests, src, st, data, rm));
		}
		if (moved > 0) Interact.openChest(level, golem, pos, Interact.Action.TAKE, Interact.TALL_CLOSE_DIST);
		if (TransferBudget.exhausted(level, golem)) {
			s.loading = true;
			Interact.openChest(level, golem, pos, Interact.Action.TAKE, Interact.TALL_CLOSE_DIST);
			s.cooldown = TransferBudget.waitTicks(level);
			return;
		}
		s.loading = false;
		s.target = null;
		s.walk.reset();
		s.cooldown = moved > 0 || loading ? Interact.OPEN_TICKS : 5;
		if (moved <= 0 && !loading) { // the chest changed meanwhile: back to the input check, scan again later
			s.reorderFrom = null;
			s.reorderAt = level.getGameTime() + RETRY_TICKS;
		}
	}

	/** Chests checked per tick when looking for an unsorted one (a 504-chest hall takes four batches; a batch that finds nothing leaves the golem at the input for a normal retry wait, about {@link #RETRY_TICKS} ticks, before the next batch). */
	static final int SORT_BUDGET = 128;
	/** Rest between sort passes over the whole hall once all chests were in order. */
	static final int SORT_REST = 200;

	/** Contents are sorted only in Auto sort with a plan, and never under Keep layout (a human's layout of placeholder stacks must stay). */
	static boolean sortsContents(GolemData data) {
		return planned(data) && !data.keepLayoutTake && !data.keepLayoutStore;
	}

	/**
	 * The next chest (round robin from {@code s.sortCursor}) whose contents are not in canonical order ({@link ChestContents}) and
	 * that no other team member works on, looking at most {@link #SORT_BUDGET} chests per call. A pass over all chests that finds
	 * nothing ends the pass (the next look is {@code RETRY_TICKS} later); a pass that is not over resumes at the next retry (no {@code findSource} scan in between).
	 */
	private static @Nullable Dest findUnsorted(ServerLevel level, CopperGolem golem, State s, List<Dest> dests) {
		if (dests.isEmpty()) {
			s.sortPass = false;
			return null;
		}
		if (!s.sortPass) {
			s.sortPass = true;
			s.sortChecked = 0;
		}
		for (int n = 0; n < SORT_BUDGET && s.sortChecked < dests.size(); n++) {
			s.sortCursor = (s.sortCursor + 1) % dests.size();
			s.sortChecked++;
			Dest d = dests.get(s.sortCursor);
			if (SorterTeam.claimedByOther(level, golem, d.pos()) || ChestContents.sorted(d.container())) continue;
			s.sortPass = false; // found one: the pass goes on after the trip with a fresh count
			return d;
		}
		if (s.sortChecked >= dests.size()) s.sortPass = false; // all looked at, all in order
		return null;
	}

	/** At the chest: opens it (lid) and puts its contents in order in one go. Nothing leaves the chest. */
	private static void sortHere(ServerLevel level, CopperGolem golem, GolemData data, State s, AABB box, BlockPos in) {
		BlockPos pos = s.target;
		Container c = null; // only a chest or barrel of the area (as deliver): a block replaced since (furnace, hopper ...) is never touched
		for (Dest d : s.foreign.filter(usable(level, box, in, data, s))) if (d.pos().equals(pos)) c = d.container();
		boolean changed = c != null && !SorterTeam.claimedByOther(level, golem, pos) && sortsContents(data) && ChestContents.sort(c);
		if (changed) Interact.openChest(level, golem, pos, Interact.Action.TAKE, Interact.TALL_CLOSE_DIST);
		s.target = null;
		s.walk.reset();
		s.cooldown = changed ? Interact.OPEN_TICKS : 5;
	}

	/** True when the input holds something the golem could take now (a target with room); then no reorder trip is made. */
	private static boolean placeable(Container src, List<Dest> dests, GolemData data) {
		Map<Item, List<Dest>> memo = new HashMap<>();
		for (int i = 0; i < src.getContainerSize(); i++) {
			ItemStack in = src.getItem(i);
			if (!in.isEmpty() && TransporterLogic.takeable(src, in, data.keepLayoutTake) > 0 && !memo(memo, dests, in, data).isEmpty()) return true;
		}
		return false;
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
			s.reorderFrom = null; // no progress back into the reorder source: the next try is the normal pick / the input
		}
	}

	/**
	 * Takes from {@code src} only items some area chest can place, and at most what fits there; Keep layout (taking)
	 * leaves 1 per slot. Budgeted. Returns the number of items moved.
	 * The room is promised: what the carry already holds and what this call takes is subtracted from the targets' room
	 * ({@code promised}, per chest, in items), so two item types never count the same free slots twice.
	 */
	public static int takePlaceable(ServerLevel level, CopperGolem golem, Container src, List<ItemStack> carry, List<Dest> dests, GolemData data) {
		return takeWith(level, golem, src, carry, dests, data, st -> targets(dests, st, data));
	}

	/** {@link #takePlaceable} with the targets of a stack given by {@code where} (a reorder trip excludes the source chest and the chests where the item would be wrong too). */
	private static int takeWith(ServerLevel level, CopperGolem golem, Container src, List<ItemStack> carry, List<Dest> dests, GolemData data,
			java.util.function.Function<ItemStack, List<Dest>> where) {
		int total = 0;
		Map<Item, List<Dest>> memo = new HashMap<>();
		Map<BlockPos, Integer> promised = new HashMap<>();
		for (ItemStack c : carry) if (!c.isEmpty()) promise(promised, memo.computeIfAbsent(c.getItem(), k -> where.apply(c)), c, c.getCount(), data);
		// the teammates' carry is booked too (hall teams share the rooms, see sorter-teams.md): until they deliver or return it
		Map<Item, List<Dest>> mateMemo = new HashMap<>();
		for (CopperGolem mate : SorterTeam.mates(level, golem)) {
			if (!books(mate)) continue;
			for (ItemStack c : carry(GolemData.get(mate))) if (!c.isEmpty()) promise(promised, mateMemo.computeIfAbsent(c.getItem(), k -> targets(dests, c, data)), c, c.getCount(), data);
		}
		for (int i = 0; i < src.getContainerSize() && !TransferBudget.exhausted(level, golem); i++) {
			ItemStack in = src.getItem(i);
			if (in.isEmpty()) continue;
			List<Dest> ts = memo.computeIfAbsent(in.getItem(), k -> where.apply(in));
			int avail = TransporterLogic.takeable(src, in, data.keepLayoutTake);
			int fit = 0;
			for (Dest d : ts) fit += itemsOf(Math.max(0, units(TransporterLogic.roomFor(d.container(), in, store(data, d.container())), in) - promised.getOrDefault(d.pos(), 0)), in);
			int n = Math.min(Math.min(avail, fit), TransferBudget.remaining(level, golem));
			if (n <= 0) continue;
			SimpleContainer tmp = new SimpleContainer(1);
			tmp.setItem(0, in.copyWithCount(n));
			int moved = TransporterLogic.takeAll(tmp, carry, n);
			if (moved <= 0) continue;
			promise(promised, ts, in, moved, data);
			src.setItem(i, moved == in.getCount() ? ItemStack.EMPTY : in.copyWithCount(in.getCount() - moved));
			TransferBudget.spend(level, golem, moved);
			total += moved;
		}
		if (total > 0) src.setChanged();
		return total;
	}

	/** A teammate's carry is only booked while it is on its way to deliver: not frozen, not paused after an error, not heading back to the input. */
	private static boolean books(CopperGolem mate) {
		if (GolemData.get(mate).frozen || com.coppergolemsrevamped.core.GolemTicker.coolingDown(mate)) return false;
		State ms = STATES.get(mate);
		return ms == null || ms.mode != Mode.BACK;
	}

	private static List<Dest> memo(Map<Item, List<Dest>> memo, List<Dest> dests, ItemStack stack, GolemData data) {
		return memo.computeIfAbsent(stack.getItem(), k -> targets(dests, stack, data));
	}

	/** Room is booked in units of 1/64 of a full stack, so that stack sizes do not matter (a slot is 64 units whatever it holds). */
	private static int units(int items, ItemStack like) {
		return (int) Math.ceil(items * 64.0 / like.getMaxStackSize());
	}

	private static int itemsOf(int units, ItemStack like) {
		return (int) Math.floor(units * (double) like.getMaxStackSize() / 64.0);
	}

	/** Books {@code count} items of {@code stack} against the room of its targets, nearest listed first. */
	private static void promise(Map<BlockPos, Integer> promised, List<Dest> ts, ItemStack stack, int count, GolemData data) {
		int left = count;
		for (Dest d : ts) {
			if (left <= 0) break;
			int free = Math.max(0, units(TransporterLogic.roomFor(d.container(), stack, store(data, d.container())), stack) - promised.getOrDefault(d.pos(), 0));
			int take = Math.min(itemsOf(free, stack), left);
			if (take > 0) promised.merge(d.pos(), units(take, stack), Integer::sum);
			left -= take;
		}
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

	/** True when Auto sort is on and the golem has a storage plan: placement then follows the plan ({@link StoragePlan}). */
	static boolean planned(GolemData data) {
		return data.autoSort && data.storage.hasPlan();
	}

	/** The containers {@code stack} may go to by content: those that hold the item type now or were seen holding it (with Group similar, any item of a shared group), and have room. */
	static List<Dest> holders(List<Dest> dests, ItemStack stack, GolemData data) {
		List<Dest> same = new ArrayList<>();
		for (Dest d : dests) if (matches(d, stack, data.groupSimilar) && TransporterLogic.roomFor(d.container(), stack, store(data, d.container())) > 0) same.add(d);
		return same;
	}

	/** Where {@code stack} may go: by the storage plan when there is one, else {@link #holders}. */
	static List<Dest> targets(List<Dest> dests, ItemStack stack, GolemData data) {
		return planned(data) ? StoragePlan.targets(dests, stack, data) : holders(dests, stack, data);
	}

	/** Keep layout (storing) applies, except that Auto sort may fill an empty chest (Store protects non-empty chests' layouts). */
	static boolean store(GolemData data, Container c) {
		return data.keepLayoutStore && !(data.autoSort && c.isEmpty());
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
		if (d.known().contains(stack.getItem())) return true;
		return grouped && (ItemGroups.mask(stack.getItem()) & d.groups()) != 0;
	}

	/**
	 * The chest to go to among {@code ts}: in planned mode the first one when it really holds the item (the plan lists the chest with
	 * the most of it first, so an item is gathered), else the nearest.
	 */
	static @Nullable Dest choose(CopperGolem golem, List<Dest> ts, ItemStack stack) {
		if (!ts.isEmpty() && holds(ts.get(0).container(), stack)) return ts.get(0);
		Dest best = null;
		double bd = Double.MAX_VALUE;
		for (Dest d : ts) {
			double dd = golem.distanceToSqr(Vec3.atCenterOf(d.pos()));
			if (dd < bd) {
				bd = dd;
				best = d;
			}
		}
		return best;
	}

	/** The target of the first carried stack that has one, or null when none of the carry can be placed. */
	private static @Nullable Dest pick(CopperGolem golem, List<ItemStack> carry, List<Dest> dests, GolemData data) {
		for (ItemStack st : carry) {
			if (st.isEmpty()) continue;
			List<Dest> ts = targets(dests, st, data);
			Dest best = planned(data) ? choose(golem, ts, st) : nearest(golem, ts);
			if (best != null) return best;
		}
		return null;
	}

	private static @Nullable Dest nearest(CopperGolem golem, List<Dest> ts) {
		Dest best = null;
		double bd = Double.MAX_VALUE;
		for (Dest d : ts) {
			double dd = golem.distanceToSqr(Vec3.atCenterOf(d.pos()));
			if (dd < bd) {
				bd = dd;
				best = d;
			}
		}
		return best;
	}

	/** {@link #destinations} without the chests this golem gave up reaching ({@code s.watch}, expiring). */
	private static List<Dest> usable(ServerLevel level, AABB box, BlockPos input, GolemData data, State s) {
		List<Dest> all = destinations(level, box, input, data);
		long now = level.getGameTime();
		s.watch.expire(now);
		if (s.watch.blocked.isEmpty()) return all;
		List<Dest> out = new ArrayList<>(all.size());
		for (Dest d : all) if (!s.watch.isBlocked(d.pos().asLong(), now)) out.add(d);
		return out;
	}

	/** {@link #destinations} without the chests this golem currently skips as unreachable (for callers outside the tick). */
	static List<Dest> usableFor(ServerLevel level, CopperGolem golem, AABB box, BlockPos input, GolemData data) {
		State s = STATES.get(golem);
		return s == null ? destinations(level, box, input, data) : usable(level, box, input, data, s);
	}

	private static Dest dest(Container c, BlockPos p, Set<Identifier> seen, List<Container> held) {
		Set<Item> known = new HashSet<>();
		for (Container h : held) {
			for (int i = 0; i < h.getContainerSize(); i++) if (!h.getItem(i).isEmpty()) known.add(h.getItem(i).getItem());
		}
		for (Identifier id : seen) known.add(BuiltInRegistries.ITEM.getValue(id));
		long groups = 0;
		for (Item it : known) groups |= ItemGroups.mask(it);
		return new Dest(p, c, seen, held, known, groups);
	}

	/**
	 * Every chest and barrel block entity inside the area box in loaded chunks ({@link ChestBlockEntity} covers regular,
	 * trapped and copper chests; hoppers, furnaces, shulker boxes etc. are ignored), except the input chest. A double chest is listed once;
	 * one whose other half lies in an unloaded chunk is skipped (reading it could load that chunk).
	 * With {@code data.stackVertically}, destinations in one x/z column with contiguous y (by listed position, so a double
	 * chest by its smaller half) share what they hold and remember ({@link Dest#held}, {@link Dest#seen}).
	 * With Auto sort the storage plan is created or kept in step here ({@link StoragePlan#sync}).
	 * The result is in reading order ({@link #readingKey}); remembered items of positions outside the box are dropped.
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
					if (other != null && level.getChunkSource().getChunkNow(other.getX() >> 4, other.getZ() >> 4) == null) continue;
					// a double chest counts once: keep the half with the smaller position
					if (other != null && other.asLong() < p.asLong() && box.contains(other.getX() + 0.5, other.getY() + 0.5, other.getZ() + 0.5)) continue;
					Container c = TransporterLogic.containerAt(level, p);
					if (c == null) continue;
					Set<Identifier> seen = Set.of();
					if (data.rememberItems) {
						seen = data.seenItems.computeIfAbsent(p.asLong(), k -> new HashSet<>());
						for (int i = 0; i < c.getContainerSize(); i++) if (!c.getItem(i).isEmpty()) seen.add(id(c.getItem(i)));
					}
					raw.add(dest(c, p.immutable(), seen, List.of(c)));
				}
			}
		}
		data.seenItems.keySet().removeIf(k -> !box.contains(BlockPos.of(k).getX() + 0.5, BlockPos.of(k).getY() + 0.5, BlockPos.of(k).getZ() + 0.5));
		BlockPos ca = data.assignments.get("area_a");
		BlockPos cb = data.assignments.get("area_b");
		if (ca == null || cb == null) {
			ca = BlockPos.containing(box.minX, box.minY, box.minZ);
			cb = BlockPos.containing(box.maxX, box.maxY, box.maxZ);
		}
		final BlockPos ra = ca;
		final BlockPos rb = cb;
		List<Map.Entry<Dest, long[]>> keyed = new ArrayList<>(raw.size());
		for (Dest d : raw) keyed.add(Map.entry(d, readingKey(d.pos(), ra, rb)));
		keyed.sort((x, y) -> Arrays.compare(x.getValue(), y.getValue()));
		raw.clear();
		for (Map.Entry<Dest, long[]> e : keyed) raw.add(e.getKey());
		if (data.autoSort && data.role != com.coppergolemsrevamped.core.SorterRole.SUPPORTER) StoragePlan.sync(level, data, input, box, raw); // a supporter never syncs the plan it shares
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
			out.add(dest(d.container(), d.pos(), seen, held));
		}
		return out;
	}

	static @Nullable BlockPos otherHalf(ServerLevel level, BlockPos p) {
		BlockState st = level.getBlockState(p);
		if (!(st.getBlock() instanceof ChestBlock) || !st.hasProperty(ChestBlock.TYPE) || st.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return null;
		return p.relative(ChestBlock.getConnectedDirection(st));
	}

	/** Status line for the Status tab. */
	public static String status(CopperGolem golem) {
		String support = SorterTeam.supporterStatus(golem, GolemData.get(golem));
		if (support != null) return support;
		State s = STATES.get(golem);
		if (s == null) return "Sorting items into the area's chests";
		if (s.reorderFrom != null && s.mode != Mode.BACK && golem.level() instanceof ServerLevel level) {
			return "Reordering: " + StoragePlan.misplacedStacks(level, golem) + " stacks left";
		}
		return switch (s.mode) {
			case REORDER -> "Reordering the area's chests";
			case SORT -> "Sorting the contents of a chest";
			case TAKE -> "Taking placeable items from the input chest";
			case DELIVER -> "Putting items into the area's chests";
			case BACK -> "Returning items to the input chest";
		};
	}
}

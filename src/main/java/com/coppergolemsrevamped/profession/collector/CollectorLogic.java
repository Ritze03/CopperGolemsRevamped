package com.coppergolemsrevamped.profession.collector;

import com.coppergolemsrevamped.ai.Interact;
import com.coppergolemsrevamped.ai.TransferBudget;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.profession.distributor.DistributorLogic;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Collector work loop: area inventories (nearest first) -> carry -> output chest. Each decision picks the nearest
 * inventory that still has something the output chest can hold (simulated, the carry included); when there is none the
 * carry is delivered. Everything the golem holds lives in {@link GolemData#items}. See superdoc/features/collector.md.
 */
public final class CollectorLogic {
	private CollectorLogic() {}

	static final int RETRY_TICKS = 40;
	static final int RESCAN_TICKS = 100;
	static final int SKIP_TICKS = 600;
	static final int GIVE_UP_TICKS = 200;
	static final double PROGRESS_EPS = 0.1;
	static final double SPEED = 1.0;

	private enum Phase { COLLECT, DELIVER }

	private static final class State {
		int cooldown;
		Phase phase = Phase.COLLECT;
		/** The first tick after a restart: a carry that is not empty is delivered before anything is collected. */
		boolean fresh = true;
		long scanAt;
		List<BlockPos> targets = new ArrayList<>();
		final Map<BlockPos, Long> skip = new HashMap<>();
		final Interact.Approach walk = new Interact.Approach();
		@Nullable BlockPos target;
		double bestDist;
		int stuck;
		String status = "Collecting";
	}

	private static final Map<CopperGolem, State> STATES = new WeakHashMap<>();

	/** Drops this golem's transient state ({@link com.coppergolemsrevamped.profession.Profession.Forget}). */
	public static void forget(CopperGolem golem) {
		STATES.remove(golem);
	}

	public static String status(CopperGolem golem) {
		State s = STATES.get(golem);
		return s == null ? "Collecting" : s.status;
	}

	public static void tick(ServerLevel level, CopperGolem golem, GolemData data) {
		State s = STATES.computeIfAbsent(golem, g -> new State());
		if (s.cooldown > 0) {
			s.cooldown--;
			return;
		}
		long now = level.getGameTime();
		s.skip.values().removeIf(until -> until <= now);
		BlockPos outPos = data.assignments.get(CollectorProfession.OUTPUT);
		Container out = outPos == null ? null : TransporterLogic.containerAt(level, outPos);
		if (out == null) {
			golem.getNavigation().stop();
			s.status = "No output chest set";
			s.cooldown = RETRY_TICKS;
			return;
		}
		if (now >= s.scanAt) {
			s.scanAt = now + RESCAN_TICKS;
			s.targets = DistributorLogic.scanArea(level, data, CollectorProfession.TARGETS, outPos);
		}
		List<ItemStack> carry = TransporterLogic.carry(data);
		if (s.fresh) {
			s.fresh = false;
			if (!TransporterLogic.isEmpty(carry)) s.phase = Phase.DELIVER;
		}
		boolean acted = s.phase == Phase.COLLECT ? collect(level, golem, data, s, out, carry) : deliver(level, golem, data, s, outPos, out, carry);
		if (acted) GolemData.save(golem, data);
	}

	// ---- collect ----

	/** A copy of the output chest with the carry already inserted: what the output can still hold once the carry is delivered. */
	private static SimpleContainer simulate(Container out, List<ItemStack> carry, boolean keepStore) {
		SimpleContainer sim = new SimpleContainer(out.getContainerSize());
		for (int i = 0; i < out.getContainerSize(); i++) sim.setItem(i, out.getItem(i).copy());
		List<ItemStack> c = new ArrayList<>();
		for (ItemStack st : carry) c.add(st.copy());
		TransporterLogic.insertAll(c, sim, Integer.MAX_VALUE, keepStore);
		return sim;
	}

	private static SimpleContainer carryCopy(List<ItemStack> carry) {
		SimpleContainer c = new SimpleContainer(carry.size());
		for (int i = 0; i < carry.size(); i++) c.setItem(i, carry.get(i).copy());
		return c;
	}

	/** How many of the stack in {@code src} slot {@code i} the golem may take now: takeable, fits the output and the carry. */
	private static int wanted(Container src, int i, SimpleContainer sim, SimpleContainer carryC, GolemData data) {
		ItemStack st = src.getItem(i);
		if (st.isEmpty()) return 0;
		int avail = TransporterLogic.takeable(src, st, data.keepLayoutTake);
		if (avail <= 0) return 0;
		return Math.min(avail, Math.min(TransporterLogic.roomFor(sim, st, data.keepLayoutStore), TransporterLogic.roomFor(carryC, st, false)));
	}

	private static boolean collect(ServerLevel level, CopperGolem golem, GolemData data, State s, Container out, List<ItemStack> carry) {
		SimpleContainer sim = simulate(out, carry, data.keepLayoutStore);
		SimpleContainer carryC = carryCopy(carry);
		BlockPos next = null;
		Container nextC = null;
		boolean anyStuff = false;
		for (BlockPos p : DistributorLogic.nearestFirst(s.targets, golem.blockPosition())) {
			Long until = s.skip.get(p);
			if (until != null && until > level.getGameTime()) continue;
			Container c = TransporterLogic.containerAt(level, p);
			if (c == null) {
				s.scanAt = 0; // gone or unloaded: look at the area again soon
				continue;
			}
			for (int i = 0; i < c.getContainerSize(); i++) {
				if (!c.getItem(i).isEmpty() && TransporterLogic.takeable(c, c.getItem(i), data.keepLayoutTake) > 0) anyStuff = true;
				if (next == null && wanted(c, i, sim, carryC, data) > 0) {
					next = p;
					nextC = c;
				}
			}
			if (next != null) break;
		}
		if (next == null) {
			s.walk.reset();
			s.target = null;
			if (!TransporterLogic.isEmpty(carry)) {
				s.phase = Phase.DELIVER;
				return false;
			}
			golem.getNavigation().stop();
			s.status = anyStuff ? "Output chest is full" : "Nothing to collect";
			s.cooldown = RETRY_TICKS;
			return false;
		}
		s.status = "Collecting from " + s.targets.size() + (s.targets.size() == 1 ? " inventory" : " inventories");
		if (!walkTo(level, golem, s, next)) return false;
		golem.getLookControl().setLookAt(Vec3.atCenterOf(next));
		int moved = 0;
		for (int i = 0; i < nextC.getContainerSize() && !TransferBudget.exhausted(level, golem); i++) {
			int n = Math.min(wanted(nextC, i, sim, carryC, data), TransferBudget.remaining(level, golem));
			if (n <= 0) continue;
			ItemStack in = nextC.getItem(i);
			SimpleContainer tmp = new SimpleContainer(1);
			tmp.setItem(0, in.copyWithCount(n));
			int got = TransporterLogic.takeAll(tmp, carry, n);
			if (got <= 0) continue;
			nextC.setItem(i, got == in.getCount() ? ItemStack.EMPTY : in.copyWithCount(in.getCount() - got));
			TransferBudget.spend(level, golem, got);
			moved += got;
			// reserve the room in both simulations for the next slots
			List<ItemStack> one = new ArrayList<>(List.of(in.copyWithCount(got)));
			TransporterLogic.insertAll(one, sim, got, data.keepLayoutStore);
			one = new ArrayList<>(List.of(in.copyWithCount(got)));
			TransporterLogic.insertAll(one, carryC, got);
		}
		if (moved > 0) {
			nextC.setChanged();
			Interact.openChest(level, golem, next, Interact.Action.TAKE);
		}
		if (TransferBudget.exhausted(level, golem)) {
			// budget used up, not "inventory empty": stay and go on next window
			Interact.openChest(level, golem, next, Interact.Action.TAKE);
			s.cooldown = TransferBudget.waitTicks(level);
		} else {
			s.walk.reset();
			s.target = null;
			s.cooldown = moved > 0 ? Interact.OPEN_TICKS : 5;
		}
		return moved > 0;
	}

	// ---- deliver ----

	private static boolean deliver(ServerLevel level, CopperGolem golem, GolemData data, State s, BlockPos outPos, Container out, List<ItemStack> carry) {
		if (TransporterLogic.isEmpty(carry)) {
			s.phase = Phase.COLLECT;
			s.walk.reset();
			s.target = null;
			return false;
		}
		s.status = "Delivering to the output chest";
		if (!walkTo(level, golem, s, outPos)) return false;
		golem.getLookControl().setLookAt(Vec3.atCenterOf(outPos));
		int n = TransferBudget.insert(level, golem, carry, out, data.keepLayoutStore);
		if (n > 0) Interact.openChest(level, golem, outPos, Interact.Action.INSERT);
		if (TransporterLogic.isEmpty(carry)) {
			s.phase = Phase.COLLECT;
			s.walk.reset();
			s.target = null;
			s.cooldown = Interact.OPEN_TICKS;
		} else if (TransferBudget.exhausted(level, golem)) {
			Interact.openChest(level, golem, outPos, Interact.Action.INSERT);
			s.cooldown = TransferBudget.waitTicks(level);
		} else {
			// output chest is full: hold the items and try again, never drop them
			s.status = "Output chest is full: holding the items";
			s.cooldown = RETRY_TICKS;
		}
		return n > 0;
	}

	// ---- walking ----

	/** Walk to the stand spot of {@code target}; true once there. No progress for 200 ticks skips the target for 600. */
	private static boolean walkTo(ServerLevel level, CopperGolem golem, State s, BlockPos target) {
		double dist = golem.distanceToSqr(Vec3.atBottomCenterOf(target));
		if (!target.equals(s.target)) {
			s.target = target;
			s.bestDist = dist;
			s.stuck = 0;
		}
		if (Interact.approach(level, golem, target, s.walk, SPEED)) {
			s.stuck = 0;
			s.bestDist = dist;
			return true;
		}
		if (dist < s.bestDist - PROGRESS_EPS) {
			s.bestDist = dist;
			s.stuck = 0;
		} else if (golem.onGround() && ++s.stuck >= GIVE_UP_TICKS) {
			s.skip.put(target, level.getGameTime() + SKIP_TICKS);
			s.scanAt = 0; // unreachable: force a rescan
			s.walk.reset();
			golem.getNavigation().stop();
			s.target = null;
			s.stuck = 0;
		}
		return false;
	}
}

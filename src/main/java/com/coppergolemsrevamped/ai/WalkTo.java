package com.coppergolemsrevamped.ai;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.CopperGolem;

/**
 * Transient walk-to override, run by GolemTicker before everything else. Only used as visual confirmation after a block
 * assignment ({@link #toBlock}); the menu "Show" button does not move the golem (it only flashes a highlight). The walk
 * times out, so an unreachable block never blocks. Not persisted: a restart simply drops the walk.
 */
public final class WalkTo {
	private WalkTo() {}

	static final double SPEED = 1.0;

	/**
	 * Ticks the golem stands still at the target after arriving (3 s), looking at it, before it finishes and the
	 * profession resumes. Why: the user asked for it ("he should stay there for 3 seconds") so the shown target is
	 * clear. Not applied when the walk gives up or times out.
	 */
	public static final int HOLD_TICKS = 60;

	private static final class State {
		/** Ticks held so far; -1 while still walking. */
		int hold = -1;
		/** What to look at while holding (the block centre). */
		@Nullable BlockPos look;
		final Deque<BlockPos> queue = new ArrayDeque<>();
		int waited;
		/** Block walk: driven by {@link Interact#approach} (the professions' reach rule). */
		@Nullable BlockPos block;
		final Interact.Approach approach = new Interact.Approach();
	}

	private static final Map<CopperGolem, State> STATES = new WeakHashMap<>();

	/** Total ticks a block walk may take before it gives up (Interact's own fallback ends it sooner when stuck). */
	public static final int BLOCK_TIMEOUT_TICKS = 600;

	/**
	 * Walk until the golem is in reach of {@code block} exactly as a profession would be before opening it
	 * ({@link Interact#approach}: 1-block stand position, 2-block fallback).
	 */
	public static void toBlock(ServerLevel level, CopperGolem golem, BlockPos block) {
		set(golem, List.of(block));
		STATES.get(golem).block = block.immutable();
	}

	public static void cancel(CopperGolem golem) {
		if (STATES.remove(golem) != null) golem.getNavigation().stop();
	}

	/** The stand position the active walk is going to now (a block walk: the block itself), or null. For the debug highlights. */
	public static @Nullable BlockPos current(CopperGolem golem) {
		State s = STATES.get(golem);
		if (s == null) return null;
		return s.block != null ? s.block : s.queue.peek();
	}

	public static boolean active(CopperGolem golem) {
		return STATES.containsKey(golem);
	}

	private static void set(CopperGolem golem, List<BlockPos> stands) {
		State s = new State();
		s.queue.addAll(stands);
		STATES.put(golem, s);
	}

	/** Advances the walk; true while a walk is active (the caller then skips the golem's normal behaviour this tick). */
	public static boolean tick(ServerLevel level, CopperGolem golem) {
		State s = STATES.get(golem);
		if (s == null) return false;
		BlockPos target = s.queue.peek();
		if (target == null) {
			cancel(golem);
			return false;
		}
		if (s.hold >= 0) return holding(golem, s);
		if (s.block != null) {
			if (Interact.approach(level, golem, s.block, s.approach, SPEED)) return arrived(golem, s, s.block);
			if (++s.waited > BLOCK_TIMEOUT_TICKS) return next(golem, s);
			return true;
		}
		return true;
	}

	/** Final arrival: stop and stand still at the target for {@link #HOLD_TICKS}. */
	private static boolean arrived(CopperGolem golem, State s, BlockPos look) {
		s.hold = 0;
		s.look = look.immutable();
		return holding(golem, s);
	}

	private static boolean holding(CopperGolem golem, State s) {
		if (s.hold++ >= HOLD_TICKS) return next(golem, s);
		golem.getNavigation().stop();
		BlockPos l = s.look;
		if (l != null) golem.getLookControl().setLookAt(l.getX() + 0.5, l.getY() + 0.5, l.getZ() + 0.5);
		return true;
	}

	private static boolean next(CopperGolem golem, State s) {
		s.queue.poll();
		s.waited = 0;
		golem.getNavigation().stop();
		if (s.queue.isEmpty()) {
			STATES.remove(golem);
			return false;
		}
		return true;
	}
}

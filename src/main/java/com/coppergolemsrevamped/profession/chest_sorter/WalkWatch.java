package com.coppergolemsrevamped.profession.chest_sorter;

import java.util.HashMap;
import java.util.Map;

/**
 * Notices a delivery target the golem never reaches: after {@link #GIVE_UP} ticks of failed approaching the chest is
 * skipped for {@link #BLOCK_TICKS}. Pure state, so it is unit-testable. The counter restarts after a give-up, so the next
 * target gets its full time (an unreset counter blocked every following target at once).
 */
public final class WalkWatch {
	/** Ticks of walking to one destination without arriving before it counts as unreachable. */
	public static final int GIVE_UP = 900;
	/** An unreachable destination is skipped this long (ticks). */
	public static final int BLOCK_TICKS = 1200;

	public int walking;
	/** Destination position (asLong) to the game time until which it is skipped. */
	public final Map<Long, Long> blocked = new HashMap<>();

	/** One tick of an approach that did not arrive. True when {@code target} was just blocked (a delivery target that gave up). */
	public boolean failed(long target, boolean delivery, long now) {
		if (++walking <= GIVE_UP) return false;
		walking = 0;
		if (!delivery) return false;
		blocked.put(target, now + BLOCK_TICKS);
		return true;
	}

	public void arrived() {
		walking = 0;
	}

	/** A new target starts a fresh count. */
	public void reset() {
		walking = 0;
	}

	public boolean isBlocked(long target, long now) {
		Long until = blocked.get(target);
		return until != null && until > now;
	}

	/** Forgets expired blocks. */
	public void expire(long now) {
		blocked.values().removeIf(until -> until <= now);
	}
}

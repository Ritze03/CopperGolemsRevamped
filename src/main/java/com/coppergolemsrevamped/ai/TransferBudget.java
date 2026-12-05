package com.coppergolemsrevamped.ai;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;

import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.core.ModAttachments;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

/**
 * The per-golem item transfer limit: {@link #ITEMS_PER_WINDOW} items per {@link #WINDOW_TICKS} ticks between a golem and
 * containers, take and insert together. Why: a user request, 16 per 5 ticks = 64 items per second. A window is
 * {@code gameTime / WINDOW_TICKS}; the budget refills to full when a new window starts (transient, never saved).
 * Rules for callers and what is (not) counted: superdoc/architecture/transfer-limit.md.
 */
public final class TransferBudget {
	private TransferBudget() {}

	public static final int ITEMS_PER_WINDOW = 16;
	/** The Chest Sorter moves twice as much per window (user request: "twice as fast as the transporter"). */
	public static final int SORTER_ITEMS_PER_WINDOW = 2 * ITEMS_PER_WINDOW;
	public static final int WINDOW_TICKS = 5;

	/** Items per window for this golem: {@link #SORTER_ITEMS_PER_WINDOW} for a Chest Sorter, else {@link #ITEMS_PER_WINDOW}. */
	public static int perWindow(CopperGolem golem) {
		// read-only: GolemData.get runs fitItems, too heavy for this hot path (remaining/exhausted, every tick)
		GolemData d = golem.getAttached(ModAttachments.GOLEM_DATA);
		Identifier p = d == null ? null : d.profession;
		return ChestSorterProfession.ID.equals(p) ? SORTER_ITEMS_PER_WINDOW : ITEMS_PER_WINDOW;
	}

	/** golem -> {window index, items used in it}. */
	private static final Map<CopperGolem, long[]> USED = new WeakHashMap<>();

	/** Items the golem may still move in the current window. */
	public static int remaining(ServerLevel level, CopperGolem golem) {
		long[] u = USED.get(golem);
		int max = perWindow(golem);
		if (u == null || u[0] != level.getGameTime() / WINDOW_TICKS) return max;
		return (int) (max - u[1]);
	}

	public static boolean exhausted(ServerLevel level, CopperGolem golem) {
		return remaining(level, golem) <= 0;
	}

	/** Counts {@code n} moved items against the current window. */
	public static void spend(ServerLevel level, CopperGolem golem, int n) {
		if (n <= 0) return;
		long w = level.getGameTime() / WINDOW_TICKS;
		long[] u = USED.computeIfAbsent(golem, g -> new long[] {w, 0});
		if (u[0] != w) {
			u[0] = w;
			u[1] = 0;
		}
		u[1] += n;
	}

	/**
	 * A profession cooldown that wakes the golem on the first tick of the next window (the tick counts the cooldown down,
	 * then acts on the tick after it reaches 0).
	 */
	public static int waitTicks(ServerLevel level) {
		return WINDOW_TICKS - (int) (level.getGameTime() % WINDOW_TICKS) - 1;
	}

	/** Budgeted {@link TransporterLogic#takeAll}: returns the number of items moved. */
	public static int take(ServerLevel level, CopperGolem golem, Container src, List<ItemStack> carry) {
		return take(level, golem, src, carry, s -> true);
	}

	/** Budgeted take of only the stacks {@code accept} passes (Transporter filter). */
	public static int take(ServerLevel level, CopperGolem golem, Container src, List<ItemStack> carry, Predicate<ItemStack> accept) {
		return take(level, golem, src, carry, accept, false);
	}

	/** Budgeted take with the keep layout rule ({@link TransporterLogic#takeAll(Container, List, int, Predicate, boolean)}). */
	public static int take(ServerLevel level, CopperGolem golem, Container src, List<ItemStack> carry, Predicate<ItemStack> accept, boolean keepLayout) {
		int n = TransporterLogic.takeAll(src, carry, remaining(level, golem), accept, keepLayout);
		spend(level, golem, n);
		return n;
	}

	/** Budgeted {@link TransporterLogic#insertAll}: returns the number of items moved. */
	public static int insert(ServerLevel level, CopperGolem golem, List<ItemStack> carry, Container dst) {
		return insert(level, golem, carry, dst, false);
	}

	/** Budgeted insert with the keep layout rule ({@link TransporterLogic#insertAll(List, Container, int, boolean)}). */
	public static int insert(ServerLevel level, CopperGolem golem, List<ItemStack> carry, Container dst, boolean keepLayout) {
		int n = TransporterLogic.insertAll(carry, dst, remaining(level, golem), keepLayout);
		spend(level, golem, n);
		return n;
	}
}

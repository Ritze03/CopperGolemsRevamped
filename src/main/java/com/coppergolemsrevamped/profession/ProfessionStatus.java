package com.coppergolemsrevamped.profession;

import com.coppergolemsrevamped.ai.WalkTo;
import net.minecraft.core.BlockPos;
import com.coppergolemsrevamped.core.GolemData;
import com.coppergolemsrevamped.profession.Profession.AssignSpec;
import com.coppergolemsrevamped.profession.Profession.Kind;
import com.coppergolemsrevamped.profession.butcher.ButcherLogic;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterLogic;
import com.coppergolemsrevamped.profession.collector.CollectorLogic;
import com.coppergolemsrevamped.profession.crafter.CrafterLogic;
import com.coppergolemsrevamped.profession.distributor.DistributorLogic;
import com.coppergolemsrevamped.profession.lumber.LumberLogic;
import com.coppergolemsrevamped.profession.lumber.LumberLogic.Phase;
import com.coppergolemsrevamped.profession.smelter.SmelterLogic;
import com.coppergolemsrevamped.profession.transporter.TransporterLogic;

import org.jspecify.annotations.Nullable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.CopperGolem;

/**
 * One-line status texts for the menu's Status tab: what the golem is doing now and what comes next.
 * Deliberately small (no status framework): a generic default per profession, a live value only where the logic
 * already exposes one cheaply (Lumber's phase, the Crafter's recipe). Like {@link ProfessionHelp} it lives in one
 * file so the profession declarations stay untouched.
 */
public final class ProfessionStatus {
	private ProfessionStatus() {}

	/** The first assignment that is not set yet, or null when all are. */
	public static @Nullable AssignSpec missing(Profession p, GolemData data) {
		for (AssignSpec a : p.assigns()) {
			boolean set = a.kind() == Kind.AREA
				? data.assignments.containsKey(a.key() + "_a") && data.assignments.containsKey(a.key() + "_b")
				: data.assignments.containsKey(a.key());
			if (!set) return a;
		}
		return null;
	}

	/** True when an assigned block or area corner lies in an unloaded chunk (never reads it). */
	static boolean unloadedTarget(ServerLevel level, Profession p, GolemData data) {
		for (AssignSpec a : p.assigns()) {
			for (String key : a.kind() == Kind.AREA ? new String[] {a.key() + "_a", a.key() + "_b"} : new String[] {a.key()}) {
				BlockPos pos = data.assignments.get(key);
				if (pos != null && !com.coppergolemsrevamped.ai.Interact.loaded(level, pos)) return true;
			}
		}
		return false;
	}

	/** What the golem is doing, e.g. "Felling the tree". */
	public static String doing(ServerLevel level, CopperGolem golem, GolemData data, @Nullable Profession p) {
		if (data.frozen) return "Frozen";
		if (p == null) return "Idle";
		if (data.following) return "Following you";
		if (WalkTo.active(golem)) return "Walking to a target";
		if ("chest_sorter".equals(p.id().getPath()) && ChestSorterLogic.status(golem).startsWith("Support")) return ChestSorterLogic.status(golem);
		if (missing(p, data) != null) return "Waiting for targets";
		// only the Transporter walks to an unloaded target; the others wait until it is loaded (chunk-loading.md). Shown only
		// where the profession has no specific status of its own (the generic texts below).
		String wait = !"transporter".equals(p.id().getPath()) && unloadedTarget(level, p, data) ? "Waiting: target not loaded" : null;
		return switch (p.id().getPath()) {
			case "transporter" -> transporter(golem, data);
			case "chest_sorter" -> ChestSorterLogic.status(golem);
			case "butcher" -> ButcherLogic.status(golem);
			case "cleaner" -> wait != null ? wait : "Picking up loose items";
			case "farmer" -> wait != null ? wait : "Farming the field";
			case "crafter" -> wait != null ? wait : CrafterLogic.preview(level, data).isEmpty()
				? "No valid recipe" : "Crafting " + CrafterLogic.preview(level, data).getHoverName().getString();
			case "lumber" -> wait != null ? wait : lumber(LumberLogic.phaseOf(golem));
			case "smelter" -> SmelterLogic.status(golem);
			case "distributor" -> DistributorLogic.status(golem);
			case "collector" -> CollectorLogic.status(golem);
			default -> wait != null ? wait : "Working";
		};
	}

	/** What comes next, e.g. "Next: deliver to the output chest". */
	public static String next(CopperGolem golem, GolemData data, @Nullable Profession p) {
		if (data.frozen) return "Frozen: unfreeze it in Settings";
		if (p == null) return "Next: wait for a profession";
		if (data.following) return "Next: work again when Follow is off";
		AssignSpec m = missing(p, data);
		if (m != null) return "Next: set " + m.label().getString();
		return switch (p.id().getPath()) {
			case "chest_sorter" -> "Next: take the next placeable item from the input chest";
			case "transporter" -> "Next: deliver to chest B";
			case "cleaner" -> "Next: deliver to the output chest";
			case "butcher" -> "Next: deliver the drops to the output chest";
			case "farmer" -> "Next: deliver the harvest to the output chest";
			case "crafter" -> "Next: refill the recipe grid";
			case "smelter" -> "Next: keep the furnaces fed";
			case "distributor" -> "Next: fetch the next batch from the input chest";
			case "collector" -> "Next: collect from the nearest inventory with something to take";
			case "lumber" -> {
				Phase ph = LumberLogic.phaseOf(golem);
				yield "Next: " + lower(lumber(ph == null ? Phase.FELL : Phase.values()[(ph.ordinal() + 1) % Phase.values().length]));
			}
			default -> "Next: keep working";
		};
	}

	private static String transporter(CopperGolem golem, GolemData data) {
		String stuck = TransporterLogic.status(golem);
		if (stuck != null) return stuck;
		return switch (data.filterMode) {
			case OFF -> "Moving items from A to B";
			case WHITELIST -> TransporterLogic.filterHasItems(data)
				? "Moving only filtered items from A to B" : "Whitelist is empty: nothing to move";
			case BLACKLIST -> "Moving everything except filtered items from A to B";
		};
	}

	private static String lumber(@Nullable Phase ph) {
		if (ph == null) return "Looking for the tree";
		return switch (ph) {
			case PLANT -> "Planting a sapling";
			case BONEMEAL -> "Using bone meal";
			case FELL -> "Felling the tree";
			case PICKUP -> "Picking up the drops";
			case DELIVER -> "Delivering the wood";
		};
	}

	private static String lower(String s) {
		return s.substring(0, 1).toLowerCase() + s.substring(1);
	}
}

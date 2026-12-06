package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.profession.Profession;
import com.coppergolemsrevamped.profession.Profession.AssignSpec;
import com.coppergolemsrevamped.profession.Profession.Kind;
import com.coppergolemsrevamped.profession.Profession.SlotGroup;
import com.coppergolemsrevamped.profession.Professions;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Takes items from an input chest and sorts them into the chests of an assigned area: 27 carry slots, twice the
 * Transporter's transfer speed and a vertical reach of {@link #REACH} blocks. See superdoc/features/chest-sorter.md.
 */
public final class ChestSorterProfession {
	public static final Identifier ID = CopperGolemsRevamped.id("chest_sorter");
	public static final int MAX_AREA = 64;
	/** Carry slots: three rows of nine. Why: sorting is a big job (user request). */
	public static final int CARRY_SLOTS = 27;
	/** Vertical reach in blocks above or below the golem's feet; see {@code Interact:approach}. */
	public static final int REACH = com.coppergolemsrevamped.ai.Interact.CONTAINER_REACH;
	public static final String INPUT = "input";
	public static final String AREA = "area";

	private ChestSorterProfession() {}

	public static void init() {
		Professions.register(new Profession(
			ID,
			Component.literal("Chest Sorter"),
			// three carry rows, rows 3..5 of the Inventory tab; no filter group
			List.of(new SlotGroup("carry", CARRY_SLOTS, 64, s -> true).at(3, 0).shownInHand()
				.labeled(2, 4, "assign_output", "Carry", "27 carry slots in the three rows below")),
			List.of(
				new AssignSpec(INPUT, Component.literal("Assign Input Chest"), Kind.CHEST, 0),
				new AssignSpec(AREA, Component.literal("Assign Area"), Kind.AREA, MAX_AREA)),
			ChestSorterLogic::tick,
			ChestSorterLogic::forget));
	}
}

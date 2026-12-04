package com.coppergolemsrevamped.profession.chest_sorter;

import com.coppergolemsrevamped.CopperGolemsRevamped;
import com.coppergolemsrevamped.profession.Profession;
import com.coppergolemsrevamped.profession.Profession.AssignSpec;
import com.coppergolemsrevamped.profession.Profession.Kind;
import com.coppergolemsrevamped.profession.Profession.SlotGroup;
import com.coppergolemsrevamped.profession.Professions;
import com.coppergolemsrevamped.profession.transporter.TransporterProfession;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Takes items from an input chest and sorts them into the chests of an assigned area, at the Transporter's speed and with
 * the Transporter's carry inventory. See superdoc/features/chest-sorter.md.
 */
public final class ChestSorterProfession {
	public static final Identifier ID = CopperGolemsRevamped.id("chest_sorter");
	public static final int MAX_AREA = 16;
	public static final String INPUT = "input";
	public static final String AREA = "area";

	private ChestSorterProfession() {}

	public static void init() {
		Professions.register(new Profession(
			ID,
			Component.literal("Chest Sorter"),
			// the Transporter's carry group (size, stack limit, cells); no filter group
			List.of(new SlotGroup("carry", TransporterProfession.CARRY_SLOTS, 64, s -> true).at(3, 0).shownInHand()
				.labeled(2, 4, "assign_output", "Carry", "Nine carry slots in the row below")),
			List.of(
				new AssignSpec(INPUT, Component.literal("Assign Input Chest"), Kind.CHEST, 0),
				new AssignSpec(AREA, Component.literal("Assign Area"), Kind.AREA, MAX_AREA)),
			false,
			ChestSorterLogic::tick,
			ChestSorterLogic::forget));
	}
}

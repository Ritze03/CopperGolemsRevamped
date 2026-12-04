package com.coppergolemsrevamped.profession.collector;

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

/** Collects the items of all inventories of an area into one output chest. See superdoc/features/collector.md. */
public final class CollectorProfession {
	public static final Identifier ID = CopperGolemsRevamped.id("collector");
	public static final String TARGETS = "targets";
	public static final String OUTPUT = "output";
	public static final int MAX_AREA = 16;

	private CollectorProfession() {}

	public static void init() {
		Professions.register(new Profession(
			ID,
			Component.literal("Collector"),
			// the Transporter's carry group; no filter group
			List.of(new SlotGroup("carry", TransporterProfession.CARRY_SLOTS, 64, s -> true).at(3, 0).shownInHand()
				.labeled(2, 4, "assign_output", "Carry", "Nine carry slots in the row below")),
			List.of(
				new AssignSpec(TARGETS, Component.literal("Assign Inventories"), Kind.AREA, MAX_AREA,
					"two opposite corners of an area with chests, barrels, hoppers, droppers and so on"),
				new AssignSpec(OUTPUT, Component.literal("Assign Output Chest"), Kind.CHEST, 0, "the chest everything is put into")),
			CollectorLogic::tick,
			List.of(
				"Takes the items out of all inventories in the area (chests, barrels, hoppers, droppers, shulker boxes and so on) and puts them into the output chest, up to 9 stacks per trip.",
				"It only takes as much as the output chest can still hold. A double chest counts as one inventory; furnaces, brewing stands and other machines are skipped.",
				"When the output chest is full it holds what it carries and tries again. The 9 slots are what it carries."),
			CollectorLogic::forget));
	}
}

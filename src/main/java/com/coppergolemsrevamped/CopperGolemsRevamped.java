package com.coppergolemsrevamped;

import com.coppergolemsrevamped.assign.AssignMode;
import com.coppergolemsrevamped.chunk.GolemChunkLoader;
import com.coppergolemsrevamped.core.ModAttachments;
import com.coppergolemsrevamped.highlight.HighlightCommand;
import com.coppergolemsrevamped.highlight.HighlightSettings;
import com.coppergolemsrevamped.highlight.Highlights;
import com.coppergolemsrevamped.profession.butcher.ButcherProfession;
import com.coppergolemsrevamped.profession.chest_sorter.ChestSorterProfession;
import com.coppergolemsrevamped.profession.cleaner.CleanerProfession;
import com.coppergolemsrevamped.profession.crafter.CrafterProfession;
import com.coppergolemsrevamped.profession.collector.CollectorProfession;
import com.coppergolemsrevamped.profession.distributor.DistributorProfession;
import com.coppergolemsrevamped.profession.farmer.FarmerProfession;
import com.coppergolemsrevamped.profession.lumber.LumberProfession;
import com.coppergolemsrevamped.profession.smelter.SmelterProfession;
import com.coppergolemsrevamped.profession.transporter.TransporterProfession;

import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class CopperGolemsRevamped implements ModInitializer {
	public static final String MOD_ID = "coppergolemsrevamped";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		ModAttachments.init();
		GolemChunkLoader.init();
		TransporterProfession.init();
		ChestSorterProfession.init();
		CleanerProfession.init();
		CrafterProfession.init();
		FarmerProfession.init();
		LumberProfession.init();
		SmelterProfession.init();
		ButcherProfession.init();
		DistributorProfession.init();
		CollectorProfession.init();
		AssignMode.init();
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> com.coppergolemsrevamped.profession.chest_sorter.AutoSorters.clear());
		HighlightSettings.init();
		Highlights.init();
		HighlightCommand.init();
		com.coppergolemsrevamped.menu.HallMenu.init();
		LOGGER.info("Copper Golems Revamped initialized");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}

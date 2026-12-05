package com.coppergolemsrevamped.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;

@Mixin(Display.TextDisplay.class)
public interface TextDisplayAccess {
	@Invoker("setText")
	void cgr$setText(Component c);

	@Invoker("setFlags")
	void cgr$setFlags(byte flags);

	@Invoker("setBackgroundColor")
	void cgr$setBackground(int argb);
}

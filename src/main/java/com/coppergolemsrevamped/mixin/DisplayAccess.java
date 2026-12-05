package com.coppergolemsrevamped.mixin;

import com.mojang.math.Transformation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;

/**
 * Calls the private setters of the display entities so the highlighter can fill an unadded (fake) display entity and
 * read its synced data. See superdoc/features/highlights.md.
 */
@Mixin(Display.class)
public interface DisplayAccess {
	@Invoker("setTransformation")
	void cgr$setTransformation(Transformation t);

	@Invoker("setBrightnessOverride")
	void cgr$setBrightness(Brightness b);

	@Invoker("setGlowColorOverride")
	void cgr$setGlowColor(int argb);

	@Invoker("setBillboardConstraints")
	void cgr$setBillboard(Display.BillboardConstraints c);

	@Invoker("setViewRange")
	void cgr$setViewRange(float f);
}

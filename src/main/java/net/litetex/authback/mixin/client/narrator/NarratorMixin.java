package net.litetex.authback.mixin.client.narrator;

import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.text2speech.Narrator;

import net.litetex.authback.client.AuthBackClient;


@Mixin(Narrator.class)
public interface NarratorMixin
{
	@WrapMethod(method = "getNarrator")
	private static Narrator getNarrator(final Operation<Narrator> original)
	{
		if(AuthBackClient.instance().config().blockNarratorLoad().value())
		{
			LoggerFactory.getLogger(NarratorMixin.class).debug("Returning empty narrator");
			return Narrator.EMPTY;
		}
		return original.call();
	}
}

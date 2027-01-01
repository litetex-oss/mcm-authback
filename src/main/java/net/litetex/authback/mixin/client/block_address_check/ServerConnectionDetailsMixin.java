package net.litetex.authback.mixin.client.block_address_check;

import java.net.InetSocketAddress;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.litetex.authback.client.AuthBackClient;
import net.minecraft.network.ServerConnectionDetails;


@Mixin(ServerConnectionDetails.class)
public abstract class ServerConnectionDetailsMixin
{
	@WrapOperation(
		method = "remoteConnection",
		at = @At(value = "INVOKE", target = "Ljava/net/InetSocketAddress;getHostName()Ljava/lang/String;"))
	private static String getHostName(final InetSocketAddress instance, final Operation<String> original)
	{
		// Enabled when blockAddressCheck == true to prevent delay during login
		// that would otherwise not be present because it already happened in the server list
		return AuthBackClient.instance().config().blockAddressCheck().value()
			? instance.getHostString() // Same as getHostName but does not execute reverse DNS lookup (on literal IPs)
			: original.call(instance);
	}
}

package net.litetex.authback.client.network;

import java.security.KeyPair;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.litetex.authback.client.keys.ClientKeysManager;
import net.litetex.authback.shared.crypto.Ed25519Signature;
import net.litetex.authback.shared.network.ChannelNames;
import net.litetex.authback.shared.network.configuration.ConfigurationRegistrySetup;
import net.litetex.authback.shared.network.configuration.SyncPayloadC2S;
import net.litetex.authback.shared.network.configuration.SyncPayloadS2C;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;


public class AuthBackClientNetworking
{
	private static final Logger LOG = LoggerFactory.getLogger(AuthBackClientNetworking.class);
	
	private final Supplier<ClientKeysManager> clientKeysManagerSupplier;
	
	public AuthBackClientNetworking(
		final Supplier<ClientKeysManager> clientKeysManagerSupplier)
	{
		this.clientKeysManagerSupplier = clientKeysManagerSupplier;
		this.setupProtoLoginV2Discovery();
		this.setupProtoLoginV1();
		this.setupProtoConfiguration();
	}
	
	private void setupProtoLoginV2Discovery()
	{
		ClientLoginNetworking.registerGlobalReceiver(
			ChannelNames.FALLBACK_AUTH_V2_DISCOVERY,
			(_, _, _, _) -> {
				LOG.info("Fallback auth v2 discovery request from server");
				
				final FriendlyByteBuf responseBuf = new FriendlyByteBuf(Unpooled.buffer());
				
				final List<byte[]> availableEncodedPublicKeys =
					this.clientKeysManagerSupplier.get().allAvailableEncodedPublicKeys();
				responseBuf.writeInt(availableEncodedPublicKeys.size());
				availableEncodedPublicKeys.forEach(responseBuf::writeByteArray);
				
				this.setupProtoLoginV2Challenge();
				
				return CompletableFuture.completedFuture(responseBuf);
			}
		);
	}
	
	private void setupProtoLoginV2Challenge()
	{
		ClientLoginNetworking.registerReceiver(
			ChannelNames.FALLBACK_AUTH_V2_CHALLENGE,
			(_, _, buf, _) -> {
				LOG.info("Fallback auth v2 challenge request from server");
				
				final ClientKeysManager clientKeysManager = this.clientKeysManagerSupplier.get();
				
				final byte[] challenge = buf.readByteArray();
				final byte[] publicEncodedKey = buf.readByteArray();
				
				final FriendlyByteBuf responseBuf = new FriendlyByteBuf(Unpooled.buffer());
				
				clientKeysManager.findKeyPairByPublicKey(publicEncodedKey)
					.ifPresentOrElse(
						keyPair -> {
							responseBuf.writeBoolean(true); // Found key
							responseBuf.writeByteArray(Ed25519Signature.createSignature(
								challenge,
								keyPair.getPrivate()));
							responseBuf.writeBoolean(keyPair == clientKeysManager.primaryKeyPair());
						},
						() -> responseBuf.writeBoolean(false));
				
				return CompletableFuture.completedFuture(responseBuf);
			}
		);
	}
	
	private void setupProtoLoginV1()
	{
		ClientLoginNetworking.registerGlobalReceiver(
			ChannelNames.FALLBACK_AUTH_V1,
			(_, _, buf, _) -> {
				
				LOG.info("Fallback auth v1 request from server");
				
				final byte[] challenge = buf.readByteArray();
				
				final KeyPair keyPair = this.clientKeysManagerSupplier.get().primaryKeyPair();
				
				final FriendlyByteBuf responseBuf = new FriendlyByteBuf(Unpooled.buffer());
				responseBuf.writeByteArray(Ed25519Signature.createSignature(
					challenge,
					keyPair.getPrivate()));
				responseBuf.writeByteArray(keyPair.getPublic().getEncoded());
				
				return CompletableFuture.completedFuture(responseBuf);
			}
		);
	}
	
	private void setupProtoConfiguration()
	{
		ConfigurationRegistrySetup.setup();
		
		ClientConfigurationNetworking.registerGlobalReceiver(
			SyncPayloadS2C.ID,
			(payload, context) -> {
				if(!ClientConfigurationNetworking.canSend(SyncPayloadC2S.ID))
				{
					LOG.debug("Unable to send {}", SyncPayloadC2S.ID);
					return;
				}
				
				LOG.info("Synchronizing with server");
				final KeyPair keyPair = this.clientKeysManagerSupplier.get().primaryKeyPair();
				context.packetListener().send(new ServerboundCustomPayloadPacket(new SyncPayloadC2S(
					Ed25519Signature.createSignature(
						payload.challenge(),
						keyPair.getPrivate()),
					keyPair.getPublic().getEncoded()
				)));
			});
	}
}

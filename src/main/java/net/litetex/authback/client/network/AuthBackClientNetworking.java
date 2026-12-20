package net.litetex.authback.client.network;

import java.security.KeyPair;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.IntStream;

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
		this.setupProtoLoginV2();
		this.setupProtoLoginV1();
		this.setupProtoConfiguration();
	}
	
	private void setupProtoLoginV2()
	{
		ClientLoginNetworking.registerGlobalReceiver(
			ChannelNames.FALLBACK_AUTH_V2,
			(_, _, buf, _) -> {
				
				LOG.info("Fallback auth v2 request from server");
				
				final ClientKeysManager clientKeysManager = this.clientKeysManagerSupplier.get();
				
				final byte[] challenge = buf.readByteArray();
				
				final FriendlyByteBuf responseBuf = new FriendlyByteBuf(Unpooled.buffer());
				
				IntStream.range(0, buf.readInt())
					.mapToObj(_ -> buf.readByteArray())
					.toList() // Fully drain
					.stream()
					.map(clientKeysManager::findKeyPairByPublicKey)
					.filter(Objects::nonNull)
					.findFirst()
					.ifPresentOrElse(
						keyPair -> {
							responseBuf.writeBoolean(true); // Found key
							responseBuf.writeByteArray(Ed25519Signature.createSignature(
								challenge,
								keyPair.getPrivate()));
							responseBuf.writeByteArray(keyPair.getPublic().getEncoded());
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

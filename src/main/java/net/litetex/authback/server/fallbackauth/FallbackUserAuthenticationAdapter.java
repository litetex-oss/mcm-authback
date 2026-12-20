package net.litetex.authback.server.fallbackauth;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.security.PublicKey;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.authlib.GameProfile;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.fabricmc.fabric.impl.networking.server.ServerNetworkingImpl;
import net.litetex.authback.common.gameprofile.GameProfileCacheManager;
import net.litetex.authback.server.keys.ServerProfilePublicKeysManager;
import net.litetex.authback.shared.crypto.Ed25519Signature;
import net.litetex.authback.shared.crypto.SecureRandomByteArrayCreator;
import net.litetex.authback.shared.network.ChannelNames;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.util.StringUtil;


public class FallbackUserAuthenticationAdapter
{
	private static final Logger LOG = LoggerFactory.getLogger(FallbackUserAuthenticationAdapter.class);
	
	private final Supplier<ServerProfilePublicKeysManager> serverProfilePublicKeysManagerSupplier;
	private final Supplier<GameProfileCacheManager> gameProfileCacheManagerSupplier;
	@Nullable
	private final FallbackAuthRateLimiter rateLimiter;
	
	public FallbackUserAuthenticationAdapter(
		final Supplier<ServerProfilePublicKeysManager> serverProfilePublicKeysManagerSupplier,
		final Supplier<GameProfileCacheManager> gameProfileCacheManagerSupplier,
		@Nullable final FallbackAuthRateLimiter rateLimiter)
	{
		this.serverProfilePublicKeysManagerSupplier = serverProfilePublicKeysManagerSupplier;
		this.gameProfileCacheManagerSupplier = gameProfileCacheManagerSupplier;
		this.rateLimiter = rateLimiter;
	}
	
	private ServerProfilePublicKeysManager serverProfilePublicKeysManager()
	{
		return this.serverProfilePublicKeysManagerSupplier.get();
	}
	
	private GameProfileCacheManager gameProfileCacheManager()
	{
		return this.gameProfileCacheManagerSupplier.get();
	}
	
	public void doFallbackAuth(
		final ServerLoginPacketListenerImpl loginPacketListener,
		final Runnable defaultAction,
		final Consumer<String> customDisconnectAction,
		final SuccessAction successAction)
	{
		try
		{
			this.handleFallbackAuthS2C(loginPacketListener, defaultAction, customDisconnectAction, successAction);
		}
		catch(final Exception ex)
		{
			LOG.error("Unexpected error during fallback auth S2C process", ex);
			customDisconnectAction.accept("Internal fallback error");
		}
	}
	
	private void handleFallbackAuthS2C(
		final ServerLoginPacketListenerImpl loginPacketListener,
		final Runnable defaultAction,
		final Consumer<String> customDisconnectAction,
		final SuccessAction successAction)
	{
		if(this.rateLimitExceeded(loginPacketListener, defaultAction, customDisconnectAction))
		{
			return;
		}
		
		final String requestedUsername = loginPacketListener.requestedUsername;
		LOG.info("Trying fallback auth for username={}", requestedUsername);
		if(requestedUsername == null || requestedUsername.isEmpty() || !StringUtil.isValidPlayerName(requestedUsername))
		{
			LOG.info("Aborting due to invalid username={}", requestedUsername);
			defaultAction.run();
			return;
		}
		
		final GameProfile gameProfile = this.getGameProfileFor(loginPacketListener, requestedUsername);
		if(gameProfile == null)
		{
			LOG.info("Unable to find matching profile for username={}", requestedUsername);
			defaultAction.run();
			return;
		}
		if(!this.serverProfilePublicKeysManager().hasAnyKeyQuickCheck(gameProfile.id()))
		{
			LOG.info("No public key for {}", gameProfile.id());
			defaultAction.run();
			return;
		}
		
		this.sendFallbackAuthV2Discovery(
			loginPacketListener,
			defaultAction,
			customDisconnectAction,
			successAction,
			gameProfile);
	}
	
	private void sendFallbackAuthV2Discovery(
		final ServerLoginPacketListenerImpl loginPacketListener,
		final Runnable defaultAction,
		final Consumer<String> customDisconnectAction,
		final SuccessAction successAction,
		final GameProfile gameProfile)
	{
		ServerLoginNetworking.registerReceiver(
			loginPacketListener,
			ChannelNames.FALLBACK_AUTH_V2_DISCOVERY,
			(_, _, understood, buf, _, _) -> {
				LOG.debug("Fallback auth v2 discovery response from client[id={}]", gameProfile.id());
				if(!understood)
				{
					LOG.info("Client[id={}] did not understand fallback auth v2 discovery", gameProfile.id());
					defaultAction.run();
					return;
				}
				
				final int availableKeys = buf.readInt();
				IntStream.range(0, availableKeys)
					.mapToObj(_ -> buf.readByteArray())
					.toList() // Fully drain
					.stream()
					.map(publicKeyEncoded -> this.serverProfilePublicKeysManager()
						.find(gameProfile.id(), publicKeyEncoded)
						.map(pk -> Map.entry(publicKeyEncoded, pk)))
					.filter(Optional::isPresent)
					.findFirst()
					.flatMap(Function.identity())
					.ifPresentOrElse(
						e -> this.sendFallbackAuthV2Challenge(
							loginPacketListener,
							customDisconnectAction,
							successAction,
							gameProfile,
							e.getKey(),
							e.getValue()),
						() -> customDisconnectAction.accept("No offered public key on server")
					);
			}
		);
		
		sendPacket(
			loginPacketListener,
			ChannelNames.FALLBACK_AUTH_V2_DISCOVERY,
			new FriendlyByteBuf(Unpooled.buffer()));
	}
	
	private void sendFallbackAuthV2Challenge(
		final ServerLoginPacketListenerImpl loginPacketListener,
		final Consumer<String> customDisconnectAction,
		final SuccessAction successAction,
		final GameProfile gameProfile,
		final byte[] publicKeyEncoded,
		final PublicKey publicKey)
	{
		final byte[] challenge = SecureRandomByteArrayCreator.create(4);
		
		ServerLoginNetworking.registerReceiver(
			loginPacketListener,
			ChannelNames.FALLBACK_AUTH_V2_CHALLENGE,
			(_, _, understood, buf, _, _) -> {
				LOG.debug("Fallback auth v2 challenge response from client[id={}]", gameProfile.id());
				if(!understood)
				{
					LOG.info("Client[id={}] did not understand fallback auth v2 challenge", gameProfile.id());
					customDisconnectAction.accept("Protocol not understood");
					return;
				}
				
				try
				{
					this.handleFallbackAuthC2S(
						customDisconnectAction,
						successAction,
						buf,
						gameProfile,
						challenge,
						publicKeyEncoded,
						publicKey);
				}
				catch(final Exception ex)
				{
					LOG.error("Unexpected error during fallback auth C2S process", ex);
					customDisconnectAction.accept("Internal fallback error");
				}
			});
		
		final FriendlyByteBuf requestBuf = new FriendlyByteBuf(Unpooled.buffer());
		requestBuf.writeByteArray(challenge);
		requestBuf.writeByteArray(publicKey.getEncoded());
		sendPacket(
			loginPacketListener,
			ChannelNames.FALLBACK_AUTH_V2_CHALLENGE,
			requestBuf);
	}
	
	private static void sendPacket(
		final ServerLoginPacketListenerImpl loginPacketListener,
		final Identifier channel,
		final FriendlyByteBuf requestBuf)
	{
		ServerNetworkingImpl.getAddon(loginPacketListener)
			.sendPacket(channel, requestBuf);
	}
	
	private GameProfile getGameProfileFor(
		final ServerLoginPacketListenerImpl loginPacketListener,
		final String requestedUsername)
	{
		final GameProfile profile = this.gameProfileCacheManager().findByName(requestedUsername);
		if(profile != null)
		{
			return profile;
		}
		
		LOG.debug("Failed to find internally cached game profile[name={}], trying nameToIdCache", requestedUsername);
		
		return loginPacketListener.server.services().nameToIdCache().get(requestedUsername)
			// nameToIdCache Lookup is case-insensitive
			// -> Ensure that the requestUsername EXACTLY matches to prevent conflicts
			.filter(nameAndId -> nameAndId.name().equals(requestedUsername))
			.map(nameAndId -> {
				LOG.warn(
					"Failed to find cached game profile[name={}], but was able to use nameToIdCache. "
						+ "Creating temporary profile[uuid={}] without profile properties!",
					requestedUsername,
					nameAndId.id());
				return new GameProfile(nameAndId.id(), nameAndId.name());
			})
			.orElse(null);
	}
	
	private boolean rateLimitExceeded(
		final ServerLoginPacketListenerImpl loginPacketListener,
		final Runnable defaultAction,
		final Consumer<String> customDisconnectAction)
	{
		if(this.rateLimiter == null)
		{
			// Rate Limiter is disabled
			return false;
		}
		
		final SocketAddress remoteSocketAddress = loginPacketListener.connection.getRemoteAddress();
		if(!(remoteSocketAddress instanceof final InetSocketAddress inetSocketAddr))
		{
			LOG.warn("Failed handle type of remoteAddress {}", remoteSocketAddress);
			defaultAction.run();
			return true;
		}
		
		final InetAddress address = inetSocketAddr.getAddress();
		if(this.rateLimiter.isAddressRateLimited(address))
		{
			LOG.debug("Address exceeded rate limit: {}", address);
			customDisconnectAction.accept("Too many requests");
			return true;
		}
		return false;
	}
	
	private void handleFallbackAuthC2S(
		final Consumer<String> customDisconnectAction,
		final SuccessAction successAction,
		final FriendlyByteBuf buf,
		final GameProfile gameProfile,
		final byte[] challenge,
		final byte[] publicKeyEncoded,
		final PublicKey publicKey)
	{
		if(!buf.readBoolean())
		{
			customDisconnectAction.accept("Client does not known server sent public key");
			return;
		}
		
		final byte[] signature = buf.readByteArray();
		if(!Ed25519Signature.isValidSignature(challenge, signature, publicKey))
		{
			customDisconnectAction.accept("Received invalid signature");
			return;
		}
		
		final boolean isPrimaryKey = buf.readBoolean();
		// Mark key as used
		this.serverProfilePublicKeysManager().add(gameProfile.id(), publicKeyEncoded, publicKey);
		successAction.onSuccess(gameProfile, isPrimaryKey);
	}
	
	@FunctionalInterface
	public interface SuccessAction
	{
		void onSuccess(GameProfile gameProfile, boolean clientUsedPrimaryKey);
	}
}

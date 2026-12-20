package net.litetex.authback.client;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.litetex.authback.client.config.AuthBackClientConfig;
import net.litetex.authback.client.config.compat.AuthBackClientConfigCompat;
import net.litetex.authback.client.keys.ClientKeysManager;
import net.litetex.authback.client.network.AuthBackClientNetworking;
import net.litetex.authback.common.AuthBackCommon;
import net.litetex.authback.shared.AuthBack;
import net.litetex.lang.LazyConstantSuppliers;


public class AuthBackClient extends AuthBack
{
	private static final Logger LOG = LoggerFactory.getLogger(AuthBackClient.class);
	
	private static AuthBackClient instance;
	
	public static AuthBackClient instance()
	{
		return instance;
	}
	
	public static void setInstance(final AuthBackClient authBackClient)
	{
		instance = authBackClient;
	}
	
	private final Supplier<ClientKeysManager> clientKeysManagerSupplier;
	private final AuthBackClientConfig config;
	
	public AuthBackClient(final List<AuthBackClientConfigCompat> configCompats)
	{
		super("client");
		
		this.config = new AuthBackClientConfig(this.lowLevelConfig, configCompats);
		
		final CompletableFuture<ClientKeysManager> cfClientsKeyManager =
			CompletableFuture.supplyAsync(() -> new ClientKeysManager(
				this.authbackDir,
				this.lowLevelConfig.getInteger("keys.rotate-after-days")
					.orElse(100),
				this.lowLevelConfig.getInteger("keys.expire-after-rotate-days")
					.orElse(AuthBackCommon.USERNAME_SAFE_DAYS + 1)));
		this.clientKeysManagerSupplier = LazyConstantSuppliers.of(cfClientsKeyManager::join);
		
		LOG.debug(
			"Created, configCompats={}",
			configCompats.stream()
				.map(c -> c.getClass().getName())
				.toList());
	}
	
	public void initialize()
	{
		// Create and setup
		new AuthBackClientNetworking(this.clientKeysManagerSupplier);
		
		LOG.debug("Initialized");
	}
	
	public AuthBackClientConfig config()
	{
		return this.config;
	}
	
	public String currentPublicKeyHex()
	{
		return this.clientKeysManagerSupplier.get().primaryPublicKeyHex();
	}
	
	public void regenerateKeys()
	{
		this.clientKeysManagerSupplier.get().regenerate();
	}
}

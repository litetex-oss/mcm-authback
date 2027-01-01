package net.litetex.authback.client.keys;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.litetex.authback.shared.io.Persister;
import net.minecraft.client.Minecraft;


public final class LegacyClientKeysMigrator
{
	private static final Logger LOG = LoggerFactory.getLogger(LegacyClientKeysMigrator.class);
	
	static void tryMigrateLegacyFile(final Path authbackDir, final ClientKeysManager.PersistentState persistentState)
	{
		final Path legacyFile = authbackDir.resolve("key-states.json");
		if(Files.exists(legacyFile))
		{
			Persister.tryRead(LOG, legacyFile, KeyStates.class)
				.map(KeyStates::getV1)
				.map(m -> m.get(
					Minecraft.getInstance().getUser().getProfileId().toString()))
				.map(lk -> new ClientKeysManager.PersistentState.PersistentKeyPairInfo(
					lk.publicKey(),
					lk.privateKey(),
					lk.lastAccessedAt()
				))
				.ifPresent(persistentState.keys()::add);
			
			LOG.info("Migrated legacy key-states file");
			try
			{
				Files.delete(legacyFile);
			}
			catch(final IOException e)
			{
				LOG.warn("Failed to delete legacy file");
			}
		}
	}
	
	static class KeyStates
	{
		private Map<String, KeyState> v1 = new HashMap<>();
		
		Map<String, KeyState> getV1()
		{
			return this.v1;
		}
		
		void setV1(final Map<String, KeyState> v1)
		{
			this.v1 = v1;
		}
		
		record KeyState(
			String privateKey,
			String publicKey,
			Instant createdAt,
			Instant lastAccessedAt
		)
		{
		}
	}
	
	private LegacyClientKeysMigrator()
	{
	}
}

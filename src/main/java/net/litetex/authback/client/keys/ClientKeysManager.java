package net.litetex.authback.client.keys;

import static net.litetex.authback.shared.collections.AdvancedCollectors.toLinkedHashMap;

import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.litetex.authback.shared.crypto.Ed25519KeyDecoder;
import net.litetex.authback.shared.crypto.Ed25519Signature;
import net.litetex.authback.shared.crypto.SecureRandomByteArrayCreator;
import net.litetex.authback.shared.external.org.apache.commons.codec.binary.Hex;
import net.litetex.authback.shared.io.Persister;
import net.litetex.authback.shared.sync.SynchronizedContainer;
import net.minecraft.client.Minecraft;


public class ClientKeysManager
{
	private static final Logger LOG = LoggerFactory.getLogger(ClientKeysManager.class);
	
	private final Duration rotateAfter;
	private final Duration expireAfter;
	
	private final Path stateFile;
	private final PlayerKeyPairInfos playerKeyPairInfos = new PlayerKeyPairInfos();
	
	public ClientKeysManager(
		final Path authbackDir,
		final int rotateAfterDays,
		final int expireAfterRotateDays)
	{
		this.rotateAfter = Duration.ofDays(rotateAfterDays);
		this.expireAfter = this.rotateAfter.plus(Duration.ofDays(expireAfterRotateDays));
		
		this.stateFile = authbackDir
			.resolve("key-states-v2")
			.resolve(Minecraft.getInstance().getUser().getProfileId() + ".json");
		
		this.init(authbackDir);
	}
	
	private void init(final Path authbackDir)
	{
		final long startMs = System.currentTimeMillis();
		
		try
		{
			final LinkedHashMap<Integer, KeyPairInfo> keyPairInfos =
				Persister.tryRead(LOG, this.stateFile, PersistentState.class)
					.orElseGet(() -> {
						final PersistentState persistentState = new PersistentState(new ArrayList<>());
						LegacyClientKeysMigrator.tryMigrateLegacyFile(authbackDir, persistentState);
						return persistentState;
					})
					.ensureKeys()
					.stream()
					.filter(Objects::nonNull)
					.map(p -> {
						final byte[] publicKeyBytes;
						final KeyPair keyPair;
						try
						{
							publicKeyBytes = Hex.decodeHex(p.publicKey());
							keyPair = this.decode(publicKeyBytes, Hex.decodeHex(p.privateKey()));
						}
						catch(final Exception ex)
						{
							LOG.warn("Failed to decode stored keypair publicKey={}", p.publicKey(), ex);
							return null;
						}
						
						return Map.entry(
							Arrays.hashCode(publicKeyBytes),
							new KeyPairInfo(
								keyPair,
								publicKeyBytes,
								p.publicKey(),
								p.privateKey(),
								p.createdAt()
							)
						);
					})
					.filter(Objects::nonNull)
					.collect(toLinkedHashMap(Map.Entry::getKey, Map.Entry::getValue));
			
			this.cleanUpAndRotate(keyPairInfos);
			
			this.updatePlayerKeyPairInfos(keyPairInfos);
			this.saveAsync();
			
			LOG.debug(
				"Took {}ms to read key pairs",
				System.currentTimeMillis() - startMs);
		}
		catch(final Exception ex)
		{
			LOG.warn("Failed to read file['{}']", this.stateFile, ex);
			
			this.regenerate();
		}
		
		LOG.info(
			"Initialized keyPairs for current user: {}",
			this.playerKeyPairInfos.supplyWithLock(LinkedHashMap::new).values()
				.stream()
				.map(kpi -> "publicKey=" + kpi.publicKeyHex() + ", createdAt=" + kpi.createdAt())
				.toList());
	}
	
	public void regenerate()
	{
		final LinkedHashMap<Integer, KeyPairInfo> keyPairInfos = new LinkedHashMap<>();
		this.generateAndAddNewKeyPair(keyPairInfos);
		this.updatePlayerKeyPairInfos(keyPairInfos);
		this.saveAsync();
		
		LOG.info("Regenerated keys");
	}
	
	private void updatePlayerKeyPairInfos(final LinkedHashMap<Integer, KeyPairInfo> keyPairInfos)
	{
		this.playerKeyPairInfos.execWithLock(data -> {
			data.clear();
			data.putAll(keyPairInfos);
		});
	}
	
	private KeyPair decode(final byte[] publicKey, final byte[] privateKey) throws Exception
	{
		final Ed25519KeyDecoder keyDecoder = new Ed25519KeyDecoder();
		
		final KeyPair keyPair = new KeyPair(
			keyDecoder.decodePublic(publicKey),
			keyDecoder.decodePrivate(privateKey));
		// Validate that they match
		final byte[] challenge = SecureRandomByteArrayCreator.create(4);
		if(!Ed25519Signature.isValidSignature(
			challenge,
			Ed25519Signature.createSignature(challenge, keyPair.getPrivate()),
			keyPair.getPublic()))
		{
			throw new IllegalStateException("Signature match failed");
		}
		return keyPair;
	}
	
	private void cleanUpAndRotate(final LinkedHashMap<Integer, KeyPairInfo> keyPairInfos)
	{
		final Instant now = Instant.now();
		
		if(!keyPairInfos.isEmpty())
		{
			// Delete all expired keys
			final Instant expireCreatedAt = now.minus(this.expireAfter);
			for(final KeyPairInfo kpi : new ArrayList<>(keyPairInfos.values()))
			{
				if(!kpi.createdAt().isBefore(expireCreatedAt))
				{
					break;
				}
				final KeyPairInfo expireKeyPairInfo = keyPairInfos.pollFirstEntry().getValue();
				LOG.info(
					"Deleting expired key: {} - createdAt: {}",
					expireKeyPairInfo.publicKeyHex(),
					expireKeyPairInfo.createdAt());
			}
		}
		
		// If there is no key...
		if(keyPairInfos.isEmpty()
			// or the primary key must be rotated...
			|| keyPairInfos.lastEntry().getValue().createdAt().isBefore(
			now.minus(this.rotateAfter)))
		{
			// generated a new one
			this.generateAndAddNewKeyPair(keyPairInfos);
		}
	}
	
	private void generateAndAddNewKeyPair(final LinkedHashMap<Integer, KeyPairInfo> keyPairInfos)
	{
		final KeyPair keyPair = createKeyPairGenerator().generateKeyPair();
		final byte[] publicKeyEncoded = keyPair.getPublic().getEncoded();
		final KeyPairInfo keyPairInfo = new KeyPairInfo(
			keyPair,
			publicKeyEncoded,
			Hex.encodeHexString(publicKeyEncoded),
			Hex.encodeHexString(keyPair.getPrivate().getEncoded()),
			Instant.now());
		LOG.info("Generated new primary key: {}", keyPairInfo.publicKeyHex());
		keyPairInfos.putLast(Arrays.hashCode(publicKeyEncoded), keyPairInfo);
	}
	
	private void saveAsync()
	{
		CompletableFuture.runAsync(this::saveToFile);
	}
	
	private synchronized void saveToFile()
	{
		final List<PersistentState.PersistentKeyPairInfo> toSave =
			this.playerKeyPairInfos.supplyWithLock(m -> new ArrayList<>(m.values()))
				.stream()
				.map(KeyPairInfo::persist)
				.toList();
		
		Persister.trySave(LOG, this.stateFile, () -> new PersistentState(toSave));
	}
	
	public List<byte[]> allAvailableEncodedPublicKeys()
	{
		final List<KeyPairInfo> keyPairInfos =
			this.playerKeyPairInfos.supplyWithLock(m -> new ArrayList<>(m.values()));
		Collections.reverse(keyPairInfos);
		return keyPairInfos.stream()
			.map(KeyPairInfo::publicKeyEncoded)
			.toList();
	}
	
	public Optional<KeyPair> findKeyPairByPublicKey(final byte[] encodedPublicKey)
	{
		final int hash = Arrays.hashCode(encodedPublicKey);
		return Optional.ofNullable(this.playerKeyPairInfos.supplyWithLock(m -> m.get(hash)))
			.map(KeyPairInfo::keyPair);
	}
	
	public String primaryPublicKeyHex()
	{
		return this.primaryKeyPairInfo().publicKeyHex();
	}
	
	public KeyPair primaryKeyPair()
	{
		return this.primaryKeyPairInfo().keyPair();
	}
	
	private KeyPairInfo primaryKeyPairInfo()
	{
		return this.playerKeyPairInfos.supplyWithLock(SequencedMap::lastEntry).getValue();
	}
	
	private static KeyPairGenerator createKeyPairGenerator()
	{
		try
		{
			return KeyPairGenerator.getInstance("Ed25519");
		}
		catch(final NoSuchAlgorithmException e)
		{
			throw new IllegalStateException("Failed to find ED25519 algorithm", e);
		}
	}
	
	static class PlayerKeyPairInfos extends SynchronizedContainer<LinkedHashMap<Integer, KeyPairInfo>>
	{
		PlayerKeyPairInfos()
		{
			this(new LinkedHashMap<>());
		}
		
		PlayerKeyPairInfos(final LinkedHashMap<Integer, KeyPairInfo> value)
		{
			super(value);
		}
	}
	
	
	record KeyPairInfo(
		KeyPair keyPair,
		byte[] publicKeyEncoded,
		String publicKeyHex,
		String privateKeyHex,
		Instant createdAt
	)
	{
		PersistentState.PersistentKeyPairInfo persist()
		{
			return new PersistentState.PersistentKeyPairInfo(
				this.publicKeyHex,
				this.privateKeyHex,
				this.createdAt()
			);
		}
	}
	
	
	record PersistentState(
		List<PersistentKeyPairInfo> keys
	)
	{
		List<PersistentKeyPairInfo> ensureKeys()
		{
			return this.keys != null ? this.keys : List.of();
		}
		
		record PersistentKeyPairInfo(
			String publicKey,
			String privateKey,
			Instant createdAt
		)
		{
		}
	}
}

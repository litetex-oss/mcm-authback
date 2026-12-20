package net.litetex.authback.client.config;

import java.util.List;

import net.litetex.authback.client.config.compat.AuthBackClientConfigCompat;
import net.litetex.authback.shared.config.ConfigValueContainer;
import net.litetex.authback.shared.config.Configuration;


public record AuthBackClientConfig(
	// Rotate keys after this amount of days
	ConfigValueContainer<Integer> keyRotateAfterDays,
	// Delete keys after this amount of days
	ConfigValueContainer<Integer> keyExpireAfterDays,
	// Replaces the server blocklist check with a dummy that will do no initial fetching
	ConfigValueContainer<Boolean> blockAddressCheck,
	// Block fetching of profile/chat-signing keys
	// This will result in not being able to join servers that have enforce-secure-profile set to true
	ConfigValueContainer<Boolean> blockFetchingProfileKeys,
	// Blocks initial fetching of Realms news, notifications, etc
	ConfigValueContainer<Boolean> blockRealmsFetching,
	// Suppresses all joinServer errors
	// WARNING: Allows to join servers with possibly invalid session data
	ConfigValueContainer<Boolean> suppressAllServerJoinErrors,
	// Forces the skin to be downloaded using a secure (https) connection
	ConfigValueContainer<Boolean> forceSecureSkinDownload,
	// Disable the signaling client (constant websocket connection)
	ConfigValueContainer<SignalingState> signalingState,
	UserAPIConfig userAPIConfig,
	// Disables sending a legacy ping (for servers running 1.6.4 or lower) in the server list
	// when the normal ping fails or times out
	ConfigValueContainer<Boolean> preventLegacyServerPing,
	// Disables LAN Server detection
	ConfigValueContainer<Boolean> disableLANServerDetection,
	// Compacts the title screen by repositioning or removing redundant buttons
	ConfigValueContainer<Boolean> compactTitleScreen,
	// Disables fade in of some screens
	// Game starts 2s faster which is a lot when you're debugging it often
	ConfigValueContainer<Boolean> immediatelyShowScreens
)
{
	@SuppressWarnings("checkstyle:MagicNumber")
	public AuthBackClientConfig(final Configuration config, final List<AuthBackClientConfigCompat> compats)
	{
		this(
			ConfigValueContainer.integer(config, "key-rotate-after-days", 100),
			ConfigValueContainer.integer(config, "key-expire-after-days", 130),
			ConfigValueContainer.bool(config, "block-address-check", true),
			ConfigValueContainer.bool(config, "block-profile-keys-fetching", false),
			ConfigValueContainer.bool(config, "block-realms-fetching", false),
			ConfigValueContainer.bool(config, "suppress-all-server-join-errors", false),
			ConfigValueContainer.bool(config, "force-secure-skin-download", false),
			new ConfigValueContainer<>(
				config,
				"signaling",
				SignalingState.AUTO_DISABLE,
				(c, path) -> c.getString(path)
					// Prevent exception when value is not found
					.map(SignalingState.VALUES::get),
				(c, path, val) -> {
					if(val == SignalingState.AUTO_DISABLE)
					{
						c.remove(path);
						return;
					}
					c.setString(path, val.name());
				}
			),
			new UserAPIConfig(config),
			ConfigValueContainer.bool(config, "prevent-legacy-server-ping", true),
			ConfigValueContainer.bool(config, "disable-lan-server-detection", false),
			new ConfigValueContainer<>(
				config,
				"compact-title-screen",
				false,
				Configuration::getBoolean,
				(c, path, b) -> {
					c.setBoolean(path, b);
					compats.forEach(compat -> compat.onCompatTitleScreenSetIntoConfig(b));
				}),
			ConfigValueContainer.bool(config, "immediately-show-screens", false)
		);
	}
	
	public void lockDown()
	{
		this.blockAddressCheck().setWithoutSave(true);
		this.blockFetchingProfileKeys().setWithoutSave(true);
		this.blockRealmsFetching().setWithoutSave(true);
		this.forceSecureSkinDownload().setWithoutSave(true);
		this.signalingState().setWithoutSave(SignalingState.DISABLE);
		
		this.userAPIConfig().lockDown();
		
		this.preventLegacyServerPing().setWithoutSave(true);
		this.immediatelyShowScreens().setWithoutSave(true);
		this.compactTitleScreen().set(true);
	}
	
	public record UserAPIConfig(
		// Simulates that the user API is in offline/dummy mode. This means that
		// * No user properties (like SERVERS_ALLOWED, CHAT_ALLOWED, TELEMETRY_ENABLED) will be fetched.
		// Instead the defaults will be used.
		// * The player blocklist will not work
		// * No telemetry will be available
		// * No keypair will be available (see blockFetchingProfileKeys)
		// * Abuse reporting will not be available
		ConfigValueContainer<Boolean> dummyMode,
		ConfigValueContainer<Boolean> blockFetchProperties,
		ConfigValueContainer<Boolean> blockFetchBlocklist,
		ConfigValueContainer<Boolean> blockTelemetry,
		ConfigValueContainer<Boolean> blockReportAbuse
	)
	{
		public UserAPIConfig(final Configuration config)
		{
			this(
				ConfigValueContainer.bool(config, "userapi-dummy-mode", false),
				ConfigValueContainer.bool(config, "userapi-block-fetch-properties", false),
				ConfigValueContainer.bool(config, "userapi-block-fetch-blocklist", false),
				ConfigValueContainer.bool(config, "userapi-block-telemetry", false),
				ConfigValueContainer.bool(config, "userapi-block-report-abuse", false)
			);
		}
		
		public void lockDown()
		{
			this.dummyMode().setWithoutSave(true);
			this.blockTelemetry().setWithoutSave(true);
		}
	}
}

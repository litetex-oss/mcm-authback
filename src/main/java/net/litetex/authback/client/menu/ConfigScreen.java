package net.litetex.authback.client.menu;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

import net.litetex.authback.client.AuthBackClient;
import net.litetex.authback.client.config.AuthBackClientConfig;
import net.litetex.authback.client.config.SignalingState;
import net.litetex.authback.shared.config.ConfigValueContainer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.PresenceSharing;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OnlineOptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;


public class ConfigScreen extends OptionsSubScreen
{
	private final AuthBackClient abClient;
	
	public ConfigScreen(
		final Screen screen,
		final Options options)
	{
		super(screen, options, Component.literal("AuthBack"));
		this.abClient = AuthBackClient.instance();
	}
	
	@Override
	protected void addOptions()
	{
		this.addKeyManagementOptions();
		this.addAPIInteractionOptions();
		this.addUserAPIInteractionOptions();
		this.addAdvancedOptions();
	}
	
	private void addKeyManagementOptions()
	{
		this.addCategory(Component.literal("Key Management"));
		this.list.addSmall(
			Button.builder(
					Component.literal("Copy public key"),
					ignored -> {
						this.minecraft.keyboardHandler.setClipboard(this.abClient.currentPublicKeyHex());
						this.showToast(Component.literal("Copied public key to clipboard"), 2000L);
					})
				.build(),
			Button.builder(
					Component.literal("Regenerate keys"),
					ignored ->
						this.minecraft.setScreenAndShow(
							new ConfirmScreen(
								yes -> {
									if(yes)
									{
										this.abClient.regenerateKeys();
										this.showToast(Component.literal("Regenerated keys"), 4000L);
									}
									this.minecraft.setScreenAndShow(this);
								},
								Component.literal("Confirm Regeneration"),
								Component.literal(
									"""
										You should only regenerate your keys when your PRIVATE key got compromised.
										In such a case you should also remove the key from existing servers using \
										/authback public_keys remove self
										
										Also note that servers will only be notified about your changed keys when you \
										login to them again.
										
										Continue with regeneration?"""))))
				.build()
		);
	}
	
	private void addAPIInteractionOptions()
	{
		final AuthBackClientConfig config = this.abClient.config();
		
		this.addCategory(Component.literal("API Interaction"));
		Stream.of(
				new BooleanConfigData(
					config.blockRealmsFetching(),
					"Block/Delay fetching initial Realms data",
					"Blocks initial fetching of Realms news, notifications, ..."
				),
				new BooleanConfigData(
					config.blockFetchingProfileKeys(),
					"Block fetching profile/chat-signing keys",
					"NOTE: You will NOT be able to join servers that have "
						+ "enforce-secure-profile set to true when this is enabled"
				),
				new BooleanConfigData(
					config.blockAddressCheck(),
					"Disable server address check",
					"""
						Disables the central server blocklist lookup.
						Massively improves the performance when looking up literal IPs \
						as the required Reverse DNS lookup will no longer be executed."""
				),
				new BooleanConfigData(
					config.suppressAllServerJoinErrors(),
					"Suppress any joinServer error",
					"""
						Blocks all errors encountered when calling joinServer.
						This can workaround problems when the API is misbehaving and returning incorrect responses.
						
						WARNING: Allows joining servers with possibly invalid session data"""
				),
				new BooleanConfigData(
					config.forceSecureSkinDownload(),
					"Force secure skin download",
					"Forces player skins to be download via secure HTTPS instead of HTTP"
				))
			.map(BooleanConfigData::createButton)
			.forEach(this::addBigEntry);
		
		this.addSignalingOption(config);
	}
	
	private void addSignalingOption(final AuthBackClientConfig config)
	{
		final boolean signalingCurrentlyEnabled = this.minecraft.signalingClient != null;
		this.addBigEntry(CycleButton.builder(
				state ->
					switch(state)
					{
						case DEFAULT -> CommonComponents.OPTION_ON;
						case AUTO_DISABLE -> Component.literal("Disable when not needed");
						case DISABLE -> CommonComponents.OPTION_OFF;
					},
				config.signalingState().value())
			.withValues(SignalingState.values())
			.withTooltip(_ -> Tooltip.create(Component.empty()
				.append("""
					On startup the "signaling" client establishes a PERMANENT connection \
					to Mojang to "instantly" receive e.g. friend requests or presence updates.
					When disabling this you will only receive updates periodically or after restarting the game.
					""")
				.append(Component.literal("""
						The established connection can be used to exactly track how long you play.
						""")
					.withStyle(ChatFormatting.YELLOW))
				.append(Component.literal("Current state: "))
				.append(Component.literal(signalingCurrentlyEnabled ? "Active" : "Disabled")
					.withStyle(signalingCurrentlyEnabled ? ChatFormatting.RED : ChatFormatting.GREEN))
				.append(this.requiresRestartComponent())))
			.create(
				Component.literal("Signaling"),
				(_, value) -> {
					config.signalingState().set(value);
				}
			)
		);
	}
	
	private void addUserAPIInteractionOptions()
	{
		final AuthBackClientConfig.UserAPIConfig config = this.abClient.config().userAPIConfig();
		
		this.addCategory(Component.literal("UserAPI"));
		
		final List<CycleButton<Boolean>> detailBtns = Stream.of(
				new BooleanConfigData(
					config.blockFetchProperties(),
					"Prevent fetching player properties",
					"""
						No user properties will be fetched and the defaults will be used.
						
						NOTE: Even when this is enabled the game works like normal \
						and you can still play on servers"""
				),
				new BooleanConfigData(
					config.blockFetchBlocklist(),
					"Prevent fetching blocked players",
					"Prevents fetching the list of players that have been blocked by you"
				),
				new BooleanConfigData(
					config.blockTelemetry(),
					"Prevent sending telemetry"
				),
				new BooleanConfigData(
					config.blockReportAbuse(),
					"Disable abuse reporting"
				))
			.map(BooleanConfigData::createButton)
			.toList();
		
		final CycleButton<Boolean> dummyModeBtn = new BooleanConfigData(
			config.dummyMode(),
			"Dummy/offline mode",
			() -> Component.empty()
				.append("""
					Replaces the default implementation with the one used for offline mode:
					* User properties won't be fetched / defaults will be used
					* Player blocklist will not work
					* No telemetry will be available
					* Profile/Chat-signing keys will not be fetched
					* Abuse reporting is unavailable""")
				.append(this.requiresRestartComponent()))
			.createButton(dummyMode -> detailBtns.forEach(btn -> btn.active = !dummyMode));
		
		Stream.concat(Stream.of(dummyModeBtn), detailBtns.stream())
			.forEach(this::addBigEntry);
	}
	
	private void addAdvancedOptions()
	{
		final AuthBackClientConfig config = this.abClient.config();
		
		this.addCategory(Component.literal("Advanced"));
		Stream.of(
				new BooleanConfigData(
					config.preventLegacyServerPing(),
					"Prevent legacy server ping",
					"""
						Disables sending a legacy ping (for servers running 1.6.4 or lower) in the server list \
						if the normal ping fails or times out"""
				),
				new BooleanConfigData(
					config.disableLANServerDetection(),
					"Disable LAN server detection",
					"""
						Disables searching for LAN servers when opening the Multiplayer/Server selection screen"""
				),
				new BooleanConfigData(
					config.immediatelyShowScreens(),
					"Immediately show screens",
					"""
						Removes fade-in animations from some screens.
						For example the title screen will be available 2s sooner"""
				),
				new BooleanConfigData(
					config.compactTitleScreen(),
					"Compact title screen",
					"Repositions or hides redundant elements like friends list, language or narrator."
				),
				new BooleanConfigData(
					config.blockNarratorLoad(),
					"Block loading narrator",
					"""
						No longer loads the narrator on startup.
						Might be useful on systems that don't have the required native libraries."""
				)
			)
			.map(BooleanConfigData::createButton)
			.forEach(this::addBigEntry);
		
		this.addLockDownButton();
	}
	
	private void addLockDownButton()
	{
		this.list.addEntry(new BigEntry(
			this.list, Button.builder(
				Component.literal("")
					.append(Component.literal("\uD83D\uDD12").withStyle(ChatFormatting.GOLD))
					.append(" Lock down ")
					.append(Component.literal("\uD83D\uDD12").withStyle(ChatFormatting.GOLD)),
				_ -> this.minecraft.setScreenAndShow(
					new ConfirmScreen(
						confirmed -> {
							if(!confirmed)
							{
								this.minecraft.setScreenAndShow(this);
								return;
							}
							this.lockDown();
						},
						Component.literal("Lock down")
							.withStyle(ChatFormatting.BOLD),
						Component.literal("""
								Enabling this changes the client's setting to forcibly \
								minimize network communication and improve privacy at all cost.
								""")
							.append("\n")
							.append(Component.literal(
									"""
										Please note that you might no longer be able to join servers \
										that have 'enforce-secure-profile' enabled (default).
										""")
								.withStyle(ChatFormatting.GOLD))
							.append("\n")
							.append(Component.literal(
									"""
										If you want to undo this you have to manually revert/reset the settings!
										""")
								.withStyle(ChatFormatting.RED)
							)
							.append("\n")
							.append("Proceed?")
					)
				))
			.build()
		));
	}
	
	private void lockDown()
	{
		OnlineOptionsScreen.applyFriendSettings(
			this.minecraft, false, false, _ -> { /* Nothing */ });
		
		this.abClient.config().lockDown();
		
		this.lockDownBuiltInOptions();
		
		// Rebuild current screen
		this.minecraft.setScreenAndShow(new ConfigScreen(
			// Rebuild online options screen if required
			this.lastScreen instanceof final OnlineOptionsScreen onlineOptionsScreen
				? new OnlineOptionsScreen(onlineOptionsScreen.lastScreen, this.options)
				: this.lastScreen,
			this.options));
	}
	
	private void lockDownBuiltInOptions()
	{
		final Options options = this.minecraft.options;
		
		options.realmsNotifications().set(false);
		options.allowServerListing().set(false);
		options.sharePresence().set(PresenceSharing.NONE);
		
		options.hideMatchedNames().set(false);
		options.onlyShowSecureChat().set(false);
		
		options.telemetryOptInExtra().set(false);
		
		// Marker for lock down mode
		options.darkMojangStudiosBackground().set(true);
		
		options.save();
	}
	
	private void addCategory(final Component category)
	{
		this.list.addEntry(new CategoryEntry(this.list, category));
	}

	private void showToast(final Component component, final long displayTime)
	{
		this.minecraft.gui.toastManager().addToast(new SystemToast(
			new SystemToast.SystemToastId(displayTime),
			component,
			null
		));
	}
	
	private void addBigEntry(final AbstractWidget widget)
	{
		this.list.addEntry(new BigEntry(this.list, widget));
	}
	
	private Component requiresRestartComponent()
	{
		return Component.literal("\nRequires restart to take effect")
			.withStyle(ChatFormatting.ITALIC);
	}
	
	static class BigEntry extends OptionsList.Entry
	{
		protected final OptionsList list;
		protected final AbstractWidget widget;
		
		BigEntry(
			final OptionsList list,
			final AbstractWidget widget)
		{
			super(List.of(), null);
			this.list = list;
			this.widget = widget;
		}
		
		@SuppressWarnings("checkstyle:MagicNumber")
		@Override
		public void extractContent(final GuiGraphicsExtractor graphics, final boolean hovered)
		{
			this.widget.setWidth(this.list.getRowWidth());
			this.widget.setPosition(
				this.list.screen.width / 2 - 155,
				this.getContentY());
			this.widget.extractRenderState(graphics);
		}
		
		@Override
		public List<? extends GuiEventListener> children()
		{
			return List.of(this.widget);
		}
		
		@Override
		public List<? extends NarratableEntry> narratables()
		{
			return List.of(this.widget);
		}
	}
	
	
	// See also KeyBindsList#CategoryEntry
	static class CategoryEntry extends BigEntry
	{
		CategoryEntry(final OptionsList list, final Component category)
		{
			super(list, new StringWidget(category, Minecraft.getInstance().font));
		}
		
		@Override
		public void extractContent(final GuiGraphicsExtractor graphics, final boolean hovered)
		{
			this.widget.setPosition(
				this.list.getWidth() / 2 - this.widget.getWidth() / 2,
				this.getContentBottom() - 12);
			this.widget.extractRenderState(graphics);
		}
	}
	
	
	record BooleanConfigData(
		ConfigValueContainer<Boolean> container,
		String name,
		Supplier<Component> tooltipSupplier)
	{
		BooleanConfigData(final ConfigValueContainer<Boolean> container, final String name)
		{
			this(container, name, (Supplier<Component>)null);
		}
		
		BooleanConfigData(final ConfigValueContainer<Boolean> container, final String name, final String tooltip)
		{
			this(container, name, () -> Component.literal(tooltip));
		}
		
		CycleButton<Boolean> createButton()
		{
			return this.createButton(null);
		}
		
		CycleButton<Boolean> createButton(final Consumer<Boolean> onChanged)
		{
			final Boolean val = this.container.value();
			if(onChanged != null)
			{
				onChanged.accept(val);
			}
			
			final CycleButton.Builder<Boolean> builder = CycleButton.onOffBuilder(val);
			if(this.tooltipSupplier != null)
			{
				builder.withTooltip(ignored -> Tooltip.create(this.tooltipSupplier.get()));
			}
			return builder.create(
				Component.literal(this.name),
				(_, value) ->
				{
					this.container.set(value);
					if(onChanged != null)
					{
						onChanged.accept(value);
					}
				});
		}
	}
}

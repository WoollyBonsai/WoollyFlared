package com.woollybonsai.woollyflared.mixin;

import com.woollybonsai.woollyflared.WoollyFlaredClient;
import com.woollybonsai.woollyflared.core.BrowserLauncher;
import com.woollybonsai.woollyflared.core.CloudflaredBinaryException;
import com.woollybonsai.woollyflared.core.TunnelManager;
import com.woollybonsai.woollyflared.core.TunnelMode;
import com.woollybonsai.woollyflared.gui.BinaryInstallPromptScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.TransferState;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ConnectScreen.class)
public abstract class ConnectScreenMixin extends Screen {
	@Shadow
	volatile boolean aborted;
	@Shadow
	@Final
	private Screen parent;
	@Shadow
	@Final
	private Component connectFailedTitle;

	@Shadow
	protected abstract void updateStatus(Component status);

	@Shadow
	protected abstract void connect(
		Minecraft minecraft,
		ServerAddress hostAndPort,
		ServerData server,
		@Nullable TransferState transferState
	);

	@Unique
	private volatile boolean woollyflared$tunnelReady = false;
	@Unique
	private volatile @Nullable String woollyflared$activeAuthUrl = null;
	@Unique
	private @Nullable Button woollyflared$authButton = null;

	protected ConnectScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void woollyflared$addAuthButton(CallbackInfo ci) {
		this.woollyflared$authButton = this.addRenderableWidget(
			Button.builder(Component.translatable("woollyflared.connect.open_auth"), btn -> {
					String url = this.woollyflared$activeAuthUrl;
					if (url != null) {
						BrowserLauncher.openUrl(url);
					}
				})
				.bounds(this.width / 2 - 100, this.height / 4 + 94 + 12, 200, 20)
				.build()
		);
		this.woollyflared$authButton.visible = this.woollyflared$activeAuthUrl != null;
	}

	@Inject(method = "connect", at = @At("HEAD"), cancellable = true)
	private void woollyflared$establishTunnelBeforeConnect(
		Minecraft minecraft,
		ServerAddress hostAndPort,
		ServerData server,
		@Nullable TransferState transferState,
		CallbackInfo ci
	) {
		if (this.woollyflared$tunnelReady) {
			return;
		}

		TunnelMode mode = WoollyFlaredClient.consumeEffectiveModeForConnect(server);
		if (mode != TunnelMode.CLOUDFLARED) {
			return;
		}

		this.woollyflared$tunnelReady = true;
		ci.cancel();

		updateStatus(Component.translatable("woollyflared.connect.starting"));

		Thread connector = new Thread(() -> {
			try {
				TunnelManager manager = WoollyFlaredClient.tunnelManager();
				TunnelManager.TunnelEndpoint endpoint = manager.ensureTunnel(
					server.ip,
					statusMsg -> minecraft.execute(() -> {
						if (!this.aborted) {
							updateStatus(Component.literal(statusMsg));
						}
					})
				);

				if (this.aborted) {
					return;
				}

				TunnelManager.TunnelSession session = manager.getSessionIfActive(server.ip);
				if (session != null) {
					session.setAuthUrlListener(authUrl -> minecraft.execute(() -> {
						if (!this.aborted) {
							this.woollyflared$activeAuthUrl = authUrl;
							updateStatus(Component.translatable("woollyflared.connect.auth_required"));
							if (this.woollyflared$authButton != null) {
								this.woollyflared$authButton.visible = true;
							}
						}
					}));
				}

				manager.setActiveInGameHostname(server.ip);
				ServerAddress localEndpoint = new ServerAddress(endpoint.host(), endpoint.port());

				minecraft.execute(() -> {
					if (!this.aborted) {
						updateStatus(Component.translatable("connect.connecting"));
						this.connect(minecraft, localEndpoint, server, transferState);
					}
				});
			} catch (CloudflaredBinaryException binaryError) {
				if (this.aborted) {
					return;
				}
				WoollyFlaredClient.LOGGER.error("cloudflared binary missing or download failed", binaryError);
				minecraft.execute(() -> minecraft.gui.setScreen(
					new BinaryInstallPromptScreen(
						this.parent,
						binaryError,
						() -> ConnectScreen.startConnecting(this.parent, minecraft, hostAndPort, server, false, transferState)
					)
				));
			} catch (Exception e) {
				if (this.aborted) {
					return;
				}
				WoollyFlaredClient.LOGGER.error("Cloudflared tunnel failed for {}", server.ip, e);
				String msg = e.getMessage() == null ? "Unknown tunnel error" : e.getMessage();
				minecraft.execute(() -> minecraft.gui.setScreen(
					new DisconnectedScreen(
						this.parent,
						this.connectFailedTitle,
						Component.translatable("disconnect.genericReason", msg)
					)
				));
			}
		}, "WoollyFlared-Connector");
		connector.setDaemon(true);
		connector.start();
	}
}

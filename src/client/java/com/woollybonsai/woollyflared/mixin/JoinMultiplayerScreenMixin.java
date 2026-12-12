package com.woollybonsai.woollyflared.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.woollybonsai.woollyflared.TunnelServerDataAccess;
import com.woollybonsai.woollyflared.WoollyFlaredClient;
import com.woollybonsai.woollyflared.core.TunnelMode;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(JoinMultiplayerScreen.class)
public abstract class JoinMultiplayerScreenMixin {
	@Shadow
	private ServerList servers;
	@Shadow
	private ServerData editingServer;

	@Inject(method = "init", at = @At("TAIL"))
	private void woollyflared$prewarmCloudflaredServers(CallbackInfo ci) {
		if (this.servers == null || WoollyFlaredClient.tunnelManager() == null) {
			return;
		}
		for (int i = 0; i < this.servers.size(); i++) {
			ServerData data = this.servers.get(i);
			if (WoollyFlaredClient.getTunnelMode(data) == TunnelMode.CLOUDFLARED) {
				WoollyFlaredClient.tunnelManager().prewarmAsync(data.ip);
			}
		}
	}

	@Inject(
		method = "editServerCallback",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ServerList;save()V")
	)
	private void woollyflared$saveEditedTunnelMode(
		boolean result,
		CallbackInfo ci,
		@Local ServerSelectionList.OnlineServerEntry onlineServerEntry
	) {
		ServerData current = onlineServerEntry.getServerData();
		if (this.editingServer instanceof TunnelServerDataAccess edited) {
			WoollyFlaredClient.setTunnelMode(current, edited.woollyflared$getTunnelMode());
		}
	}

	@Inject(
		method = "addServerCallback",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ServerList;save()V")
	)
	private void woollyflared$syncAddedTunnelMode(boolean result, CallbackInfo ci) {
		if (this.editingServer instanceof TunnelServerDataAccess edited) {
			WoollyFlaredClient.setTunnelMode(this.editingServer, edited.woollyflared$getTunnelMode());
		}
	}
}

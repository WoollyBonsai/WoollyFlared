package com.woollybonsai.woollyflared.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.woollybonsai.woollyflared.WoollyFlaredClient;
import com.woollybonsai.woollyflared.core.TunnelManager;
import com.woollybonsai.woollyflared.core.TunnelMode;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.client.multiplayer.resolver.ResolvedServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Optional;

@Mixin(ServerStatusPinger.class)
public abstract class ServerStatusPingerMixin {
	@WrapOperation(
		method = "pingServer",
		at = @At(
			value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/resolver/ServerNameResolver;resolveAddress(Lnet/minecraft/client/multiplayer/resolver/ServerAddress;)Ljava/util/Optional;"
		)
	)
	private Optional<ResolvedServerAddress> woollyflared$pingThroughTunnel(
		ServerNameResolver resolver,
		ServerAddress rawAddress,
		Operation<Optional<ResolvedServerAddress>> original,
		@Local(argsOnly = true) ServerData data
	) {
		if (WoollyFlaredClient.getTunnelMode(data) != TunnelMode.CLOUDFLARED) {
			return original.call(resolver, rawAddress);
		}

		try {
			TunnelManager.TunnelEndpoint endpoint = WoollyFlaredClient.tunnelManager().ensureTunnel(data.ip, null);
			// Attach original hostname to 127.0.0.1 bytes with zero DNS lookup
			InetAddress loopbackWithHost = InetAddress.getByAddress(
				rawAddress.getHost(),
				new byte[]{127, 0, 0, 1}
			);
			return Optional.of(ResolvedServerAddress.from(new InetSocketAddress(loopbackWithHost, endpoint.port())));
		} catch (Exception e) {
			WoollyFlaredClient.LOGGER.warn("Failed to ping {} via Cloudflared tunnel: {}", data.ip, e.getMessage());
			return Optional.empty();
		}
	}
}

package com.woollybonsai.woollyflared;

import com.woollybonsai.woollyflared.core.CloudflaredBinaryManager;
import com.woollybonsai.woollyflared.core.CommandLineParser;
import com.woollybonsai.woollyflared.core.TunnelManager;
import com.woollybonsai.woollyflared.core.TunnelMode;
import com.woollybonsai.woollyflared.core.WoollyFlaredConfig;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ServerData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class WoollyFlaredClient implements ClientModInitializer {
	public static final String MOD_ID = "woollyflared";
	public static final Logger LOGGER = LoggerFactory.getLogger("WoollyFlared");

	private static WoollyFlaredConfig config;
	private static TunnelManager tunnelManager;
	private static final Map<String, TunnelMode> directConnectOverrides = new ConcurrentHashMap<>();

	@Override
	public void onInitializeClient() {
		Path gameDir = FabricLoader.getInstance().getGameDir();
		Path configDir = FabricLoader.getInstance().getConfigDir();

		config = WoollyFlaredConfig.load(configDir);
		CloudflaredBinaryManager binaryManager = new CloudflaredBinaryManager(gameDir);
		tunnelManager = new TunnelManager(config, binaryManager);

		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			LOGGER.info("Shutting down active WoollyFlared tunnels...");
			tunnelManager.shutdownAll();
		});

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
			tunnelManager.setActiveInGameHostname(null)
		);

		LOGGER.info(
			"WoollyFlared initialized for {} ({})",
			binaryManager.platform().os(),
			binaryManager.platform().arch()
		);
	}

	public static WoollyFlaredConfig config() {
		return config;
	}

	public static TunnelManager tunnelManager() {
		return tunnelManager;
	}

	public static TunnelMode getTunnelMode(ServerData data) {
		if (data instanceof TunnelServerDataAccess access) {
			TunnelMode mode = access.woollyflared$getTunnelMode();
			if (mode != null && mode != TunnelMode.NONE) {
				return mode;
			}
		}
		return config != null ? config.getServerTunnelMode(data.ip) : TunnelMode.NONE;
	}

	public static void setTunnelMode(ServerData data, TunnelMode mode) {
		if (data instanceof TunnelServerDataAccess access) {
			access.woollyflared$setTunnelMode(mode);
		}
		if (config != null && data.ip != null && !data.ip.isBlank()) {
			config.setServerTunnelMode(data.ip, mode);
		}
	}

	public static void setDirectConnectOverride(String rawIp, TunnelMode mode) {
		String key = CommandLineParser.extractHostname(rawIp).toLowerCase();
		if (!key.isEmpty()) {
			directConnectOverrides.put(key, mode == null ? TunnelMode.NONE : mode);
		}
	}

	public static TunnelMode consumeEffectiveModeForConnect(ServerData data) {
		String key = CommandLineParser.extractHostname(data.ip).toLowerCase();
		if (!key.isEmpty()) {
			TunnelMode override = directConnectOverrides.remove(key);
			if (override != null) {
				return override;
			}
		}
		return getTunnelMode(data);
	}
}

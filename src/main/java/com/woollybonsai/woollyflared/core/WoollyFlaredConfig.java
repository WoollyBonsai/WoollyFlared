package com.woollybonsai.woollyflared.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Persistent configuration for WoollyFlared stored at config/woollyflared.json.
 */
public final class WoollyFlaredConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("WoollyFlared");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public String customBinaryPath = "";
	public String launchCommandTemplate = CommandLineParser.DEFAULT_COMMAND_TEMPLATE;
	public String extraArgs = "";
	public boolean autoDownloadBinary = true;
	public boolean openBrowserOnAuth = true;
	public boolean keepTunnelAlive = true;
	public boolean prewarmOnMultiplayerScreen = true;
	public int idleTimeoutSeconds = 300;
	public int readyTimeoutSeconds = 15;
	public Map<String, String> serverTunnels = new LinkedHashMap<>();

	private transient Path configPath;

	public WoollyFlaredConfig() {
	}

	public static WoollyFlaredConfig load(Path configDir) {
		Path file = configDir.resolve("woollyflared.json");
		WoollyFlaredConfig config = new WoollyFlaredConfig();
		if (Files.exists(file)) {
			try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				WoollyFlaredConfig loaded = GSON.fromJson(reader, WoollyFlaredConfig.class);
				if (loaded != null) {
					config = loaded;
				}
			} catch (Exception e) {
				LOGGER.warn("Failed to read WoollyFlared config at {}, using defaults", file, e);
			}
		}
		config.configPath = file;
		config.sanitize();
		config.save();
		return config;
	}

	public void sanitize() {
		if (this.customBinaryPath == null) {
			this.customBinaryPath = "";
		}
		if (this.launchCommandTemplate == null || this.launchCommandTemplate.isBlank()) {
			this.launchCommandTemplate = CommandLineParser.DEFAULT_COMMAND_TEMPLATE;
		}
		if (this.extraArgs == null) {
			this.extraArgs = "";
		}
		if (this.idleTimeoutSeconds < 0) {
			this.idleTimeoutSeconds = 0;
		}
		if (this.readyTimeoutSeconds < 3) {
			this.readyTimeoutSeconds = 3;
		} else if (this.readyTimeoutSeconds > 60) {
			this.readyTimeoutSeconds = 60;
		}
		if (this.serverTunnels == null) {
			this.serverTunnels = new LinkedHashMap<>();
		}
	}

	public void save() {
		if (this.configPath == null) {
			return;
		}
		try {
			Files.createDirectories(this.configPath.getParent());
			try (Writer writer = Files.newBufferedWriter(this.configPath, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			LOGGER.error("Failed to save WoollyFlared config to {}", this.configPath, e);
		}
	}

	public TunnelMode getServerTunnelMode(String rawAddress) {
		String key = CommandLineParser.extractHostname(rawAddress).toLowerCase();
		if (key.isEmpty()) {
			return TunnelMode.NONE;
		}
		return TunnelMode.fromId(this.serverTunnels.get(key));
	}

	public void setServerTunnelMode(String rawAddress, TunnelMode mode) {
		String key = CommandLineParser.extractHostname(rawAddress).toLowerCase();
		if (key.isEmpty()) {
			return;
		}
		if (mode == null || mode == TunnelMode.NONE) {
			this.serverTunnels.remove(key);
		} else {
			this.serverTunnels.put(key, mode.id());
		}
		save();
	}
}

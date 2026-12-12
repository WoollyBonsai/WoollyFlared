package com.woollybonsai.woollyflared.core;

/**
 * Supported tunnel transport modes for connecting to a Minecraft server.
 */
public enum TunnelMode {
	NONE("none", "None"),
	CLOUDFLARED("cloudflared", "Cloudflared");

	private final String id;
	private final String displayName;

	TunnelMode(String id, String displayName) {
		this.id = id;
		this.displayName = displayName;
	}

	public String id() {
		return this.id;
	}

	public String displayName() {
		return this.displayName;
	}

	public String translationKey() {
		return "woollyflared.tunnel_mode." + this.id;
	}

	public static TunnelMode fromId(String id) {
		if (id == null || id.isBlank()) {
			return NONE;
		}
		for (TunnelMode mode : values()) {
			if (mode.id.equalsIgnoreCase(id.trim())) {
				return mode;
			}
		}
		return NONE;
	}
}

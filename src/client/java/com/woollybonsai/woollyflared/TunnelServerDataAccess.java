package com.woollybonsai.woollyflared;

import com.woollybonsai.woollyflared.core.TunnelMode;

/**
 * Duck interface applied to ServerData via mixin to persist per-server tunnel mode.
 */
public interface TunnelServerDataAccess {
	TunnelMode woollyflared$getTunnelMode();

	void woollyflared$setTunnelMode(TunnelMode mode);
}

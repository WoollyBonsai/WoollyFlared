package com.woollybonsai.woollyflared.mixin;

import com.woollybonsai.woollyflared.TunnelServerDataAccess;
import com.woollybonsai.woollyflared.WoollyFlaredClient;
import com.woollybonsai.woollyflared.core.TunnelMode;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerData.class)
public abstract class ServerDataMixin implements TunnelServerDataAccess {
	@Unique
	private static final String NBT_TUNNEL_KEY = "woollyflaredTunnel";

	@Unique
	private TunnelMode woollyflared$tunnelMode = TunnelMode.NONE;

	@Override
	public TunnelMode woollyflared$getTunnelMode() {
		return this.woollyflared$tunnelMode;
	}

	@Override
	public void woollyflared$setTunnelMode(TunnelMode mode) {
		this.woollyflared$tunnelMode = mode == null ? TunnelMode.NONE : mode;
	}

	@Inject(method = "write", at = @At("RETURN"))
	private void woollyflared$writeTunnelTag(CallbackInfoReturnable<CompoundTag> cir) {
		if (this.woollyflared$tunnelMode != TunnelMode.NONE) {
			cir.getReturnValue().putString(NBT_TUNNEL_KEY, this.woollyflared$tunnelMode.id());
		}
	}

	@Inject(method = "read", at = @At("RETURN"))
	private static void woollyflared$readTunnelTag(CompoundTag tag, CallbackInfoReturnable<ServerData> cir) {
		ServerData data = cir.getReturnValue();
		TunnelMode mode = TunnelMode.fromId(tag.getStringOr(NBT_TUNNEL_KEY, "none"));
		if (mode == TunnelMode.NONE && WoollyFlaredClient.config() != null) {
			mode = WoollyFlaredClient.config().getServerTunnelMode(data.ip);
		}
		if (data instanceof TunnelServerDataAccess access) {
			access.woollyflared$setTunnelMode(mode);
		}
	}

	@Inject(method = "copyFrom", at = @At("TAIL"))
	private void woollyflared$copyFrom(ServerData other, CallbackInfo ci) {
		if (other instanceof TunnelServerDataAccess access) {
			this.woollyflared$setTunnelMode(access.woollyflared$getTunnelMode());
		}
	}

	@Inject(method = "copyNameIconFrom", at = @At("TAIL"))
	private void woollyflared$copyNameIconFrom(ServerData other, CallbackInfo ci) {
		if (other instanceof TunnelServerDataAccess access) {
			this.woollyflared$setTunnelMode(access.woollyflared$getTunnelMode());
		}
	}
}

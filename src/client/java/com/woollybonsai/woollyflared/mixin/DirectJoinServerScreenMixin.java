package com.woollybonsai.woollyflared.mixin;

import com.woollybonsai.woollyflared.TunnelServerDataAccess;
import com.woollybonsai.woollyflared.WoollyFlaredClient;
import com.woollybonsai.woollyflared.core.CommandLineParser;
import com.woollybonsai.woollyflared.core.TunnelMode;
import com.woollybonsai.woollyflared.gui.TunnelDropdownWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.DirectJoinServerScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DirectJoinServerScreen.class)
public abstract class DirectJoinServerScreenMixin extends Screen {
	@Shadow
	private Button selectButton;
	@Shadow
	@Final
	private ServerData serverData;
	@Shadow
	private EditBox ipEdit;

	@Shadow
	protected abstract void updateSelectButtonStatus();

	@Unique
	private TunnelDropdownWidget woollyflared$dropdown;

	protected DirectJoinServerScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void woollyflared$addTunnelDropdown(CallbackInfo ci) {
		// Defaults to NONE when opened; preserve selection if resized
		TunnelMode initialMode = this.woollyflared$dropdown != null
			? this.woollyflared$dropdown.getSelected()
			: TunnelMode.NONE;

		int dropdownWidth = 122;
		int x = this.width - dropdownWidth - 8;
		int y = 6;

		this.woollyflared$dropdown = new TunnelDropdownWidget(x, y, dropdownWidth, 20, initialMode, mode -> {
			if (this.serverData instanceof TunnelServerDataAccess access) {
				access.woollyflared$setTunnelMode(mode);
			}
			this.updateSelectButtonStatus();
		});
		this.addRenderableWidget(this.woollyflared$dropdown);
		this.updateSelectButtonStatus();
	}

	@Inject(method = "updateSelectButtonStatus", at = @At("TAIL"))
	private void woollyflared$allowTunnelHostnames(CallbackInfo ci) {
		if (this.woollyflared$dropdown != null
			&& this.woollyflared$dropdown.getSelected() == TunnelMode.CLOUDFLARED
			&& this.ipEdit != null
			&& !CommandLineParser.extractHostname(this.ipEdit.getValue()).isEmpty()) {
			this.selectButton.active = true;
		}
	}

	@Inject(method = "onSelect", at = @At("HEAD"))
	private void woollyflared$applyTunnelForDirectJoin(CallbackInfo ci) {
		if (this.woollyflared$dropdown != null) {
			TunnelMode selected = this.woollyflared$dropdown.getSelected();
			if (selected == TunnelMode.CLOUDFLARED && this.ipEdit != null) {
				String raw = this.ipEdit.getValue().trim();
				if (raw.contains("://")) {
					this.ipEdit.setValue(CommandLineParser.extractHostname(raw));
				}
			}
			if (this.serverData instanceof TunnelServerDataAccess access) {
				access.woollyflared$setTunnelMode(selected);
			}
			WoollyFlaredClient.setDirectConnectOverride(this.ipEdit.getValue(), selected);
		}
	}
}

package com.woollybonsai.woollyflared.mixin;

import com.woollybonsai.woollyflared.TunnelServerDataAccess;
import com.woollybonsai.woollyflared.WoollyFlaredClient;
import com.woollybonsai.woollyflared.core.CommandLineParser;
import com.woollybonsai.woollyflared.core.TunnelMode;
import com.woollybonsai.woollyflared.gui.TunnelDropdownWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ManageServerScreen;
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

@Mixin(ManageServerScreen.class)
public abstract class ManageServerScreenMixin extends Screen {
	@Shadow
	private Button addButton;
	@Shadow
	@Final
	private ServerData serverData;
	@Shadow
	private EditBox ipEdit;

	@Shadow
	protected abstract void updateAddButtonStatus();

	@Unique
	private TunnelDropdownWidget woollyflared$dropdown;

	protected ManageServerScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void woollyflared$addTunnelDropdown(CallbackInfo ci) {
		TunnelMode initialMode = this.serverData instanceof TunnelServerDataAccess access
			? access.woollyflared$getTunnelMode()
			: WoollyFlaredClient.getTunnelMode(this.serverData);

		int dropdownWidth = 122;
		int x = this.width - dropdownWidth - 8;
		int y = 6;

		this.woollyflared$dropdown = new TunnelDropdownWidget(x, y, dropdownWidth, 20, initialMode, mode -> {
			if (this.serverData instanceof TunnelServerDataAccess access) {
				access.woollyflared$setTunnelMode(mode);
			}
			this.updateAddButtonStatus();
		});
		this.addRenderableWidget(this.woollyflared$dropdown);
		this.updateAddButtonStatus();
	}

	@Inject(method = "updateAddButtonStatus", at = @At("TAIL"))
	private void woollyflared$allowTunnelHostnames(CallbackInfo ci) {
		if (this.woollyflared$dropdown != null
			&& this.woollyflared$dropdown.getSelected() == TunnelMode.CLOUDFLARED
			&& this.ipEdit != null
			&& !CommandLineParser.extractHostname(this.ipEdit.getValue()).isEmpty()) {
			this.addButton.active = true;
		}
	}

	@Inject(method = "onAdd", at = @At("HEAD"))
	private void woollyflared$syncServerTunnelOnAdd(CallbackInfo ci) {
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
		}
	}
}

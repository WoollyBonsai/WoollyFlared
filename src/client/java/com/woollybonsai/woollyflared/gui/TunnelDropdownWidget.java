package com.woollybonsai.woollyflared.gui;

import com.woollybonsai.woollyflared.core.TunnelMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/**
 * Compact top-right corner dropdown widget for selecting the server tunnel mode (None / Cloudflared).
 */
public class TunnelDropdownWidget extends AbstractButton {
	private static final int ITEM_HEIGHT = 18;
	private static final int MENU_GAP = 2;
	private static final int CLOUDFLARE_ORANGE = 0xFFF48120;
	private static final int MENU_BG = 0xEE141820;
	private static final int MENU_HOVER_BG = 0xFF283244;
	private static final int MENU_BORDER = 0xFF6B7280;

	private final Consumer<TunnelMode> onChanged;
	private TunnelMode selected;
	private boolean expanded;

	public TunnelDropdownWidget(int x, int y, int width, int height, TunnelMode initialMode, Consumer<TunnelMode> onChanged) {
		super(x, y, width, height, Component.empty());
		this.selected = initialMode == null ? TunnelMode.NONE : initialMode;
		this.onChanged = onChanged;
		updateHeaderMessage();
		setTooltip(Tooltip.create(Component.literal("Select how Minecraft connects to this server address")));
	}

	public TunnelMode getSelected() {
		return this.selected;
	}

	public void setSelected(TunnelMode mode) {
		this.selected = mode == null ? TunnelMode.NONE : mode;
		updateHeaderMessage();
	}

	public boolean isExpanded() {
		return this.expanded;
	}

	public void closeMenu() {
		this.expanded = false;
		updateHeaderMessage();
	}

	private void updateHeaderMessage() {
		String arrow = this.expanded ? " ▲" : " ▼";
		setMessage(Component.literal("Tunnel: " + this.selected.displayName() + arrow));
	}

	@Override
	public void onPress(InputWithModifiers input) {
		this.expanded = !this.expanded;
		updateHeaderMessage();
	}

	@Override
	public boolean isMouseOver(double mouseX, double mouseY) {
		if (!this.isActive()) {
			return false;
		}
		if (mouseX >= this.getX() && mouseX < this.getRight() && mouseY >= this.getY() && mouseY < this.getBottom()) {
			return true;
		}
		if (this.expanded) {
			int menuTop = this.getBottom() + MENU_GAP;
			int menuBottom = menuTop + TunnelMode.values().length * ITEM_HEIGHT;
			return mouseX >= this.getX() && mouseX < this.getRight() && mouseY >= menuTop && mouseY < menuBottom;
		}
		return false;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (!this.isActive() || !this.isValidClickButton(event.buttonInfo())) {
			return false;
		}

		double mx = event.x();
		double my = event.y();

		if (this.expanded) {
			TunnelMode[] modes = TunnelMode.values();
			int menuTop = this.getBottom() + MENU_GAP;
			if (mx >= this.getX() && mx < this.getRight() && my >= menuTop) {
				int idx = (int) ((my - menuTop) / ITEM_HEIGHT);
				if (idx >= 0 && idx < modes.length) {
					this.playDownSound(Minecraft.getInstance().getSoundManager());
					selectMode(modes[idx]);
					return true;
				}
			}
		}

		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.expanded && event.isEscape()) {
			closeMenu();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void setFocused(boolean focused) {
		super.setFocused(focused);
		if (!focused && this.expanded) {
			closeMenu();
		}
	}

	private void selectMode(TunnelMode mode) {
		this.selected = mode;
		this.expanded = false;
		updateHeaderMessage();
		if (this.onChanged != null) {
			this.onChanged.accept(mode);
		}
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		this.extractDefaultSprite(graphics);
		this.extractDefaultLabel(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));

		// Subtle orange indicator dot on left edge when Cloudflared tunnel is active
		if (this.selected == TunnelMode.CLOUDFLARED) {
			int dotX = this.getX() + 5;
			int dotY = this.getY() + (this.getHeight() - 4) / 2;
			graphics.fill(dotX, dotY, dotX + 4, dotY + 4, CLOUDFLARE_ORANGE);
		}

		if (this.expanded) {
			renderDropdownList(graphics, mouseX, mouseY);
		}
	}

	private void renderDropdownList(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		Font font = Minecraft.getInstance().font;
		TunnelMode[] modes = TunnelMode.values();
		int x = this.getX();
		int menuTop = this.getBottom() + MENU_GAP;
		int menuHeight = modes.length * ITEM_HEIGHT;

		graphics.fill(x, menuTop, x + this.getWidth(), menuTop + menuHeight, MENU_BG);
		graphics.outline(x, menuTop, this.getWidth(), menuHeight, MENU_BORDER);

		for (int i = 0; i < modes.length; i++) {
			TunnelMode mode = modes[i];
			int itemTop = menuTop + i * ITEM_HEIGHT;
			boolean hovered = mouseX >= x && mouseX < x + this.getWidth()
				&& mouseY >= itemTop && mouseY < itemTop + ITEM_HEIGHT;

			if (hovered) {
				graphics.fill(x + 1, itemTop + 1, x + this.getWidth() - 1, itemTop + ITEM_HEIGHT - 1, MENU_HOVER_BG);
			}

			boolean isCurrent = mode == this.selected;
			String prefix = isCurrent ? "✓ " : "  ";
			int textColor = mode == TunnelMode.CLOUDFLARED && (isCurrent || hovered)
				? CLOUDFLARE_ORANGE
				: (isCurrent ? 0xFFFFFFFF : 0xFFD0D5DD);

			graphics.text(font, prefix + mode.displayName(), x + 6, itemTop + 5, textColor);
		}
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		this.defaultButtonNarrationText(output);
	}
}

package com.woollybonsai.woollyflared.gui;

import com.woollybonsai.woollyflared.WoollyFlaredClient;
import com.woollybonsai.woollyflared.core.CloudflaredBinaryException;
import com.woollybonsai.woollyflared.core.CloudflaredBinaryManager;
import com.woollybonsai.woollyflared.core.CommandLineParser;
import com.woollybonsai.woollyflared.core.WoollyFlaredConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * In-game Tunnels configuration screen accessible via Options -> Tunnels...
 * Lets users customize cloudflared launch commands, extra CLI flags, binary path, browser auth, and ping/keepalive behavior.
 */
public class TunnelsConfigScreen extends Screen {
	private static final List<Integer> IDLE_TIMEOUT_OPTIONS = List.of(60, 180, 300, 600, 0);
	private static final int HEADER_HEIGHT = 40;
	private static final int FOOTER_HEIGHT = 32;

	private final Screen parent;
	private final WoollyFlaredConfig config;
	private final List<ScrollEntry> scrollWidgets = new ArrayList<>();
	private final List<LabelEntry> scrollLabels = new ArrayList<>();

	private EditBox commandTemplateBox;
	private EditBox extraArgsBox;
	private EditBox binaryPathBox;
	private Button verifyButton;

	private boolean autoDownload;
	private boolean openBrowserOnAuth;
	private boolean keepAlive;
	private boolean prewarm;
	private int idleTimeoutSeconds;

	private String draftTemplate;
	private String draftExtraArgs;
	private String draftBinaryPath;

	private int scrollOffset;
	private int contentHeight;

	private volatile String binaryStatusText = "Checking cloudflared...";
	private volatile int binaryStatusColor = 0xFFAAAAAA;

	private record ScrollEntry(AbstractWidget widget, int baseY) {
	}

	private record LabelEntry(Component text, int x, int baseY) {
	}

	public TunnelsConfigScreen(Screen parent) {
		super(Component.translatable("woollyflared.tunnels.title"));
		this.parent = parent;
		this.config = WoollyFlaredClient.config();

		this.draftTemplate = this.config.launchCommandTemplate;
		this.draftExtraArgs = this.config.extraArgs;
		this.draftBinaryPath = this.config.customBinaryPath;
		this.autoDownload = this.config.autoDownloadBinary;
		this.openBrowserOnAuth = this.config.openBrowserOnAuth;
		this.keepAlive = this.config.keepTunnelAlive;
		this.prewarm = this.config.prewarmOnMultiplayerScreen;
		this.idleTimeoutSeconds = this.config.idleTimeoutSeconds;
	}

	@Override
	protected void init() {
		this.scrollWidgets.clear();
		this.scrollLabels.clear();

		int panelWidth = Math.min(380, this.width - 32);
		int left = (this.width - panelWidth) / 2;
		int y = HEADER_HEIGHT + 4;

		// 1. Launch Command Template + Reset button
		this.scrollLabels.add(new LabelEntry(Component.translatable("woollyflared.tunnels.command_template"), left, y));
		int resetWidth = 52;
		this.commandTemplateBox = new EditBox(
			this.font, left, y + 11, panelWidth - resetWidth - 4, 20,
			Component.translatable("woollyflared.tunnels.command_template")
		);
		this.commandTemplateBox.setMaxLength(512);
		this.commandTemplateBox.setValue(this.draftTemplate);
		this.commandTemplateBox.setResponder(v -> this.draftTemplate = v);
		this.commandTemplateBox.setTooltip(Tooltip.create(
			Component.literal("Placeholders: {binary} {hostname} {url} {host} {port} {extra_args}")
		));
		addScrollWidget(this.commandTemplateBox, y + 11);

		addScrollWidget(
			Button.builder(Component.translatable("woollyflared.tunnels.reset_command"), btn -> {
					this.draftTemplate = CommandLineParser.DEFAULT_COMMAND_TEMPLATE;
					this.commandTemplateBox.setValue(this.draftTemplate);
				})
				.bounds(left + panelWidth - resetWidth, y + 11, resetWidth, 20)
				.build(),
			y + 11
		);

		y += 37;

		// 2. Extra Launch Arguments
		this.scrollLabels.add(new LabelEntry(Component.translatable("woollyflared.tunnels.extra_args"), left, y));
		this.extraArgsBox = new EditBox(
			this.font, left, y + 11, panelWidth, 20,
			Component.translatable("woollyflared.tunnels.extra_args")
		);
		this.extraArgsBox.setMaxLength(512);
		this.extraArgsBox.setValue(this.draftExtraArgs);
		this.extraArgsBox.setHint(Component.literal("e.g. --protocol quic --edge-ip-version 4 --header \"Key: Val\""));
		this.extraArgsBox.setResponder(v -> this.draftExtraArgs = v);
		addScrollWidget(this.extraArgsBox, y + 11);

		y += 37;

		// 3. Custom Binary Path
		this.scrollLabels.add(new LabelEntry(Component.translatable("woollyflared.tunnels.binary_path"), left, y));
		this.binaryPathBox = new EditBox(
			this.font, left, y + 11, panelWidth, 20,
			Component.translatable("woollyflared.tunnels.binary_path")
		);
		this.binaryPathBox.setMaxLength(512);
		this.binaryPathBox.setValue(this.draftBinaryPath);
		this.binaryPathBox.setHint(Component.literal("Auto-detect system PATH or managed binary"));
		this.binaryPathBox.setResponder(v -> this.draftBinaryPath = v);
		addScrollWidget(this.binaryPathBox, y + 11);

		y += 37;

		// 4. Toggle Grid (2 columns)
		int colW = (panelWidth - 6) / 2;
		int rightCol = left + colW + 6;

		addScrollWidget(
			CycleButton.onOffBuilder(this.autoDownload)
				.create(left, y, colW, 20, Component.translatable("woollyflared.tunnels.auto_download"),
					(btn, val) -> this.autoDownload = val),
			y
		);
		addScrollWidget(
			CycleButton.onOffBuilder(this.openBrowserOnAuth)
				.create(rightCol, y, colW, 20, Component.translatable("woollyflared.tunnels.open_browser"),
					(btn, val) -> this.openBrowserOnAuth = val),
			y
		);

		y += 24;

		addScrollWidget(
			CycleButton.onOffBuilder(this.keepAlive)
				.create(left, y, colW, 20, Component.translatable("woollyflared.tunnels.keep_alive"),
					(btn, val) -> this.keepAlive = val),
			y
		);
		addScrollWidget(
			CycleButton.onOffBuilder(this.prewarm)
				.create(rightCol, y, colW, 20, Component.translatable("woollyflared.tunnels.prewarm"),
					(btn, val) -> this.prewarm = val),
			y
		);

		y += 24;

		// 5. Idle Timeout + Restart Tunnels
		int initialTimeout = IDLE_TIMEOUT_OPTIONS.contains(this.idleTimeoutSeconds) ? this.idleTimeoutSeconds : 300;
		addScrollWidget(
			CycleButton.builder(
					(Integer secs) -> Component.literal(secs == 0 ? "Never" : (secs >= 60 && secs % 60 == 0 ? (secs / 60) + "m" : secs + "s")),
					initialTimeout
				)
				.withValues(IDLE_TIMEOUT_OPTIONS)
				.create(left, y, colW, 20, Component.translatable("woollyflared.tunnels.idle_timeout"),
					(btn, val) -> this.idleTimeoutSeconds = val),
			y
		);

		addScrollWidget(
			Button.builder(Component.translatable("woollyflared.tunnels.restart_tunnels"), btn -> {
					WoollyFlaredClient.tunnelManager().restartAllTunnels();
					refreshBinaryStatusAsync(false);
				})
				.bounds(rightCol, y, colW, 20)
				.build(),
			y
		);

		y += 24;

		this.verifyButton = Button.builder(
				Component.translatable("woollyflared.tunnels.verify_download"),
				btn -> refreshBinaryStatusAsync(true)
			)
			.bounds(left, y, panelWidth, 20)
			.build();
		addScrollWidget(this.verifyButton, y);

		this.contentHeight = (y + 24) - HEADER_HEIGHT;
		clampAndApplyScroll();

		// Footer Done / Cancel
		int footerY = this.height - 26;
		int footerBtnW = Math.min(150, (panelWidth - 8) / 2);
		this.addRenderableWidget(
			Button.builder(CommonComponents.GUI_DONE, btn -> saveAndClose())
				.bounds(this.width / 2 - footerBtnW - 4, footerY, footerBtnW, 20)
				.build()
		);
		this.addRenderableWidget(
			Button.builder(CommonComponents.GUI_CANCEL, btn -> onClose())
				.bounds(this.width / 2 + 4, footerY, footerBtnW, 20)
				.build()
		);

		refreshBinaryStatusAsync(false);
	}

	private void addScrollWidget(AbstractWidget widget, int baseY) {
		this.scrollWidgets.add(new ScrollEntry(widget, baseY));
		this.addRenderableWidget(widget);
	}

	private int maxScroll() {
		int viewportHeight = Math.max(40, this.height - HEADER_HEIGHT - FOOTER_HEIGHT);
		return Math.max(0, this.contentHeight - viewportHeight);
	}

	private void clampAndApplyScroll() {
		this.scrollOffset = Mth.clamp(this.scrollOffset, 0, maxScroll());
		int viewportBottom = this.height - FOOTER_HEIGHT;
		for (ScrollEntry entry : this.scrollWidgets) {
			int shiftedY = entry.baseY() - this.scrollOffset;
			entry.widget().setY(shiftedY);
			entry.widget().visible = shiftedY + entry.widget().getHeight() > HEADER_HEIGHT && shiftedY < viewportBottom;
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (maxScroll() > 0) {
			this.scrollOffset -= (int) (scrollY * 18);
			clampAndApplyScroll();
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private void refreshBinaryStatusAsync(boolean allowDownload) {
		if (this.verifyButton != null) {
			this.verifyButton.active = false;
		}
		this.binaryStatusText = allowDownload ? "Checking / downloading cloudflared..." : "Checking cloudflared...";
		this.binaryStatusColor = 0xFFE0B040;

		String customPath = this.draftBinaryPath;
		CloudflaredBinaryManager bm = WoollyFlaredClient.tunnelManager().binaryManager();

		CompletableFuture.runAsync(() -> {
			try {
				Optional<Path> existing = bm.findExistingBinary(customPath);
				Path resolved;
				if (existing.isPresent()) {
					resolved = existing.get();
				} else if (allowDownload) {
					resolved = bm.downloadLatestBinary(msg -> this.binaryStatusText = msg);
				} else {
					this.binaryStatusText = "Not installed (" + bm.platform().releaseAssetName() + " will auto-download)";
					this.binaryStatusColor = 0xFFE0B040;
					return;
				}
				String ver = bm.probeVersion(resolved);
				this.binaryStatusText = ver + "  [" + resolved + "]";
				this.binaryStatusColor = 0xFF55FF55;
			} catch (CloudflaredBinaryException cbe) {
				this.binaryStatusText = "Error: " + cbe.getMessage();
				this.binaryStatusColor = 0xFFFF6666;
				if (allowDownload && this.minecraft != null) {
					this.minecraft.execute(() -> this.minecraft.gui.setScreen(
						new BinaryInstallPromptScreen(this, cbe, () -> {
							this.minecraft.gui.setScreen(this);
							refreshBinaryStatusAsync(false);
						})
					));
				}
			} catch (Exception e) {
				this.binaryStatusText = "Error: " + e.getMessage();
				this.binaryStatusColor = 0xFFFF6666;
			} finally {
				if (this.minecraft != null) {
					this.minecraft.execute(() -> {
						if (this.verifyButton != null) {
							this.verifyButton.active = true;
						}
					});
				}
			}
		});
	}

	private void saveAndClose() {
		boolean commandChanged = !this.config.launchCommandTemplate.equals(this.draftTemplate)
			|| !this.config.extraArgs.equals(this.draftExtraArgs)
			|| !this.config.customBinaryPath.equals(this.draftBinaryPath);

		this.config.launchCommandTemplate = this.draftTemplate;
		this.config.extraArgs = this.draftExtraArgs;
		this.config.customBinaryPath = this.draftBinaryPath;
		this.config.autoDownloadBinary = this.autoDownload;
		this.config.openBrowserOnAuth = this.openBrowserOnAuth;
		this.config.keepTunnelAlive = this.keepAlive;
		this.config.prewarmOnMultiplayerScreen = this.prewarm;
		this.config.idleTimeoutSeconds = this.idleTimeoutSeconds;
		this.config.sanitize();
		this.config.save();

		if (commandChanged) {
			WoollyFlaredClient.tunnelManager().restartAllTunnels();
		}
		onClose();
	}

	@Override
	public void onClose() {
		if (this.minecraft != null) {
			this.minecraft.gui.setScreen(this.parent);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);

		int panelWidth = Math.min(380, this.width - 32);
		graphics.centeredText(this.font, this.title, this.width / 2, 8, 0xFFFFFFFF);

		CloudflaredBinaryManager bm = WoollyFlaredClient.tunnelManager().binaryManager();
		String summary = String.format(
			"OS: %s (%s)  |  Active Tunnels: %d",
			bm.platform().os(),
			bm.platform().arch(),
			WoollyFlaredClient.tunnelManager().activeTunnelCount()
		);
		graphics.centeredText(this.font, summary, this.width / 2, 19, 0xFFA0A8B8);
		graphics.centeredText(
			this.font,
			this.font.plainSubstrByWidth(this.binaryStatusText, panelWidth),
			this.width / 2,
			29,
			this.binaryStatusColor
		);

		int viewportBottom = this.height - FOOTER_HEIGHT;
		for (LabelEntry label : this.scrollLabels) {
			int shiftedY = label.baseY() - this.scrollOffset;
			if (shiftedY >= HEADER_HEIGHT && shiftedY + 10 <= viewportBottom) {
				graphics.text(this.font, label.text(), label.x(), shiftedY, 0xFFA0A0A0);
			}
		}
	}
}

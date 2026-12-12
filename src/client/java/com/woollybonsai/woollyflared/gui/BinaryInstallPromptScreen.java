package com.woollybonsai.woollyflared.gui;

import com.woollybonsai.woollyflared.WoollyFlaredClient;
import com.woollybonsai.woollyflared.core.BrowserLauncher;
import com.woollybonsai.woollyflared.core.CloudflaredBinaryException;
import com.woollybonsai.woollyflared.core.CloudflaredBinaryManager;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Error-proof fallback prompt shown whenever cloudflared auto-download fails or the binary is missing.
 * Guides the user to download the OS-appropriate binary and paste it into <minecraft>/woollyflared/bin/.
 */
public class BinaryInstallPromptScreen extends Screen {
	private final Screen parent;
	private final CloudflaredBinaryException errorInfo;
	private final Runnable onVerifiedRetry;

	private String feedbackText;
	private int feedbackColor;

	public BinaryInstallPromptScreen(
		Screen parent,
		CloudflaredBinaryException errorInfo,
		Runnable onVerifiedRetry
	) {
		super(Component.literal("cloudflared Binary Required"));
		this.parent = parent;
		this.errorInfo = errorInfo;
		this.onVerifiedRetry = onVerifiedRetry;
		this.feedbackText = errorInfo.getMessage() == null ? "Download failed." : errorInfo.getMessage();
		this.feedbackColor = 0xFFFF6666;
	}

	@Override
	protected void init() {
		// Ensure target directory exists right away so "Open Folder" works immediately
		try {
			Files.createDirectories(this.errorInfo.targetDirectory());
		} catch (IOException ignored) {
		}

		int panelWidth = Math.min(360, this.width - 32);
		int left = (this.width - panelWidth) / 2;
		int halfW = (panelWidth - 6) / 2;
		int rightCol = left + halfW + 6;
		int y = this.height / 2 + 12;

		this.addRenderableWidget(
			Button.builder(Component.literal("Open Download Link"), btn -> {
					boolean ok = BrowserLauncher.openUrl(this.errorInfo.downloadUrl());
					if (!ok) {
						this.feedbackText = "Could not open browser. Use 'Copy URL' and open it manually.";
						this.feedbackColor = 0xFFE0B040;
					}
				})
				.bounds(left, y, halfW, 20)
				.build()
		);

		this.addRenderableWidget(
			Button.builder(Component.literal("Copy Download URL"), btn -> {
					if (this.minecraft != null) {
						this.minecraft.keyboardHandler.setClipboard(this.errorInfo.downloadUrl());
						this.feedbackText = "Copied download URL to clipboard!";
						this.feedbackColor = 0xFF55FF55;
					}
				})
				.bounds(rightCol, y, halfW, 20)
				.build()
		);

		y += 24;

		this.addRenderableWidget(
			Button.builder(Component.literal("Open Target Folder"), btn -> {
					boolean ok = BrowserLauncher.openDirectory(this.errorInfo.targetDirectory());
					if (!ok) {
						this.feedbackText = "Could not open folder. Use 'Copy Folder Path' to navigate manually.";
						this.feedbackColor = 0xFFE0B040;
					}
				})
				.bounds(left, y, halfW, 20)
				.build()
		);

		this.addRenderableWidget(
			Button.builder(Component.literal("Copy Folder Path"), btn -> {
					if (this.minecraft != null) {
						this.minecraft.keyboardHandler.setClipboard(this.errorInfo.targetDirectory().toAbsolutePath().toString());
						this.feedbackText = "Copied folder path to clipboard!";
						this.feedbackColor = 0xFF55FF55;
					}
				})
				.bounds(rightCol, y, halfW, 20)
				.build()
		);

		y += 26;

		this.addRenderableWidget(
			Button.builder(Component.literal("Verify / Retry"), btn -> verifyBinaryAndContinue())
				.bounds(left, y, halfW, 20)
				.build()
		);

		this.addRenderableWidget(
			Button.builder(CommonComponents.GUI_BACK, btn -> onClose())
				.bounds(rightCol, y, halfW, 20)
				.build()
		);
	}

	private void verifyBinaryAndContinue() {
		CloudflaredBinaryManager bm = WoollyFlaredClient.tunnelManager().binaryManager();
		Optional<Path> found = bm.findExistingBinary(WoollyFlaredClient.config().customBinaryPath);
		if (found.isPresent()) {
			String ver = bm.probeVersion(found.get());
			this.feedbackText = "Verified: " + ver;
			this.feedbackColor = 0xFF55FF55;
			if (this.onVerifiedRetry != null) {
				this.onVerifiedRetry.run();
			} else {
				onClose();
			}
		} else {
			this.feedbackText = "Binary still not found in: " + this.errorInfo.targetFile().getFileName();
			this.feedbackColor = 0xFFFF6666;
		}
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

		int panelWidth = Math.min(360, this.width - 32);
		int top = Math.max(18, this.height / 2 - 102);

		graphics.centeredText(this.font, this.title, this.width / 2, top, 0xFFFFAA33);
		graphics.centeredText(
			this.font,
			this.font.plainSubstrByWidth(this.feedbackText, panelWidth),
			this.width / 2,
			top + 14,
			this.feedbackColor
		);

		String step1 = "1. Download: " + this.errorInfo.assetName();
		String step2 = this.errorInfo.isArchiveAsset()
			? "2. Extract 'cloudflared' from the .tgz archive"
			: "2. Ensure the file is named: " + this.errorInfo.targetFile().getFileName();
		String step3 = "3. Paste it into your Minecraft folder:";
		String folderDisplay = this.font.plainSubstrByWidth(
			this.errorInfo.targetDirectory().toAbsolutePath().toString(),
			panelWidth
		);

		graphics.centeredText(this.font, step1, this.width / 2, top + 34, 0xFFE0E0E0);
		graphics.centeredText(this.font, step2, this.width / 2, top + 47, 0xFFE0E0E0);
		graphics.centeredText(this.font, step3, this.width / 2, top + 60, 0xFFE0E0E0);
		graphics.centeredText(this.font, folderDisplay, this.width / 2, top + 73, 0xFF77DDFF);
		graphics.centeredText(
			this.font,
			this.font.plainSubstrByWidth(this.errorInfo.downloadUrl(), panelWidth),
			this.width / 2,
			top + 87,
			0xFF9AA3B2
		);
	}
}

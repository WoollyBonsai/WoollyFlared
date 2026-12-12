package com.woollybonsai.woollyflared.core;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Thrown when cloudflared cannot be found or auto-downloaded, carrying exact instructions
 * so the UI can guide the user to manually place the binary in their Minecraft folder.
 */
public class CloudflaredBinaryException extends IOException {
	private final String downloadUrl;
	private final String assetName;
	private final Path targetDirectory;
	private final Path targetFile;
	private final boolean archiveAsset;

	public CloudflaredBinaryException(
		String message,
		String downloadUrl,
		String assetName,
		Path targetDirectory,
		Path targetFile,
		boolean archiveAsset,
		Throwable cause
	) {
		super(message, cause);
		this.downloadUrl = downloadUrl;
		this.assetName = assetName;
		this.targetDirectory = targetDirectory;
		this.targetFile = targetFile;
		this.archiveAsset = archiveAsset;
	}

	public String downloadUrl() {
		return this.downloadUrl;
	}

	public String assetName() {
		return this.assetName;
	}

	public Path targetDirectory() {
		return this.targetDirectory;
	}

	public Path targetFile() {
		return this.targetFile;
	}

	public boolean isArchiveAsset() {
		return this.archiveAsset;
	}
}

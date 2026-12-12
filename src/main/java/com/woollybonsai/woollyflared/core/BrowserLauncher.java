package com.woollybonsai.woollyflared.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Cross-platform browser and folder opener across Windows, macOS, Linux, and Android.
 */
public final class BrowserLauncher {
	private static final Logger LOGGER = LoggerFactory.getLogger("WoollyFlared");

	private BrowserLauncher() {
	}

	/**
	 * Opens the given URL in the user's default browser across Windows, macOS, Linux, and Android.
	 */
	public static boolean openUrl(String url) {
		if (url == null || url.isBlank()) {
			return false;
		}
		try {
			URI uri = URI.create(url.trim());
			String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
			if (!scheme.equals("https") && !scheme.equals("http")) {
				LOGGER.warn("Refusing to open non-HTTP(S) auth URL: {}", url);
				return false;
			}

			OsPlatform.OsFamily os = OsPlatform.detect().os();
			if (tryOsOpenUrl(os, uri.toString())) {
				return true;
			}

			if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
				Desktop.getDesktop().browse(uri);
				return true;
			}
		} catch (Exception e) {
			LOGGER.warn("Failed to open browser for URL {}: {}", url, e.getMessage());
		}
		return false;
	}

	/**
	 * Opens a local directory in the system file explorer (creating it first if needed).
	 */
	public static boolean openDirectory(Path dir) {
		if (dir == null) {
			return false;
		}
		try {
			Files.createDirectories(dir);
			OsPlatform.OsFamily os = OsPlatform.detect().os();
			String pathStr = dir.toAbsolutePath().toString();
			ProcessBuilder pb = switch (os) {
				case WINDOWS -> new ProcessBuilder("explorer.exe", pathStr);
				case MACOS -> new ProcessBuilder("open", pathStr);
				case LINUX -> new ProcessBuilder("xdg-open", pathStr);
				case ANDROID -> null;
			};
			if (pb != null) {
				pb.redirectErrorStream(true).start();
				return true;
			}
			if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
				Desktop.getDesktop().open(dir.toFile());
				return true;
			}
		} catch (IOException e) {
			LOGGER.warn("Failed to open directory {}: {}", dir, e.getMessage());
		}
		return false;
	}

	private static boolean tryOsOpenUrl(OsPlatform.OsFamily os, String url) {
		try {
			ProcessBuilder pb = switch (os) {
				case WINDOWS -> new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url);
				case MACOS -> new ProcessBuilder("open", url);
				case LINUX -> new ProcessBuilder("xdg-open", url);
				case ANDROID -> new ProcessBuilder("am", "start", "-a", "android.intent.action.VIEW", "-d", url);
			};
			Process p = pb.redirectErrorStream(true).start();
			if (p.waitFor(2, TimeUnit.SECONDS)) {
				return p.exitValue() == 0;
			}
			return true;
		} catch (Exception e) {
			return false;
		}
	}
}

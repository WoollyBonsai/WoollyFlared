package com.woollybonsai.woollyflared.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Cross-platform OS and CPU architecture detection for cloudflared binary management and browser launching.
 * Supports Windows, macOS, Linux, and Android launchers (e.g. MojoLauncher / PojavLauncher).
 */
public record OsPlatform(OsFamily os, Arch arch) {

	public enum OsFamily {
		WINDOWS,
		MACOS,
		LINUX,
		ANDROID
	}

	public enum Arch {
		AMD64,
		ARM64,
		X86,
		ARMHF
	}

	public static OsPlatform detect() {
		return detect(
			System.getProperty("os.name", ""),
			System.getProperty("os.arch", ""),
			isAndroidEnvironment()
		);
	}

	public static OsPlatform detect(String osName, String osArch) {
		return detect(osName, osArch, false);
	}

	public static OsPlatform detect(String osName, String osArch, boolean android) {
		String osLower = osName.toLowerCase(Locale.ROOT);
		String archLower = osArch.toLowerCase(Locale.ROOT);

		OsFamily family;
		if (android || osLower.contains("android")) {
			family = OsFamily.ANDROID;
		} else if (osLower.contains("win")) {
			family = OsFamily.WINDOWS;
		} else if (osLower.contains("mac") || osLower.contains("darwin")) {
			family = OsFamily.MACOS;
		} else {
			family = OsFamily.LINUX;
		}

		Arch arch;
		if (archLower.contains("aarch64") || archLower.contains("arm64")) {
			arch = Arch.ARM64;
		} else if (archLower.equals("arm") || archLower.contains("armv7") || archLower.contains("armhf")) {
			arch = Arch.ARMHF;
		} else if (archLower.equals("x86") || archLower.equals("i386") || archLower.equals("i686")) {
			arch = Arch.X86;
		} else {
			arch = Arch.AMD64;
		}

		return new OsPlatform(family, arch);
	}

	private static boolean isAndroidEnvironment() {
		String vendor = System.getProperty("java.vendor", "").toLowerCase(Locale.ROOT);
		String vmVendor = System.getProperty("java.vm.vendor", "").toLowerCase(Locale.ROOT);
		if (vendor.contains("android") || vmVendor.contains("android") || vmVendor.contains("termux")) {
			return true;
		}
		if (System.getenv("ANDROID_ROOT") != null
			|| System.getenv("ANDROID_DATA") != null
			|| System.getenv("MOJO_DIR") != null
			|| System.getenv("POJAV_RENDERER") != null
			|| System.getenv("POJAV_NATIVEDIR") != null) {
			return true;
		}
		return Files.exists(Path.of("/system/build.prop"));
	}

	public String executableName() {
		return this.os == OsFamily.WINDOWS ? "cloudflared.exe" : "cloudflared";
	}

	/**
	 * Returns the official Cloudflare GitHub release asset filename for this OS and architecture.
	 */
	public String releaseAssetName() {
		return switch (this.os) {
			case WINDOWS -> this.arch == Arch.X86
				? "cloudflared-windows-386.exe"
				: "cloudflared-windows-amd64.exe";
			case MACOS -> this.arch == Arch.ARM64
				? "cloudflared-darwin-arm64.tgz"
				: "cloudflared-darwin-amd64.tgz";
			case LINUX, ANDROID -> switch (this.arch) {
				case ARM64 -> "cloudflared-linux-arm64";
				case ARMHF -> "cloudflared-linux-armhf";
				case X86 -> "cloudflared-linux-386";
				case AMD64 -> "cloudflared-linux-amd64";
			};
		};
	}

	public boolean isArchiveAsset() {
		return releaseAssetName().endsWith(".tgz");
	}
}

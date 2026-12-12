package com.woollybonsai.woollyflared.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/**
 * Resolves, validates, and optionally auto-downloads the official cloudflared binary
 * directly into the Minecraft game directory (<gameDir>/woollyflared/bin/) across
 * Windows, macOS, Linux, and Android launchers (MojoLauncher / PojavLauncher).
 */
public final class CloudflaredBinaryManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("WoollyFlared");
	public static final String RELEASE_BASE_URL =
		"https://github.com/cloudflare/cloudflared/releases/latest/download/";

	private final Path binDir;
	private final OsPlatform platform;
	private final String releaseBaseUrl;
	private final Object downloadLock = new Object();

	public CloudflaredBinaryManager(Path gameDir) {
		this(gameDir, OsPlatform.detect(), RELEASE_BASE_URL);
	}

	public CloudflaredBinaryManager(Path gameDir, OsPlatform platform) {
		this(gameDir, platform, RELEASE_BASE_URL);
	}

	public CloudflaredBinaryManager(Path gameDir, OsPlatform platform, String releaseBaseUrl) {
		this.binDir = gameDir.toAbsolutePath().resolve("woollyflared").resolve("bin");
		this.platform = platform;
		this.releaseBaseUrl = releaseBaseUrl.endsWith("/") ? releaseBaseUrl : releaseBaseUrl + "/";
	}

	public OsPlatform platform() {
		return this.platform;
	}

	public Path binDir() {
		return this.binDir;
	}

	public Path managedBinaryPath() {
		return this.binDir.resolve(this.platform.executableName());
	}

	public String releaseDownloadUrl() {
		return this.releaseBaseUrl + this.platform.releaseAssetName();
	}

	public CloudflaredBinaryException buildManualInstallException(String message, Throwable cause) {
		return new CloudflaredBinaryException(
			message,
			releaseDownloadUrl(),
			this.platform.releaseAssetName(),
			this.binDir,
			managedBinaryPath(),
			this.platform.isArchiveAsset(),
			cause
		);
	}

	/**
	 * Resolves an existing cloudflared binary without downloading.
	 * Order: custom configured path -> managed <gameDir>/woollyflared/bin -> system PATH & standard install paths.
	 */
	public Optional<Path> findExistingBinary(String customPath) {
		if (customPath != null && !customPath.isBlank()) {
			Path custom = Path.of(customPath.trim());
			Optional<Path> usable = prepareExecutableIfPresent(custom);
			if (usable.isPresent()) {
				return usable;
			}
		}

		Optional<Path> managed = prepareExecutableIfPresent(managedBinaryPath());
		if (managed.isPresent()) {
			return managed;
		}

		for (Path candidate : systemCandidates()) {
			Optional<Path> usable = prepareExecutableIfPresent(candidate);
			if (usable.isPresent()) {
				return usable;
			}
		}

		return Optional.empty();
	}

	/**
	 * Resolves an existing cloudflared binary or downloads it into <gameDir>/woollyflared/bin/.
	 * Throws CloudflaredBinaryException with exact manual-install instructions on failure.
	 */
	public Path resolveOrDownload(WoollyFlaredConfig config, Consumer<String> statusListener)
		throws CloudflaredBinaryException {
		Optional<Path> existing = findExistingBinary(config.customBinaryPath);
		if (existing.isPresent()) {
			return existing.get();
		}

		if (!config.autoDownloadBinary) {
			throw buildManualInstallException(
				"cloudflared binary was not found and auto-download is disabled.",
				null
			);
		}

		return downloadLatestBinary(statusListener);
	}

	public Path downloadLatestBinary(Consumer<String> statusListener) throws CloudflaredBinaryException {
		synchronized (this.downloadLock) {
			Optional<Path> alreadyPresent = prepareExecutableIfPresent(managedBinaryPath());
			if (alreadyPresent.isPresent()) {
				return alreadyPresent.get();
			}

			String assetName = this.platform.releaseAssetName();
			String url = releaseDownloadUrl();
			LOGGER.info("Downloading cloudflared ({}) into {} from {}", assetName, this.binDir, url);
			if (statusListener != null) {
				statusListener.accept("Downloading cloudflared (" + assetName + ")...");
			}

			Path target = managedBinaryPath();
			Path tempDownload = this.binDir.resolve(assetName + ".download.tmp");
			Path tempBinary = this.binDir.resolve(this.platform.executableName() + ".tmp");

			try {
				Files.createDirectories(this.binDir);

				HttpClient client = HttpClient.newBuilder()
					.followRedirects(HttpClient.Redirect.NORMAL)
					.connectTimeout(Duration.ofSeconds(15))
					.build();

				HttpRequest request = HttpRequest.newBuilder(URI.create(url))
					.timeout(Duration.ofMinutes(3))
					.header("User-Agent", "WoollyFlared-Minecraft-Mod/1.0")
					.GET()
					.build();

				HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(tempDownload));
				if (response.statusCode() < 200 || response.statusCode() >= 300) {
					throw new IOException("HTTP " + response.statusCode() + " while downloading " + assetName);
				}

				if (!Files.isRegularFile(tempDownload) || Files.size(tempDownload) < 1024) {
					throw new IOException("Downloaded file is empty or incomplete");
				}

				if (this.platform.isArchiveAsset()) {
					extractCloudflaredFromTgz(tempDownload, tempBinary);
				} else {
					Files.move(tempDownload, tempBinary, StandardCopyOption.REPLACE_EXISTING);
				}

				makeExecutable(tempBinary);
				Files.move(tempBinary, target, StandardCopyOption.REPLACE_EXISTING);
				makeExecutable(target);
				clearMacQuarantineIfApplicable(target);

				Optional<Path> executablePath = prepareExecutableIfPresent(target);
				if (executablePath.isEmpty()) {
					throw new IOException("Downloaded binary at " + target + " is not executable on this filesystem");
				}

				LOGGER.info("Successfully installed cloudflared to {}", target);
				return executablePath.get();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw buildManualInstallException("Download interrupted: " + e.getMessage(), e);
			} catch (Exception e) {
				LOGGER.error("Failed to auto-download cloudflared from {}: {}", url, e.getMessage());
				throw buildManualInstallException(
					"Failed to auto-download cloudflared: " + e.getMessage(),
					e
				);
			} finally {
				deleteQuietly(tempDownload);
				deleteQuietly(tempBinary);
			}
		}
	}

	public String probeVersion(Path binary) {
		if (binary == null || !Files.isRegularFile(binary)) {
			return "Not found";
		}
		try {
			Process process = new ProcessBuilder(binary.toAbsolutePath().toString(), "--version")
				.redirectErrorStream(true)
				.start();
			boolean finished = process.waitFor(5, TimeUnit.SECONDS);
			if (!finished) {
				process.destroyForcibly();
				return "Timed out";
			}
			String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
			if (process.exitValue() == 0 && !out.isEmpty()) {
				int newline = out.indexOf('\n');
				return newline > 0 ? out.substring(0, newline).trim() : out;
			}
			return "Exit code " + process.exitValue();
		} catch (Exception e) {
			return "Error: " + e.getMessage();
		}
	}

	private Optional<Path> prepareExecutableIfPresent(Path candidate) {
		if (candidate == null || !Files.isRegularFile(candidate)) {
			return Optional.empty();
		}
		Path abs = candidate.toAbsolutePath();
		if (this.platform.os() == OsPlatform.OsFamily.WINDOWS) {
			return Optional.of(abs);
		}

		// Ensure +x for files inside our managed Minecraft directory
		if (abs.normalize().startsWith(this.binDir.normalize()) && !Files.isExecutable(abs)) {
			makeExecutable(abs);
		}

		// On Android (MojoLauncher/PojavLauncher), gameDir may reside on a noexec /storage/emulated/0 mount.
		// Mirror to an executable app-internal directory when needed.
		if (needsNoexecStaging(abs)) {
			Optional<Path> staged = stageInExecutableDir(abs);
			if (staged.isPresent()) {
				return staged;
			}
		}

		return Files.isExecutable(abs) ? Optional.of(abs) : Optional.empty();
	}

	private boolean needsNoexecStaging(Path binary) {
		if (this.platform.os() == OsPlatform.OsFamily.ANDROID) {
			String norm = binary.toString();
			if (norm.startsWith("/storage/") || norm.startsWith("/sdcard/") || norm.startsWith("/mnt/")) {
				return true;
			}
		}
		return !Files.isExecutable(binary);
	}

	private Optional<Path> stageInExecutableDir(Path sourceBinary) {
		for (Path execBase : androidExecutableBaseDirs()) {
			try {
				Path stageDir = execBase.resolve("woollyflared-bin");
				Files.createDirectories(stageDir);
				Path staged = stageDir.resolve(this.platform.executableName());
				boolean needsCopy = !Files.isRegularFile(staged)
					|| Files.size(staged) != Files.size(sourceBinary)
					|| Files.getLastModifiedTime(staged).toMillis() < Files.getLastModifiedTime(sourceBinary).toMillis();
				if (needsCopy) {
					Files.copy(sourceBinary, staged, StandardCopyOption.REPLACE_EXISTING);
				}
				makeExecutable(staged);
				if (Files.isExecutable(staged)) {
					return Optional.of(staged.toAbsolutePath());
				}
			} catch (IOException ignored) {
			}
		}
		return Optional.empty();
	}

	private static List<Path> androidExecutableBaseDirs() {
		List<Path> dirs = new ArrayList<>();
		for (String envKey : List.of("POJAV_NATIVEDIR", "MOJO_DIR", "TMPDIR", "HOME")) {
			String val = System.getenv(envKey);
			if (val != null && !val.isBlank() && !val.startsWith("/storage/") && !val.startsWith("/sdcard/")) {
				dirs.add(Path.of(val.trim()));
			}
		}
		String tmp = System.getProperty("java.io.tmpdir");
		if (tmp != null && !tmp.isBlank()) {
			dirs.add(Path.of(tmp.trim()));
		}
		return dirs;
	}

	private List<Path> systemCandidates() {
		List<Path> candidates = new ArrayList<>();
		String exe = this.platform.executableName();

		String pathEnv = System.getenv("PATH");
		if (pathEnv != null && !pathEnv.isBlank()) {
			for (String entry : pathEnv.split(File.pathSeparator)) {
				if (!entry.isBlank()) {
					candidates.add(Path.of(entry.trim(), exe));
				}
			}
		}

		switch (this.platform.os()) {
			case WINDOWS -> {
				String programFiles = System.getenv("ProgramFiles");
				if (programFiles != null) {
					candidates.add(Path.of(programFiles, "cloudflared", exe));
					candidates.add(Path.of(programFiles, "Cloudflare", "cloudflared", exe));
				}
				String localAppData = System.getenv("LOCALAPPDATA");
				if (localAppData != null) {
					candidates.add(Path.of(localAppData, "cloudflared", exe));
				}
			}
			case MACOS -> {
				candidates.add(Path.of("/opt/homebrew/bin", exe));
				candidates.add(Path.of("/usr/local/bin", exe));
				candidates.add(Path.of("/usr/bin", exe));
			}
			case LINUX -> {
				candidates.add(Path.of("/usr/local/bin", exe));
				candidates.add(Path.of("/usr/bin", exe));
				candidates.add(Path.of("/snap/bin", exe));
				String home = System.getProperty("user.home");
				if (home != null) {
					candidates.add(Path.of(home, ".local", "bin", exe));
				}
			}
			case ANDROID -> {
				candidates.add(Path.of("/data/data/com.termux/files/usr/bin", exe));
				String prefix = System.getenv("PREFIX");
				if (prefix != null && !prefix.isBlank()) {
					candidates.add(Path.of(prefix.trim(), "bin", exe));
				}
			}
		}
		return candidates;
	}

	private void makeExecutable(Path path) {
		if (this.platform.os() == OsPlatform.OsFamily.WINDOWS) {
			return;
		}
		try {
			Set<PosixFilePermission> perms = EnumSet.of(
				PosixFilePermission.OWNER_READ,
				PosixFilePermission.OWNER_WRITE,
				PosixFilePermission.OWNER_EXECUTE,
				PosixFilePermission.GROUP_READ,
				PosixFilePermission.GROUP_EXECUTE,
				PosixFilePermission.OTHERS_READ,
				PosixFilePermission.OTHERS_EXECUTE
			);
			Files.setPosixFilePermissions(path, perms);
		} catch (Exception e) {
			path.toFile().setExecutable(true, false);
		}
	}

	private void clearMacQuarantineIfApplicable(Path target) {
		if (this.platform.os() != OsPlatform.OsFamily.MACOS) {
			return;
		}
		try {
			Process p = new ProcessBuilder("xattr", "-d", "com.apple.quarantine", target.toAbsolutePath().toString())
				.redirectErrorStream(true)
				.start();
			p.waitFor(2, TimeUnit.SECONDS);
		} catch (Exception ignored) {
		}
	}

	private static void deleteQuietly(Path path) {
		try {
			Files.deleteIfExists(path);
		} catch (IOException ignored) {
		}
	}

	/**
	 * Extracts the 'cloudflared' binary from a .tgz archive without external dependencies.
	 */
	static void extractCloudflaredFromTgz(Path tgzFile, Path destinationFile) throws IOException {
		try (InputStream fileIn = new BufferedInputStream(Files.newInputStream(tgzFile));
			 GZIPInputStream gzipIn = new GZIPInputStream(fileIn)) {
			byte[] header = new byte[512];
			while (true) {
				int read = readFully(gzipIn, header);
				if (read < 512 || isAllZero(header)) {
					break;
				}
				String name = readTarString(header, 0, 100);
				long size = readTarOctal(header, 124, 12);
				byte typeFlag = header[156];

				boolean isRegularFile = (typeFlag == 0 || typeFlag == '0');
				boolean matchesBinary = name.equals("cloudflared") || name.endsWith("/cloudflared");

				if (isRegularFile && matchesBinary && size > 0) {
					try (OutputStream out = Files.newOutputStream(destinationFile)) {
						copyExactBytes(gzipIn, out, size);
					}
					return;
				}

				long paddedSize = ((size + 511) / 512) * 512;
				skipExact(gzipIn, paddedSize);
			}
		}
		throw new IOException("Could not find 'cloudflared' executable inside archive " + tgzFile);
	}

	private static int readFully(InputStream in, byte[] buf) throws IOException {
		int total = 0;
		while (total < buf.length) {
			int n = in.read(buf, total, buf.length - total);
			if (n < 0) {
				break;
			}
			total += n;
		}
		return total;
	}

	private static boolean isAllZero(byte[] buf) {
		for (byte b : buf) {
			if (b != 0) {
				return false;
			}
		}
		return true;
	}

	private static String readTarString(byte[] buf, int offset, int length) {
		int end = offset;
		int max = offset + length;
		while (end < max && buf[end] != 0) {
			end++;
		}
		return new String(buf, offset, end - offset, StandardCharsets.UTF_8);
	}

	private static long readTarOctal(byte[] buf, int offset, int length) {
		String s = readTarString(buf, offset, length).trim();
		if (s.isEmpty()) {
			return 0;
		}
		return Long.parseLong(s, 8);
	}

	private static void copyExactBytes(InputStream in, OutputStream out, long size) throws IOException {
		byte[] buffer = new byte[8192];
		long remaining = size;
		while (remaining > 0) {
			int toRead = (int) Math.min(buffer.length, remaining);
			int n = in.read(buffer, 0, toRead);
			if (n < 0) {
				throw new IOException("Unexpected EOF while extracting cloudflared from archive");
			}
			out.write(buffer, 0, n);
			remaining -= n;
		}
	}

	private static void skipExact(InputStream in, long bytes) throws IOException {
		byte[] buffer = new byte[8192];
		long remaining = bytes;
		while (remaining > 0) {
			int toRead = (int) Math.min(buffer.length, remaining);
			int n = in.read(buffer, 0, toRead);
			if (n < 0) {
				break;
			}
			remaining -= n;
		}
	}
}

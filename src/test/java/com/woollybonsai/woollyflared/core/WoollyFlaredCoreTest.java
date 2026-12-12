package com.woollybonsai.woollyflared.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WoollyFlaredCoreTest {

	@Test
	void detectsPlatformsAndReleaseAssets() {
		assertEquals("cloudflared-windows-amd64.exe", OsPlatform.detect("Windows 11", "amd64").releaseAssetName());
		assertEquals("cloudflared-windows-386.exe", OsPlatform.detect("Windows 10", "x86").releaseAssetName());
		assertEquals("cloudflared-darwin-arm64.tgz", OsPlatform.detect("Mac OS X", "aarch64").releaseAssetName());
		assertEquals("cloudflared-darwin-amd64.tgz", OsPlatform.detect("Mac OS X", "x86_64").releaseAssetName());
		assertEquals("cloudflared-linux-amd64", OsPlatform.detect("Linux", "amd64").releaseAssetName());
		assertEquals("cloudflared-linux-arm64", OsPlatform.detect("Linux", "aarch64").releaseAssetName());
		assertEquals("cloudflared-linux-arm64", OsPlatform.detect("Linux", "aarch64", true).releaseAssetName());
		assertEquals(OsPlatform.OsFamily.ANDROID, OsPlatform.detect("Linux", "aarch64", true).os());
	}

	@Test
	void throwsActionableManualInstallExceptionOnDownloadFailure(@TempDir Path tempDir) {
		OsPlatform win = OsPlatform.detect("Windows 11", "amd64");
		CloudflaredBinaryManager bm = new CloudflaredBinaryManager(
			tempDir,
			win,
			"http://127.0.0.1:1/nonexistent/"
		);
		WoollyFlaredConfig cfg = WoollyFlaredConfig.load(tempDir);
		cfg.autoDownloadBinary = true;

		CloudflaredBinaryException ex = assertThrows(
			CloudflaredBinaryException.class,
			() -> bm.resolveOrDownload(cfg, null)
		);
		assertEquals("cloudflared-windows-amd64.exe", ex.assetName());
		assertEquals(tempDir.toAbsolutePath().resolve("woollyflared").resolve("bin"), ex.targetDirectory());
		assertEquals("cloudflared.exe", ex.targetFile().getFileName().toString());
		assertFalse(ex.isArchiveAsset());
	}

	@Test
	void buildsCommandWithQuotedPathsAndExtraArgs() {
		List<String> cmd = CommandLineParser.buildCommand(
			CommandLineParser.DEFAULT_COMMAND_TEMPLATE,
			"C:\\Program Files\\Cloudflare\\cloudflared.exe",
			"mc.example.com",
			"127.0.0.1",
			51234,
			"--protocol quic --header \"CF-Access-Client-Id: abc def\""
		);

		assertEquals(List.of(
			"C:\\Program Files\\Cloudflare\\cloudflared.exe",
			"access",
			"tcp",
			"--hostname",
			"mc.example.com",
			"--url",
			"127.0.0.1:51234",
			"--protocol",
			"quic",
			"--header",
			"CF-Access-Client-Id: abc def"
		), cmd);
	}

	@Test
	void extractsHostnamesCleanly() {
		assertEquals("mc.example.com", CommandLineParser.extractHostname("mc.example.com:25565"));
		assertEquals("mc.example.com", CommandLineParser.extractHostname("tcp://mc.example.com/"));
		assertEquals("play.domain.net", CommandLineParser.extractHostname("  play.domain.net  "));
	}

	@Test
	void savesAndLoadsConfigAndServerTunnels(@TempDir Path tempDir) {
		WoollyFlaredConfig cfg = WoollyFlaredConfig.load(tempDir);
		cfg.extraArgs = "--protocol quic";
		cfg.setServerTunnelMode("mc.example.com:25565", TunnelMode.CLOUDFLARED);

		WoollyFlaredConfig reloaded = WoollyFlaredConfig.load(tempDir);
		assertEquals("--protocol quic", reloaded.extraArgs);
		assertEquals(TunnelMode.CLOUDFLARED, reloaded.getServerTunnelMode("mc.example.com"));
		assertEquals(TunnelMode.NONE, reloaded.getServerTunnelMode("other.example.com"));
	}

	@Test
	void extractsCloudflaredBinaryFromTgz(@TempDir Path tempDir) throws IOException {
		byte[] payload = "#!/bin/sh\necho cloudflared\n".getBytes(StandardCharsets.UTF_8);
		Path tgz = tempDir.resolve("cloudflared-darwin-arm64.tgz");
		Path out = tempDir.resolve("cloudflared");

		ByteArrayOutputStream tarOut = new ByteArrayOutputStream();
		byte[] header = new byte[512];
		byte[] nameBytes = "./cloudflared".getBytes(StandardCharsets.US_ASCII);
		System.arraycopy(nameBytes, 0, header, 0, nameBytes.length);
		String sizeOctal = String.format("%011o\0", payload.length);
		System.arraycopy(sizeOctal.getBytes(StandardCharsets.US_ASCII), 0, header, 124, 12);
		header[156] = '0';
		tarOut.write(header);
		tarOut.write(payload);
		int remainder = payload.length % 512;
		if (remainder != 0) {
			tarOut.write(new byte[512 - remainder]);
		}
		tarOut.write(new byte[1024]); // EOF tar blocks

		try (GZIPOutputStream gz = new GZIPOutputStream(Files.newOutputStream(tgz))) {
			gz.write(tarOut.toByteArray());
		}

		CloudflaredBinaryManager.extractCloudflaredFromTgz(tgz, out);
		assertTrue(Files.exists(out));
		assertEquals(new String(payload, StandardCharsets.UTF_8), Files.readString(out));
	}

	@Test
	void tunnelManagerStartsReusesAndShutsDown(@TempDir Path tempDir) throws Exception {
		Path sysCloudflared = Path.of("/usr/local/bin/cloudflared");
		if (!Files.isExecutable(sysCloudflared)) {
			return;
		}
		WoollyFlaredConfig cfg = WoollyFlaredConfig.load(tempDir);
		cfg.customBinaryPath = sysCloudflared.toString();
		TunnelManager manager = new TunnelManager(cfg, new CloudflaredBinaryManager(tempDir));
		try {
			TunnelManager.TunnelEndpoint first = manager.ensureTunnel("test.example.invalid", null);
			assertFalse(first.reused());
			assertEquals("127.0.0.1", first.host());
			assertTrue(first.port() > 0);

			long startNs = System.nanoTime();
			TunnelManager.TunnelEndpoint second = manager.ensureTunnel("test.example.invalid", null);
			long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
			assertTrue(second.reused());
			assertEquals(first.port(), second.port());
			assertTrue(elapsedMs < 50, "Warm tunnel reuse should be near-instant, took " + elapsedMs + "ms");
			assertEquals(1, manager.activeTunnelCount());
		} finally {
			manager.shutdownAll();
		}
	}

	@Test
	void tunnelManagerDetectsCloudflareAccessAuthUrl(@TempDir Path tempDir) throws Exception {
		if (OsPlatform.detect().os() == OsPlatform.OsFamily.WINDOWS) {
			return;
		}
		Path mockBin = tempDir.resolve("mock-cloudflared.sh");
		Files.writeString(mockBin, """
			#!/bin/sh
			echo "2026-12-12T00:00:00Z INF Start Websocket listener host=127.0.0.1:54321"
			echo "A browser window should have opened at the following URL:"
			echo "https://woolly.cloudflareaccess.com/cdn-cgi/access/cli?token=test123"
			sleep 5
			""");
		mockBin.toFile().setExecutable(true);

		WoollyFlaredConfig cfg = WoollyFlaredConfig.load(tempDir);
		cfg.customBinaryPath = mockBin.toString();
		cfg.openBrowserOnAuth = false;
		TunnelManager manager = new TunnelManager(cfg, new CloudflaredBinaryManager(tempDir));
		try {
			TunnelManager.TunnelEndpoint endpoint = manager.ensureTunnel("auth.example.com", null);
			assertNotNull(endpoint);

			TunnelManager.TunnelSession session = manager.getSessionIfActive("auth.example.com");
			assertNotNull(session);

			CompletableFuture<String> authFuture = new CompletableFuture<>();
			session.setAuthUrlListener(authFuture::complete);
			String detectedUrl = authFuture.get(3, TimeUnit.SECONDS);
			assertEquals("https://woolly.cloudflareaccess.com/cdn-cgi/access/cli?token=test123", detectedUrl);
		} finally {
			manager.shutdownAll();
		}
	}
}

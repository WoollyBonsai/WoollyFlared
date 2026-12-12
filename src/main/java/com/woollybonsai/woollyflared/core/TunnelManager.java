package com.woollybonsai.woollyflared.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ping-centric manager for persistent cloudflared TCP access tunnels.
 * Reuses warm local 127.0.0.1 loopback tunnels across pings and connections to match native latency.
 */
public final class TunnelManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("WoollyFlared");
	private static final String LOOPBACK_HOST = "127.0.0.1";
	private static final Pattern URL_PATTERN = Pattern.compile("(https://[^\\s\"'<>]+)");

	private final WoollyFlaredConfig config;
	private final CloudflaredBinaryManager binaryManager;
	private final Map<String, TunnelSession> sessions = new ConcurrentHashMap<>();
	private final Map<String, CompletableFuture<TunnelEndpoint>> inflightStarts = new ConcurrentHashMap<>();
	private final ExecutorService workerPool;
	private final ScheduledExecutorService reaperPool;

	private volatile String activeInGameHostname = null;

	public record TunnelEndpoint(String host, int port, String hostname, boolean reused) {
	}

	public static final class TunnelSession {
		private final String key;
		private final String hostname;
		private final int localPort;
		private final String commandSignature;
		private final Process process;
		private final Deque<String> recentLogs = new ArrayDeque<>(32);
		private final CompletableFuture<Void> listenerReady = new CompletableFuture<>();
		private final AtomicBoolean closed = new AtomicBoolean(false);

		private volatile long lastUsedNanos = System.nanoTime();
		private volatile String pendingAuthUrl = null;
		private volatile boolean authPromptPending = false;
		private volatile boolean browserOpenedForPrompt = false;
		private volatile Consumer<String> authUrlListener = null;

		TunnelSession(String key, String hostname, int localPort, String commandSignature, Process process) {
			this.key = key;
			this.hostname = hostname;
			this.localPort = localPort;
			this.commandSignature = commandSignature;
			this.process = process;
		}

		public String hostname() {
			return this.hostname;
		}

		public int localPort() {
			return this.localPort;
		}

		public boolean isAlive() {
			return !this.closed.get() && this.process.isAlive();
		}

		public void touch() {
			this.lastUsedNanos = System.nanoTime();
		}

		public String pendingAuthUrl() {
			return this.pendingAuthUrl;
		}

		public void setAuthUrlListener(Consumer<String> listener) {
			this.authUrlListener = listener;
			String current = this.pendingAuthUrl;
			if (listener != null && current != null) {
				listener.accept(current);
			}
		}

		void appendLog(String line) {
			synchronized (this.recentLogs) {
				if (this.recentLogs.size() >= 30) {
					this.recentLogs.removeFirst();
				}
				this.recentLogs.addLast(line);
			}
		}

		String recentLogsJoined() {
			synchronized (this.recentLogs) {
				return String.join("\n", this.recentLogs);
			}
		}

		void close() {
			if (this.closed.compareAndSet(false, true)) {
				this.listenerReady.cancel(false);
				if (this.process.isAlive()) {
					this.process.destroy();
					try {
						if (!this.process.waitFor(800, TimeUnit.MILLISECONDS)) {
							this.process.destroyForcibly();
						}
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						this.process.destroyForcibly();
					}
				}
			}
		}
	}

	public TunnelManager(WoollyFlaredConfig config, CloudflaredBinaryManager binaryManager) {
		this.config = config;
		this.binaryManager = binaryManager;
		this.workerPool = Executors.newCachedThreadPool(r -> {
			Thread t = new Thread(r, "woollyflared-worker");
			t.setDaemon(true);
			return t;
		});
		this.reaperPool = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "woollyflared-reaper");
			t.setDaemon(true);
			return t;
		});
		this.reaperPool.scheduleAtFixedRate(this::reapIdleOrDeadSessions, 15, 15, TimeUnit.SECONDS);
		Runtime.getRuntime().addShutdownHook(new Thread(this::shutdownAll, "woollyflared-shutdown"));
	}

	public CloudflaredBinaryManager binaryManager() {
		return this.binaryManager;
	}

	public WoollyFlaredConfig config() {
		return this.config;
	}

	public void setActiveInGameHostname(String rawAddress) {
		if (rawAddress == null || rawAddress.isBlank()) {
			this.activeInGameHostname = null;
		} else {
			this.activeInGameHostname = normalizeKey(CommandLineParser.extractHostname(rawAddress));
		}
	}

	public TunnelSession getSessionIfActive(String rawAddress) {
		String hostname = CommandLineParser.extractHostname(rawAddress);
		if (hostname.isEmpty()) {
			return null;
		}
		TunnelSession session = this.sessions.get(normalizeKey(hostname));
		if (session != null && session.isAlive()) {
			return session;
		}
		return null;
	}

	public int activeTunnelCount() {
		int count = 0;
		for (TunnelSession session : this.sessions.values()) {
			if (session.isAlive()) {
				count++;
			}
		}
		return count;
	}

	/**
	 * Ensures a warm cloudflared TCP tunnel exists for rawAddress and returns its local 127.0.0.1 endpoint.
	 * Concurrent callers for the same hostname coalesce onto a single tunnel startup.
	 */
	public TunnelEndpoint ensureTunnel(String rawAddress, Consumer<String> statusListener) throws IOException {
		String hostname = CommandLineParser.extractHostname(rawAddress);
		if (hostname.isEmpty()) {
			throw new IOException("Invalid server hostname: " + rawAddress);
		}
		String key = normalizeKey(hostname);
		String signature = currentCommandSignature();

		TunnelSession existing = this.sessions.get(key);
		if (existing != null && existing.isAlive() && existing.commandSignature.equals(signature)) {
			existing.touch();
			return new TunnelEndpoint(LOOPBACK_HOST, existing.localPort, hostname, true);
		}

		if (existing != null) {
			this.sessions.remove(key, existing);
			existing.close();
		}

		CompletableFuture<TunnelEndpoint> future = this.inflightStarts.computeIfAbsent(key, k ->
			CompletableFuture.supplyAsync(() -> {
				try {
					return startTunnelInternal(key, hostname, signature, statusListener);
				} catch (IOException e) {
					throw new RuntimeException(e);
				}
			}, this.workerPool)
		);

		try {
			TunnelEndpoint endpoint = future.get(this.config.readyTimeoutSeconds + 25L, TimeUnit.SECONDS);
			return endpoint;
		} catch (Exception e) {
			Throwable cause = unwrapCause(e);
			if (cause instanceof CloudflaredBinaryException cbe) {
				throw cbe;
			}
			if (cause instanceof IOException ioe) {
				throw ioe;
			}
			throw new IOException("Failed to establish cloudflared tunnel for " + hostname + ": " + cause.getMessage(), cause);
		} finally {
			this.inflightStarts.remove(key, future);
		}
	}

	private static Throwable unwrapCause(Throwable t) {
		Throwable cur = t;
		while (cur.getCause() != null && (cur instanceof java.util.concurrent.ExecutionException || cur instanceof RuntimeException)) {
			cur = cur.getCause();
		}
		return cur;
	}

	public CompletableFuture<TunnelEndpoint> ensureTunnelAsync(String rawAddress, Consumer<String> statusListener) {
		return CompletableFuture.supplyAsync(() -> {
			try {
				return ensureTunnel(rawAddress, statusListener);
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
		}, this.workerPool);
	}

	public void prewarmAsync(String rawAddress) {
		if (!this.config.prewarmOnMultiplayerScreen) {
			return;
		}
		String hostname = CommandLineParser.extractHostname(rawAddress);
		if (hostname.isEmpty()) {
			return;
		}
		String key = normalizeKey(hostname);
		TunnelSession existing = this.sessions.get(key);
		if (existing != null && existing.isAlive()) {
			existing.touch();
			return;
		}
		if (this.inflightStarts.containsKey(key)) {
			return;
		}
		ensureTunnelAsync(rawAddress, null).exceptionally(err -> {
			LOGGER.debug("Pre-warm for {} did not complete: {}", hostname, err.getMessage());
			return null;
		});
	}

	private TunnelEndpoint startTunnelInternal(
		String key,
		String hostname,
		String signature,
		Consumer<String> statusListener
	) throws IOException {
		Path binary = this.binaryManager.resolveOrDownload(this.config, statusListener);

		if (statusListener != null) {
			statusListener.accept("Starting cloudflared tunnel for " + hostname + "...");
		}

		int localPort = allocateLoopbackPort();
		List<String> command = CommandLineParser.buildCommand(
			this.config.launchCommandTemplate,
			binary.toAbsolutePath().toString(),
			hostname,
			LOOPBACK_HOST,
			localPort,
			this.config.extraArgs
		);

		LOGGER.info("Starting cloudflared tunnel: {}", formatCommandForLog(command));

		ProcessBuilder pb = new ProcessBuilder(command);
		pb.redirectErrorStream(true);
		Process process = pb.start();

		TunnelSession session = new TunnelSession(key, hostname, localPort, signature, process);
		this.sessions.put(key, session);
		startLogPumpThread(session);

		try {
			waitForListenerReady(session);
			session.touch();
			return new TunnelEndpoint(LOOPBACK_HOST, localPort, hostname, false);
		} catch (IOException e) {
			this.sessions.remove(key, session);
			session.close();
			throw e;
		}
	}

	private void startLogPumpThread(TunnelSession session) {
		Thread readerThread = new Thread(() -> {
			try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(session.process.getInputStream(), StandardCharsets.UTF_8)
			)) {
				String line;
				while ((line = reader.readLine()) != null) {
					session.appendLog(line);
					handleLogLine(session, line);
				}
			} catch (IOException ignored) {
			} finally {
				if (!session.listenerReady.isDone()) {
					session.listenerReady.completeExceptionally(
						new IOException("cloudflared exited unexpectedly:\n" + session.recentLogsJoined())
					);
				}
			}
		}, "woollyflared-io-" + session.localPort);
		readerThread.setDaemon(true);
		readerThread.start();
	}

	private void handleLogLine(TunnelSession session, String line) {
		String lower = line.toLowerCase(Locale.ROOT);
		LOGGER.debug("[cloudflared:{}] {}", session.hostname, line);

		if (lower.contains("start websocket listener")
			|| lower.contains("listening on")
			|| lower.contains("host=" + LOOPBACK_HOST + ":" + session.localPort)) {
			session.listenerReady.complete(null);
		}

		if (lower.contains("browser window")
			|| lower.contains("following url")
			|| lower.contains("log in with your cloudflare")
			|| lower.contains("failed to open")) {
			session.authPromptPending = true;
		}

		if (session.authPromptPending) {
			Matcher matcher = URL_PATTERN.matcher(line);
			if (matcher.find()) {
				String authUrl = matcher.group(1);
				session.pendingAuthUrl = authUrl;
				session.authPromptPending = false;
				LOGGER.info("Cloudflare Access auth URL detected for {}: {}", session.hostname, authUrl);

				Consumer<String> listener = session.authUrlListener;
				if (listener != null) {
					listener.accept(authUrl);
				}

				boolean cloudflaredFailedBrowser = lower.contains("failed to open")
					|| lower.contains("please open the following url")
					|| lower.contains("did not open");

				// If cloudflared couldn't open the browser itself (or user prefers fallback), open via OS launcher
				if (this.config.openBrowserOnAuth && cloudflaredFailedBrowser && !session.browserOpenedForPrompt) {
					session.browserOpenedForPrompt = true;
					this.workerPool.execute(() -> BrowserLauncher.openUrl(authUrl));
				}
			}
		}

		// When websocket connection succeeds after auth, clear pending auth banner
		if (lower.contains("websocket") && (lower.contains("connected") || lower.contains("established"))) {
			session.pendingAuthUrl = null;
			session.browserOpenedForPrompt = false;
		}
	}

	private void waitForListenerReady(TunnelSession session) throws IOException {
		long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(this.config.readyTimeoutSeconds);

		while (System.nanoTime() < deadlineNanos) {
			if (session.listenerReady.isDone()) {
				try {
					session.listenerReady.get();
					return;
				} catch (Exception e) {
					throw new IOException(e.getCause() != null ? e.getCause().getMessage() : e.getMessage(), e);
				}
			}

			if (!session.process.isAlive()) {
				throw new IOException(
					"cloudflared exited with code " + session.process.exitValue()
						+ (session.recentLogsJoined().isEmpty() ? "" : ":\n" + session.recentLogsJoined())
				);
			}

			// Fallback probe in case the user customized --loglevel error/fatal which suppresses INF listener log
			if (isPortBoundLocally(session.localPort)) {
				session.listenerReady.complete(null);
				return;
			}

			try {
				Thread.sleep(25);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IOException("Interrupted waiting for cloudflared tunnel", e);
			}
		}

		throw new IOException(
			"Timed out after " + this.config.readyTimeoutSeconds + "s waiting for cloudflared listener on "
				+ LOOPBACK_HOST + ":" + session.localPort
		);
	}

	private static boolean isPortBoundLocally(int port) {
		try (Socket probe = new Socket()) {
			// A quick connect attempt is only used as fallback if INF logs are muted
			probe.connect(new InetSocketAddress(LOOPBACK_HOST, port), 40);
			return true;
		} catch (IOException e) {
			return false;
		}
	}

	private static int allocateLoopbackPort() throws IOException {
		try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName(LOOPBACK_HOST))) {
			socket.setReuseAddress(true);
			return socket.getLocalPort();
		}
	}

	private String currentCommandSignature() {
		return (this.config.customBinaryPath == null ? "" : this.config.customBinaryPath.trim())
			+ "|" + this.config.launchCommandTemplate
			+ "|" + this.config.extraArgs;
	}

	private static String normalizeKey(String hostname) {
		return hostname.toLowerCase(Locale.ROOT);
	}

	private static String formatCommandForLog(List<String> args) {
		List<String> masked = new ArrayList<>(args.size());
		for (int i = 0; i < args.size(); i++) {
			String arg = args.get(i);
			if (i > 0 && (args.get(i - 1).equals("--secret") || args.get(i - 1).equals("--service-token-secret"))) {
				masked.add("***");
			} else {
				masked.add(arg);
			}
		}
		return String.join(" ", masked);
	}

	private void reapIdleOrDeadSessions() {
		long now = System.nanoTime();
		long idleLimitNanos = TimeUnit.SECONDS.toNanos(Math.max(1, this.config.idleTimeoutSeconds));

		for (Map.Entry<String, TunnelSession> entry : this.sessions.entrySet()) {
			TunnelSession session = entry.getValue();
			if (!session.isAlive()) {
				this.sessions.remove(entry.getKey(), session);
				session.close();
				continue;
			}
			if (entry.getKey().equals(this.activeInGameHostname)) {
				session.touch();
				continue;
			}
			boolean shouldReap = !this.config.keepTunnelAlive
				|| (this.config.idleTimeoutSeconds > 0 && (now - session.lastUsedNanos) > idleLimitNanos);
			if (shouldReap) {
				LOGGER.debug("Closing idle cloudflared tunnel for {}", session.hostname);
				this.sessions.remove(entry.getKey(), session);
				session.close();
			}
		}
	}

	public void restartAllTunnels() {
		for (Map.Entry<String, TunnelSession> entry : this.sessions.entrySet()) {
			TunnelSession session = entry.getValue();
			if (this.sessions.remove(entry.getKey(), session)) {
				session.close();
			}
		}
	}

	public void shutdownAll() {
		for (TunnelSession session : this.sessions.values()) {
			session.close();
		}
		this.sessions.clear();
		this.reaperPool.shutdownNow();
		this.workerPool.shutdownNow();
	}
}

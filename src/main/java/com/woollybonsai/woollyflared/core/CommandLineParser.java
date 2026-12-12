package com.woollybonsai.woollyflared.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Parses and expands cloudflared launch command templates safely across Windows, macOS, and Linux
 * without invoking an intermediate OS shell.
 */
public final class CommandLineParser {
	public static final String DEFAULT_COMMAND_TEMPLATE =
		"{binary} access tcp --hostname {hostname} --url {url} {extra_args}";

	private CommandLineParser() {
	}

	/**
	 * Splits a command string into argv tokens respecting single quotes, double quotes, and backslash escapes.
	 */
	public static List<String> tokenize(String commandLine) {
		List<String> tokens = new ArrayList<>();
		if (commandLine == null || commandLine.isBlank()) {
			return tokens;
		}

		StringBuilder current = new StringBuilder();
		boolean inSingleQuote = false;
		boolean inDoubleQuote = false;
		boolean hasToken = false;

		for (int i = 0; i < commandLine.length(); i++) {
			char c = commandLine.charAt(i);

			if (inSingleQuote) {
				if (c == '\'') {
					inSingleQuote = false;
				} else {
					current.append(c);
				}
				continue;
			}

			if (inDoubleQuote) {
				if (c == '"') {
					inDoubleQuote = false;
				} else if (c == '\\' && i + 1 < commandLine.length()) {
					char next = commandLine.charAt(i + 1);
					if (next == '"' || next == '\\') {
						current.append(next);
						i++;
					} else {
						current.append(c);
					}
				} else {
					current.append(c);
				}
				continue;
			}

			if (Character.isWhitespace(c)) {
				if (hasToken) {
					tokens.add(current.toString());
					current.setLength(0);
					hasToken = false;
				}
			} else if (c == '\'') {
				inSingleQuote = true;
				hasToken = true;
			} else if (c == '"') {
				inDoubleQuote = true;
				hasToken = true;
			} else {
				current.append(c);
				hasToken = true;
			}
		}

		if (hasToken) {
			tokens.add(current.toString());
		}

		return tokens;
	}

	/**
	 * Builds the exact argv list for ProcessBuilder from a template, binary path, hostname, bind url, and extra args.
	 * Preserves paths with spaces by substituting {binary}, {hostname}, {url}, {host}, {port} per-token after tokenizing,
	 * while expanding {extra_args} as zero or more parsed tokens.
	 */
	public static List<String> buildCommand(
		String template,
		String binaryPath,
		String hostname,
		String bindHost,
		int localPort,
		String extraArgs
	) {
		String effectiveTemplate = (template == null || template.isBlank())
			? DEFAULT_COMMAND_TEMPLATE
			: template.trim();
		String url = bindHost + ":" + localPort;

		Map<String, String> singleReplacements = Map.of(
			"{binary}", binaryPath,
			"{hostname}", hostname,
			"{url}", url,
			"{host}", bindHost,
			"{port}", Integer.toString(localPort)
		);

		List<String> rawTokens = tokenize(effectiveTemplate);
		List<String> extraTokens = tokenize(extraArgs);
		List<String> result = new ArrayList<>(rawTokens.size() + extraTokens.size());

		boolean sawExtraPlaceholder = false;
		boolean sawBinary = false;

		for (String token : rawTokens) {
			if (token.equals("{extra_args}")) {
				sawExtraPlaceholder = true;
				result.addAll(extraTokens);
				continue;
			}
			String expanded = token;
			if (expanded.contains("{extra_args}")) {
				sawExtraPlaceholder = true;
				expanded = expanded.replace("{extra_args}", extraArgs == null ? "" : extraArgs.trim());
			}
			if (expanded.contains("{binary}")) {
				sawBinary = true;
			}
			for (Map.Entry<String, String> entry : singleReplacements.entrySet()) {
				expanded = expanded.replace(entry.getKey(), entry.getValue());
			}
			if (!expanded.isEmpty()) {
				result.add(expanded);
			}
		}

		if (!sawBinary) {
			result.add(0, binaryPath);
		}
		if (!sawExtraPlaceholder && !extraTokens.isEmpty()) {
			result.addAll(extraTokens);
		}
		return result;
	}

	/**
	 * Normalizes a server address entered in the UI into a cloudflared --hostname value.
	 * Strips optional scheme (tcp://, http://, https://), trailing slash, and optional Minecraft port suffix.
	 */
	public static String extractHostname(String rawAddress) {
		if (rawAddress == null) {
			return "";
		}
		String s = rawAddress.trim();
		if (s.isEmpty()) {
			return "";
		}
		int schemeIdx = s.indexOf("://");
		if (schemeIdx >= 0) {
			s = s.substring(schemeIdx + 3);
		}
		int slashIdx = s.indexOf('/');
		if (slashIdx >= 0) {
			s = s.substring(0, slashIdx);
		}
		// Strip trailing :port unless it's a bare IPv6 literal without brackets
		if (s.startsWith("[")) {
			int closeBracket = s.indexOf(']');
			if (closeBracket > 0) {
				s = s.substring(1, closeBracket);
			}
		} else {
			int colonIdx = s.lastIndexOf(':');
			if (colonIdx > 0 && s.indexOf(':') == colonIdx) {
				String maybePort = s.substring(colonIdx + 1);
				if (maybePort.chars().allMatch(Character::isDigit)) {
					s = s.substring(0, colonIdx);
				}
			}
		}
		return s.trim();
	}
}

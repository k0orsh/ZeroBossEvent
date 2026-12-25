package dev.zeroboss.zeroevent.util;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Legacy {@code &} / {@code §} codes plus a MiniMessage subset:
 * gradient, rainbow, hex, named colors, bold, italic, underline,
 * strikethrough, obfuscated and reset.
 */
public final class Texts {
	private static final Map<String, Integer> NAMED = Map.ofEntries(
			Map.entry("black", 0x000000),
			Map.entry("dark_blue", 0x0000AA),
			Map.entry("dark_green", 0x00AA00),
			Map.entry("dark_aqua", 0x00AAAA),
			Map.entry("dark_red", 0xAA0000),
			Map.entry("dark_purple", 0xAA00AA),
			Map.entry("gold", 0xFFAA00),
			Map.entry("gray", 0xAAAAAA),
			Map.entry("grey", 0xAAAAAA),
			Map.entry("dark_gray", 0x555555),
			Map.entry("dark_grey", 0x555555),
			Map.entry("blue", 0x5555FF),
			Map.entry("green", 0x55FF55),
			Map.entry("aqua", 0x55FFFF),
			Map.entry("red", 0xFF5555),
			Map.entry("light_purple", 0xFF55FF),
			Map.entry("yellow", 0xFFFF55),
			Map.entry("white", 0xFFFFFF)
	);

	private Texts() {
	}

	public static Component parse(String raw) {
		if (raw == null || raw.isEmpty()) {
			return Component.empty();
		}
		return new Parser(legacyToMini(raw)).parse();
	}

	private static String legacyToMini(String raw) {
		StringBuilder out = new StringBuilder(raw.length() + 8);
		for (int i = 0; i < raw.length(); i++) {
			char character = raw.charAt(i);
			if ((character == '&' || character == '§') && i + 1 < raw.length()) {
				char code = Character.toLowerCase(raw.charAt(i + 1));
				if (code == '#' && i + 7 < raw.length()) {
					String hex = raw.substring(i + 2, i + 8);
					if (isHex(hex)) {
						out.append("<#").append(hex).append('>');
						i += 7;
						continue;
					}
				}
				String tag = switch (code) {
					case '0' -> "<black>";
					case '1' -> "<dark_blue>";
					case '2' -> "<dark_green>";
					case '3' -> "<dark_aqua>";
					case '4' -> "<dark_red>";
					case '5' -> "<dark_purple>";
					case '6' -> "<gold>";
					case '7' -> "<gray>";
					case '8' -> "<dark_gray>";
					case '9' -> "<blue>";
					case 'a' -> "<green>";
					case 'b' -> "<aqua>";
					case 'c' -> "<red>";
					case 'd' -> "<light_purple>";
					case 'e' -> "<yellow>";
					case 'f' -> "<white>";
					case 'k' -> "<obfuscated>";
					case 'l' -> "<bold>";
					case 'm' -> "<strikethrough>";
					case 'n' -> "<underlined>";
					case 'o' -> "<italic>";
					case 'r' -> "<reset>";
					default -> null;
				};
				if (tag != null) {
					out.append(tag);
					i++;
					continue;
				}
			}
			out.append(character);
		}
		return out.toString();
	}

	private static boolean isHex(String value) {
		if (value.length() != 6) {
			return false;
		}
		for (int i = 0; i < value.length(); i++) {
			char character = value.charAt(i);
			boolean digit = character >= '0' && character <= '9';
			boolean lower = character >= 'a' && character <= 'f';
			boolean upper = character >= 'A' && character <= 'F';
			if (!digit && !lower && !upper) {
				return false;
			}
		}
		return true;
	}

	private static int lerp(int from, int to, float progress) {
		int ar = (from >> 16) & 0xFF;
		int ag = (from >> 8) & 0xFF;
		int ab = from & 0xFF;
		int br = (to >> 16) & 0xFF;
		int bg = (to >> 8) & 0xFF;
		int bb = to & 0xFF;
		int red = Math.round(ar + (br - ar) * progress);
		int green = Math.round(ag + (bg - ag) * progress);
		int blue = Math.round(ab + (bb - ab) * progress);
		return (red << 16) | (green << 8) | blue;
	}

	private static int sampleGradient(int[] colors, float progress) {
		if (colors.length == 1) {
			return colors[0];
		}
		float scaled = progress * (colors.length - 1);
		int index = Math.min(colors.length - 2, Math.max(0, (int) Math.floor(scaled)));
		return lerp(colors[index], colors[index + 1], scaled - index);
	}

	private record Run(String text, Style style) {
	}

	private static final class StyleState {
		private Integer color;
		/** Цвет тени текста: null — по умолчанию, иначе RGB (включая 0x000000). */
		private Integer shadowColor;
		private boolean noShadow;
		private boolean bold;
		private boolean italic;
		private boolean underlined;
		private boolean strikethrough;
		private boolean obfuscated;

		private StyleState copy() {
			StyleState copy = new StyleState();
			copy.color = this.color;
			copy.shadowColor = this.shadowColor;
			copy.noShadow = this.noShadow;
			copy.bold = this.bold;
			copy.italic = this.italic;
			copy.underlined = this.underlined;
			copy.strikethrough = this.strikethrough;
			copy.obfuscated = this.obfuscated;
			return copy;
		}

		private Style toStyle() {
			Style style = Style.EMPTY.withItalic(false);
			if (this.color != null) {
				style = style.withColor(TextColor.fromRgb(this.color));
			}
			if (this.noShadow) {
				style = style.withoutShadow();
			} else if (this.shadowColor != null) {
				style = style.withShadowColor(this.shadowColor);
			}
			if (this.bold) {
				style = style.withBold(true);
			}
			if (this.italic) {
				style = style.withItalic(true);
			}
			if (this.underlined) {
				style = style.withUnderlined(true);
			}
			if (this.strikethrough) {
				style = style.withStrikethrough(true);
			}
			if (this.obfuscated) {
				style = style.withObfuscated(true);
			}
			return style;
		}
	}

	private static final class Parser {
		private final String input;
		private int index;
		private final Deque<StyleState> stack = new ArrayDeque<>();
		private StyleState current = new StyleState();

		private Parser(String input) {
			this.input = input;
		}

		private Component parse() {
			MutableComponent out = Component.empty();
			for (Run run : parseRuns()) {
				if (!run.text.isEmpty()) {
					out.append(Component.literal(run.text).withStyle(run.style));
				}
			}
			return out;
		}

		private List<Run> parseRuns() {
			List<Run> runs = new ArrayList<>();
			StringBuilder buffer = new StringBuilder();
			while (this.index < this.input.length()) {
				char character = this.input.charAt(this.index);
				if (character != '<') {
					buffer.append(character);
					this.index++;
					continue;
				}
				int close = this.input.indexOf('>', this.index + 1);
				if (close < 0) {
					buffer.append(character);
					this.index++;
					continue;
				}
				String token = this.input.substring(this.index + 1, close).trim();
				if (token.isEmpty()) {
					buffer.append(character);
					this.index++;
					continue;
				}
				int tagStart = this.index;
				flush(runs, buffer);
				this.index = close + 1;
				if (!applyToken(token, runs)) {
					this.index = tagStart;
					buffer.append(this.input, tagStart, close + 1);
					this.index = close + 1;
				}
			}
			flush(runs, buffer);
			return runs;
		}

		private boolean applyToken(String token, List<Run> runs) {
			String lower = token.toLowerCase(Locale.ROOT);
			boolean closing = lower.startsWith("/");
			String name = closing ? lower.substring(1).trim() : lower;
			int split = name.indexOf(':');
			String head = split < 0 ? name : name.substring(0, split).trim();
			if (closing) {
				return close(head);
			}
			if (head.equals("gradient")) {
				return openGradient(token, runs);
			}
			if (head.equals("rainbow")) {
				return openRainbow(runs);
			}
			if (head.equals("shadow")) {
				return openShadow(split >= 0 ? name.substring(split + 1).trim() : "");
			}
			if (head.equals("reset")) {
				this.current = new StyleState();
				this.stack.clear();
				return true;
			}
			if (isDecor(head)) {
				this.stack.push(this.current.copy());
				applyDecor(head);
				return true;
			}
			String colorName = isColorTag(head) ? (split >= 0 ? name.substring(split + 1).trim() : "") : head;
			Integer color = colorOf(colorName);
			if (color == null) {
				return false;
			}
			this.stack.push(this.current.copy());
			this.current.color = color;
			return true;
		}

		private boolean close(String head) {
			if (head.equals("reset")) {
				return true;
			}
			if (!isDecor(head) && !isColorTag(head) && colorOf(head) == null && !head.equals("gradient")
					&& !head.equals("rainbow") && !head.equals("shadow")) {
				return false;
			}
			if (!this.stack.isEmpty()) {
				this.current = this.stack.pop();
			}
			return true;
		}

		private boolean openShadow(String value) {
			String key = value.toLowerCase(Locale.ROOT);
			Integer shadow;
			boolean disableShadow = false;
			if (key.isEmpty() || key.equals("default")) {
				shadow = null;
			} else if (key.equals("!") || key.equals("none") || key.equals("off") || key.equals("false")) {
				shadow = null;
				disableShadow = true;
			} else {
				String hex = key.startsWith("#") ? key.substring(1) : key;
				if (hex.length() == 8) {
					key = "#" + hex.substring(0, 6);
				}
				shadow = colorOf(key);
				if (shadow == null) {
					return false;
				}
			}
			this.stack.push(this.current.copy());
			this.current.shadowColor = shadow;
			this.current.noShadow = disableShadow;
			return true;
		}

		private boolean openGradient(String token, List<Run> runs) {
			int body = token.indexOf(':');
			if (body < 0) {
				return false;
			}
			List<Integer> colors = new ArrayList<>();
			for (String part : token.substring(body + 1).split(":")) {
				Integer color = colorOf(part.trim());
				if (color != null) {
					colors.add(color);
				}
			}
			if (colors.size() < 2) {
				return false;
			}
			String inner = captureInner("gradient");
			if (inner == null) {
				return false;
			}
			int[] sampled = new int[colors.size()];
			for (int i = 0; i < colors.size(); i++) {
				sampled[i] = colors.get(i);
			}
			paint(runs, new Parser(inner).parseRuns(), sampled, false);
			return true;
		}

		private boolean openRainbow(List<Run> runs) {
			String inner = captureInner("rainbow");
			if (inner == null) {
				return false;
			}
			paint(runs, new Parser(inner).parseRuns(), new int[0], true);
			return true;
		}

		/**
		 * Inner text is consumed here, and {@link #index} is left on the final
		 * {@code >} of the closing tag so the caller can step past it.
		 */
		private String captureInner(String tag) {
			int depth = 1;
			int cursor = this.index;
			String open = "<" + tag;
			String shut = "</" + tag + ">";
			while (cursor < this.input.length()) {
				int nextOpen = indexOfIgnoreCase(this.input, open, cursor);
				int nextClose = indexOfIgnoreCase(this.input, shut, cursor);
				if (nextClose < 0) {
					return null;
				}
				if (nextOpen >= 0 && nextOpen < nextClose) {
					depth++;
					cursor = nextOpen + open.length();
					continue;
				}
				depth--;
				if (depth == 0) {
					String inner = this.input.substring(this.index, nextClose);
					this.index = nextClose + shut.length();
					return inner;
				}
				cursor = nextClose + shut.length();
			}
			return null;
		}

		private static void paint(List<Run> into, List<Run> inner, int[] colors, boolean rainbow) {
			int total = 0;
			for (Run run : inner) {
				total += run.text.length();
			}
			int seen = 0;
			for (Run run : inner) {
				if (run.text.isEmpty()) {
					continue;
				}
				StringBuilder same = new StringBuilder();
				Style last = null;
				for (int i = 0; i < run.text.length(); i++) {
					float progress = total <= 1 ? 0f : seen / (float) (total - 1);
					int rgb = rainbow
							? (Color.HSBtoRGB((seen * 0.06f) % 1f, 0.8f, 1f) & 0xFFFFFF)
							: sampleGradient(colors, progress);
					Style style = run.style.withColor(TextColor.fromRgb(rgb));
					if (last != null && !last.equals(style)) {
						into.add(new Run(same.toString(), last));
						same.setLength(0);
					}
					same.append(run.text.charAt(i));
					last = style;
					seen++;
				}
				if (last != null && !same.isEmpty()) {
					into.add(new Run(same.toString(), last));
				}
			}
		}

		private void applyDecor(String head) {
			switch (head) {
				case "b", "bold" -> this.current.bold = true;
				case "i", "italic", "em" -> this.current.italic = true;
				case "u", "underlined" -> this.current.underlined = true;
				case "st", "strikethrough" -> this.current.strikethrough = true;
				case "obf", "obfuscated", "magic" -> this.current.obfuscated = true;
				default -> {
				}
			}
		}

		private static boolean isDecor(String head) {
			return switch (head) {
				case "b", "bold", "i", "italic", "em", "u", "underlined", "st", "strikethrough", "obf", "obfuscated", "magic" -> true;
				default -> false;
			};
		}

		private static boolean isColorTag(String head) {
			return head.equals("color") || head.equals("colour") || head.equals("c");
		}

		private static Integer colorOf(String name) {
			if (name == null || name.isEmpty()) {
				return null;
			}
			String key = name.toLowerCase(Locale.ROOT);
			if (key.startsWith("#")) {
				key = key.substring(1);
			}
			if (isHex(key)) {
				return Integer.parseInt(key, 16);
			}
			return NAMED.get(key);
		}

		private void flush(List<Run> runs, StringBuilder buffer) {
			if (buffer.isEmpty()) {
				return;
			}
			runs.add(new Run(buffer.toString(), this.current.toStyle()));
			buffer.setLength(0);
		}

		private static int indexOfIgnoreCase(String haystack, String needle, int from) {
			int limit = haystack.length() - needle.length();
			for (int i = Math.max(0, from); i <= limit; i++) {
				if (haystack.regionMatches(true, i, needle, 0, needle.length())) {
					return i;
				}
			}
			return -1;
		}
	}
}

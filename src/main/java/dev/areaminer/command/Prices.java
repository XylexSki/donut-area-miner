package dev.areaminer.command;

import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Reads prices out of item names and descriptions. When in doubt it reports no price. */
public final class Prices {
	public static final String DEFAULT_PATTERN = "\\$\\s?(\\d[\\d,]*(?:\\.\\d+)?)([KMBkmb])?";
	private static final Pattern PER_ITEM = Pattern.compile("(?i)\\b(each|per)\\b|/ea\\b");
	private static final int MAX_LINE = 256;

	private Prices() {
	}

	public static String checkPattern(String text) {
		try {
			int groups = Pattern.compile(text).matcher("").groupCount();
			if (groups < 1 || groups > 2) {
				throw new IllegalArgumentException("Needs 1 or 2 groups in ( )");
			}
			return text;
		} catch (PatternSyntaxException e) {
			throw new IllegalArgumentException("Bad pattern: " + e.getDescription());
		}
	}

	/**
	 * The highest price in the lines, so a listing that shows several numbers is judged by the worst one.
	 * Empty when there is no price or any price is ambiguous.
	 */
	public static OptionalDouble highest(List<String> lines, String pattern, int count) {
		Pattern compiled = Pattern.compile(pattern);
		double highest = -1;
		for (String raw : lines) {
			String line = raw.length() > MAX_LINE ? raw.substring(0, MAX_LINE) : raw;
			Matcher m = compiled.matcher(line);
			while (m.find()) {
				double price = value(line, m);
				if (price < 0) {
					return OptionalDouble.empty();
				}
				highest = Math.max(highest, PER_ITEM.matcher(line).find() ? price * count : price);
			}
		}
		return highest < 0 ? OptionalDouble.empty() : OptionalDouble.of(highest);
	}

	private static double value(String line, Matcher m) {
		if (m.group(1) == null || cutShort(line, m.end())) {
			return -1;
		}
		String digits = m.group(1).replace(",", "");
		int dot = digits.indexOf('.');
		String suffix = m.groupCount() == 2 && m.group(2) != null ? m.group(2).toUpperCase(Locale.ROOT) : "";
		// "$1.200" could mean 1.2 or 1200, so refuse it. "$1.234M" is clear.
		if (suffix.isEmpty() && dot >= 0 && digits.length() - dot > 3) {
			return -1;
		}
		try {
			return Double.parseDouble(digits) * switch (suffix) {
				case "" -> 1;
				case "K" -> 1e3;
				case "M" -> 1e6;
				case "B" -> 1e9;
				default -> -1;
			};
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	/** True when the text goes on in a way the pattern missed, such as "$1.2 trillion" written as "$1.2T". */
	private static boolean cutShort(String line, int end) {
		if (end >= line.length()) {
			return false;
		}
		char next = line.charAt(end);
		return Character.isLetterOrDigit(next)
				|| (next == '.' || next == ',') && end + 1 < line.length() && Character.isDigit(line.charAt(end + 1));
	}
}

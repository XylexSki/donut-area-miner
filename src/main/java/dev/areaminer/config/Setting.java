package dev.areaminer.config;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.UnaryOperator;

/**
 * One option. The same text form is used for the config file, the GUI display and typed input,
 * so every value goes through {@link #parse} no matter where it comes from.
 */
public abstract class Setting<T> {
	/** Bumped on every change so running automation knows to drop stale plans. */
	public static int revision;

	public final String key;
	public final String label;
	public final String help;
	public final T def;
	private T value;

	protected Setting(String key, String label, String help, T def) {
		this.key = key;
		this.label = label;
		this.help = help;
		this.def = def;
		this.value = def;
	}

	public T get() {
		return value;
	}

	public void set(T value) {
		this.value = value;
		revision++;
	}

	/** @throws IllegalArgumentException with a message fit to show the user */
	public void setText(String text) {
		set(parse(text.trim()));
	}

	public String text() {
		return format(value);
	}

	public abstract String format(T value);

	public abstract T parse(String text);

	/** Allowed values, for the README table. */
	public abstract String allowed();

	private static double number(String text) {
		try {
			return new BigDecimal(text.trim()).doubleValue();
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Not a number: " + text);
		}
	}

	private static String plain(double value) {
		return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}

	public static final class Bool extends Setting<Boolean> {
		public Bool(String key, String label, boolean def, String help) {
			super(key, label, help, def);
		}

		@Override
		public String format(Boolean value) {
			return value ? "on" : "off";
		}

		@Override
		public Boolean parse(String text) {
			return switch (text.toLowerCase(Locale.ROOT)) {
				case "on", "true" -> true;
				case "off", "false" -> false;
				default -> throw new IllegalArgumentException("Use on or off");
			};
		}

		@Override
		public String allowed() {
			return "on, off";
		}
	}

	public static final class Num extends Setting<Double> {
		public final double min;
		public final double max;
		public final double step;

		public Num(String key, String label, double def, double min, double max, double step, String help) {
			super(key, label, help, def);
			this.min = min;
			this.max = max;
			this.step = step;
		}

		public int asInt() {
			return (int) Math.round(get());
		}

		@Override
		public void set(Double value) {
			double clamped = clamp(value, min, max);
			super.set(step >= 1 ? Math.rint(clamped) : clamped);
		}

		@Override
		public String format(Double value) {
			return plain(value);
		}

		@Override
		public Double parse(String text) {
			return number(text);
		}

		@Override
		public String allowed() {
			return plain(min) + " to " + plain(max);
		}
	}

	public record Span(double lo, double hi) {
		public double sample(Random random) {
			return lo + random.nextDouble() * (hi - lo);
		}
	}

	public static final class Range extends Setting<Span> {
		public final double min;
		public final double max;
		public final double step;

		public Range(String key, String label, double lo, double hi, double min, double max, double step, String help) {
			super(key, label, help, new Span(lo, hi));
			this.min = min;
			this.max = max;
			this.step = step;
		}

		@Override
		public void set(Span value) {
			double a = clamp(value.lo, min, max);
			double b = clamp(value.hi, min, max);
			if (step >= 1) {
				a = Math.rint(a);
				b = Math.rint(b);
			}
			super.set(new Span(Math.min(a, b), Math.max(a, b)));
		}

		@Override
		public String format(Span value) {
			return plain(value.lo) + " - " + plain(value.hi);
		}

		@Override
		public Span parse(String text) {
			String[] parts = text.split("\\s*(?:,|\\s-\\s|(?<=\\d)-)\\s*");
			if (parts.length > 2) {
				throw new IllegalArgumentException("Type: minimum, maximum");
			}
			double lo = number(parts[0]);
			return new Span(lo, parts.length == 2 ? number(parts[1]) : lo);
		}

		@Override
		public String allowed() {
			return plain(min) + " to " + plain(max) + " (min, max)";
		}
	}

	public static final class Choice<E extends Enum<E>> extends Setting<E> {
		public Choice(String key, String label, E def, String help) {
			super(key, label, help, def);
		}

		public E[] options() {
			return def.getDeclaringClass().getEnumConstants();
		}

		public void cycle(int by) {
			set(options()[Math.floorMod(get().ordinal() + by, options().length)]);
		}

		@Override
		public String format(E value) {
			return value.toString();
		}

		@Override
		public E parse(String text) {
			for (E option : options()) {
				if (option.toString().equalsIgnoreCase(text)) {
					return option;
				}
			}
			throw new IllegalArgumentException("Use one of: " + allowed());
		}

		@Override
		public String allowed() {
			List<String> names = new ArrayList<>();
			for (E option : options()) {
				names.add(option.toString());
			}
			return String.join(", ", names);
		}
	}

	public static final class Text extends Setting<String> {
		private final String allowed;
		private final UnaryOperator<String> check;

		/** @param check returns the cleaned text or throws IllegalArgumentException */
		public Text(String key, String label, String def, String allowed, UnaryOperator<String> check, String help) {
			super(key, label, help, def);
			this.allowed = allowed;
			this.check = check;
		}

		@Override
		public String format(String value) {
			return value;
		}

		@Override
		public String parse(String text) {
			return check.apply(text);
		}

		@Override
		public String allowed() {
			return allowed;
		}
	}

	public static final class Items extends Setting<List<String>> {
		private final String allowed;
		private final UnaryOperator<String> check;

		public Items(String key, String label, List<String> def, String allowed, UnaryOperator<String> check, String help) {
			super(key, label, help, def);
			this.allowed = allowed;
			this.check = check;
		}

		public void add(String entry) {
			String clean = check.apply(entry.trim());
			List<String> next = new ArrayList<>(get());
			if (!next.contains(clean)) {
				next.add(clean);
			}
			set(List.copyOf(next));
		}

		public void remove(int index) {
			List<String> next = new ArrayList<>(get());
			next.remove(index);
			set(List.copyOf(next));
		}

		@Override
		public String format(List<String> value) {
			return String.join(", ", value);
		}

		@Override
		public List<String> parse(String text) {
			List<String> out = new ArrayList<>();
			for (String part : text.split(",")) {
				if (!part.isBlank()) {
					out.add(check.apply(part.trim()));
				}
			}
			return List.copyOf(out);
		}

		@Override
		public String allowed() {
			return allowed;
		}
	}
}

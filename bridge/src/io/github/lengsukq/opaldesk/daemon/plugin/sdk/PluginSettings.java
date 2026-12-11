package io.github.lengsukq.opaldesk.daemon.plugin.sdk;

import java.util.List;
import java.util.Objects;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Collections;

/** Declarative settings contribution, rendered by the host rather than arbitrary plugin UI. */
public final class PluginSettings {
    public enum Kind { INFO, SECTION, HOST_PANEL, SWITCH, SELECT, SLIDER, INPUT, ACTION }
    public static final class Choice {
        public final String value, titleZh, titleEn;
        public Choice(String value, String titleZh, String titleEn) {
            this.value = bounded(value, 48, false);
            this.titleZh = bounded(titleZh, 48, false);
            this.titleEn = bounded(titleEn, 48, false);
        }
    }
    public static final class Option {
        public final String id, titleZh, titleEn, descriptionZh, descriptionEn;
        public final Kind kind;
        public final String defaultValue;
        public final List<Choice> choices;
        public final int min, max, step;
        public Option(String id, Kind kind, String titleZh, String titleEn, String descriptionZh, String descriptionEn) {
            this(id, kind, titleZh, titleEn, descriptionZh, descriptionEn, "", List.of(), 0, 0, 0);
        }
        public Option(String id, Kind kind, String titleZh, String titleEn, String descriptionZh, String descriptionEn,
                String defaultValue, List<Choice> choices, int min, int max, int step) {
            if (id == null || !id.matches("[a-z][a-z0-9_]{0,47}")) throw new IllegalArgumentException("Invalid option ID");
            this.id = id;
            this.kind = Objects.requireNonNull(kind);
            this.titleZh = bounded(titleZh, 80, false);
            this.titleEn = bounded(titleEn, 80, false);
            this.descriptionZh = bounded(descriptionZh, 300, true);
            this.descriptionEn = bounded(descriptionEn, 300, true);
            this.defaultValue = bounded(defaultValue, 256, true);
            this.choices = immutableCopy(choices);
            this.min = min; this.max = max; this.step = step;
            if (this.choices.size() > 8 || (kind != Kind.SELECT && !this.choices.isEmpty()))
                throw new IllegalArgumentException("Invalid choices");
            HashSet<String> seen = new HashSet<>();
            for (Choice choice : this.choices) if (!seen.add(choice.value)) throw new IllegalArgumentException("Duplicate choice");
            if (kind == Kind.SLIDER && (min < -100000 || max > 100000 || min >= max || step < 1
                    || (max - min) % step != 0 || (max - min) / step > 1000))
                throw new IllegalArgumentException("Invalid numeric range");
            if (kind == Kind.INPUT && (max < 1 || max > 256)) throw new IllegalArgumentException("Invalid input length");
            if (kind == Kind.ACTION && !"reset_settings".equals(id)) throw new IllegalArgumentException("Unsupported action");
            if (isValue() && !accepts(this.defaultValue)) throw new IllegalArgumentException("Invalid default");
        }
        public boolean isValue() {
            return kind == Kind.SWITCH || kind == Kind.SELECT || kind == Kind.SLIDER || kind == Kind.INPUT;
        }
        public boolean accepts(String value) {
            if (value == null || value.length() > 256 || value.chars().anyMatch(Character::isISOControl)) return false;
            switch (kind) {
                case SWITCH: return "true".equals(value) || "false".equals(value);
                case SELECT: return choices.stream().anyMatch(c -> c.value.equals(value));
                case SLIDER:
                    try {
                        int n = Integer.parseInt(value);
                        return Integer.toString(n).equals(value) && n >= min && n <= max && (n - min) % step == 0;
                    } catch (NumberFormatException e) { return false; }
                case INPUT: return value.length() <= max;
                default: return false;
            }
        }
    }

    public final List<Option> options;
    public PluginSettings(List<Option> options) {
        this.options = immutableCopy(options);
        if (this.options.size() > 16) throw new IllegalArgumentException("Too many plugin options");
        HashSet<String> seen = new HashSet<>();
        for (Option option : this.options) {
            if (!seen.add(option.id)) throw new IllegalArgumentException("Duplicate plugin option");
        }
    }
    private static <T> List<T> immutableCopy(List<T> source) {
        List<T> copy = new ArrayList<>(source);
        for (T element : copy) Objects.requireNonNull(element);
        return Collections.unmodifiableList(copy);
    }
    private static String bounded(String value, int max, boolean emptyAllowed) {
        if (value == null || value.length() > max || (!emptyAllowed && value.trim().isEmpty())
                || value.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid option text");
        return value;
    }
}

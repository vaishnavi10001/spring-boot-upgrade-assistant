package io.github.vaishnavi10001.upgradeassistant.pom;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Replaces ${...} references, with limits so a hostile POM cannot exhaust memory or the stack. */
final class PropertyResolver {

    private static final Pattern REFERENCE = Pattern.compile("\\$\\{([^{}]+)}");
    private static final int MAX_LOOKUPS = 100;
    private static final int MAX_LENGTH = 500;

    private final Map<String, String> properties;

    PropertyResolver(Map<String, String> properties) {
        this.properties = Map.copyOf(properties);
    }

    Version resolve(String text, String source) {
        try {
            String value = new Expansion().expand(text);
            if (value.isBlank()) {
                throw new Unresolvable(Version.Reason.PROPERTY_NOT_FOUND, text + " is empty");
            }
            Matcher reference = REFERENCE.matcher(text);
            return new Version.Known(value,
                    reference.find() ? source + ", through property " + reference.group(1) : source);
        } catch (Unresolvable e) {
            return new Version.Unknown(e.reason, e.getMessage());
        }
    }

    /** Like resolve, but keeps the original text when it cannot be resolved. */
    String resolveOrKeep(String text) {
        return resolve(text, "") instanceof Version.Known known ? known.value() : text;
    }

    private final class Expansion {
        private final Deque<String> open = new ArrayDeque<>();
        private int lookups;

        String expand(String text) throws Unresolvable {
            checkLength(text.length());
            Matcher matcher = REFERENCE.matcher(text);
            StringBuilder result = new StringBuilder();
            int end = 0;
            while (matcher.find()) {
                result.append(text, end, matcher.start()).append(lookUp(matcher.group(1)));
                checkLength(result.length());
                end = matcher.end();
            }
            return result.append(text, end, text.length()).toString();
        }

        private String lookUp(String name) throws Unresolvable {
            if (open.contains(name)) {
                throw new Unresolvable(Version.Reason.PROPERTY_LOOP, "property " + name + " refers to itself");
            }
            if (++lookups > MAX_LOOKUPS) {
                throw new Unresolvable(Version.Reason.TOO_COMPLEX, "too many nested properties");
            }
            String value = properties.get(name);
            if (value == null) {
                throw new Unresolvable(Version.Reason.PROPERTY_NOT_FOUND,
                        "property " + name + " is not defined in the project");
            }
            open.push(name);
            String expanded = expand(value);
            open.pop();
            return expanded;
        }

        private void checkLength(int length) throws Unresolvable {
            if (length > MAX_LENGTH) {
                throw new Unresolvable(Version.Reason.TOO_COMPLEX, "value is longer than " + MAX_LENGTH + " characters");
            }
        }
    }

    private static final class Unresolvable extends Exception {
        private final Version.Reason reason;

        Unresolvable(Version.Reason reason, String message) {
            super(message);
            this.reason = reason;
        }
    }
}

package io.github.vaishnavi10001.upgradeassistant.pom;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginContainer;
import org.codehaus.plexus.util.xml.Xpp3Dom;

/**
 * The compiler plugin's Java settings in one section of one POM. Missing values are null.
 *
 * @param unclear true if it is configured in a way we do not interpret
 */
record CompilerPlugin(String release, String source, boolean unclear) {

    private static final String KEY = "org.apache.maven.plugins:maven-compiler-plugin";
    private static final Pattern JAVA_OPTION = Pattern.compile("-(release|source|target)");
    private static final CompilerPlugin NOT_CONFIGURED = new CompilerPlugin(null, null, false);
    private static final CompilerPlugin UNCLEAR = new CompilerPlugin(null, null, true);

    /** @param section the build or plugin management section, or null */
    static CompilerPlugin in(PluginContainer section) {
        List<Plugin> plugins = section == null ? List.of()
                : section.getPlugins().stream().filter(p -> KEY.equals(p.getKey())).toList();
        if (plugins.isEmpty()) {
            return NOT_CONFIGURED;
        }
        Plugin plugin = plugins.getFirst();
        if (plugins.size() > 1 || "false".equals(plugin.getInherited())
                || plugin.getExecutions().stream()
                        .anyMatch(e -> setsJavaVersionIndirectly((Xpp3Dom) e.getConfiguration(), true))) {
            return UNCLEAR;
        }
        Xpp3Dom configuration = (Xpp3Dom) plugin.getConfiguration();
        if (configuration == null) {
            return NOT_CONFIGURED;
        }
        return setsJavaVersionIndirectly(configuration, false) ? UNCLEAR
                : new CompilerPlugin(value(configuration, "release"), value(configuration, "source"), false);
    }

    /** True for settings that can change the Java version in ways we do not work out. */
    private static boolean setsJavaVersionIndirectly(Xpp3Dom configuration, boolean inExecution) {
        if (configuration == null) {
            return false;
        }
        if (configuration.getAttribute("combine.self") != null
                || configuration.getAttribute("combine.children") != null) {
            return true;
        }
        Set<String> seen = new HashSet<>();
        for (Xpp3Dom setting : configuration.getChildren()) {
            String tag = setting.getName();
            if (tag.startsWith("compilerArg")) {
                if (mentionsJavaVersion(setting)) {
                    return true;
                }
            } else if (tag.equals("release") || tag.equals("source")) {
                String value = setting.getValue();
                if (inExecution || value == null || value.isBlank() || !seen.add(tag)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Looks only at direct arguments, because nesting can be deep enough to exhaust the stack. */
    private static boolean mentionsJavaVersion(Xpp3Dom arguments) {
        return isJavaOption(arguments.getValue()) || Stream.of(arguments.getChildren())
                .anyMatch(a -> isJavaOption(a.getValue()) || isJavaOption("-" + a.getName()));
    }

    private static boolean isJavaOption(String text) {
        return text != null && JAVA_OPTION.matcher(text).find();
    }

    private static String value(Xpp3Dom configuration, String tag) {
        Xpp3Dom setting = configuration.getChild(tag);
        return setting == null ? null : setting.getValue().trim();
    }
}

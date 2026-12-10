package io.linuxutils.dashboard.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Fixed argument template. The interpreter and the leading arguments are decided by
 * the manifest, not by a caller. Placeholders {@code {name}} are substituted with
 * validated values; an empty placeholder is dropped so optional arguments can be
 * omitted without shifting later positions.
 */
public record ArgvTemplate(String interpreter,
                            List<String> leadingArguments,
                            List<String> trailingArguments,
                            int optionTerminatorAfter) {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z][a-z0-9._-]*)}");

    public ArgvTemplate {
        interpreter = FieldNames.executable(interpreter);
        leadingArguments = List.copyOf(leadingArguments);
        trailingArguments = List.copyOf(trailingArguments);
        for (String argument : leadingArguments) {
            requirePlaceholdersKnown(argument);
        }
        for (String argument : trailingArguments) {
            requirePlaceholdersKnown(argument);
        }
        if (optionTerminatorAfter < -1 || optionTerminatorAfter > leadingArguments.size()) {
            throw new IllegalArgumentException("Invalid option terminator position");
        }
    }

    /** Exact argument list for validated values; never appends caller-controlled options. */
    public List<String> render(Map<String, String> validatedValues) {
        Objects.requireNonNull(validatedValues);
        Map<String, String> safe = new LinkedHashMap<>();
        validatedValues.forEach((key, value) -> safe.put(key, value == null ? "" : value));
        for (String argument : leadingArguments) {
            requireAllPlaceholdersResolved(argument, safe);
        }
        for (String argument : trailingArguments) {
            requireAllPlaceholdersResolved(argument, safe);
        }
        List<String> arguments = new ArrayList<>(leadingArguments.size() + 1);
        arguments.add(interpreter);
        for (String argument : leadingArguments) {
            String rendered = substitute(argument, safe);
            if (!rendered.isEmpty()) {
                arguments.add(rendered);
            }
        }
        if (optionTerminatorAfter >= 0) {
            arguments.add("--");
        }
        arguments.addAll(trailingArguments.stream().map(argument -> substitute(argument, safe))
                .filter(argument -> !argument.isEmpty()).toList());
        return List.copyOf(arguments);
    }

    /** Parameter names this template needs, so the host can require exact caller input. */
    public List<String> requiredPlaceholders() {
        List<String> names = new ArrayList<>();
        for (String argument : leadingArguments) {
            PLACEHOLDER.matcher(argument).results().forEach(m -> names.add(m.group(1)));
        }
        for (String argument : trailingArguments) {
            PLACEHOLDER.matcher(argument).results().forEach(m -> names.add(m.group(1)));
        }
        return names.stream().distinct().toList();
    }

    private static void requirePlaceholdersKnown(String argument) {
        PLACEHOLDER.matcher(argument).results().forEach(match -> {
            String name = match.group(1);
            if (!name.matches("[a-z][a-z0-9._-]*")) {
                throw new IllegalArgumentException("Invalid placeholder in template: " + name);
            }
        });
    }

    private static void requireAllPlaceholdersResolved(String argument, Map<String, String> values) {
        PLACEHOLDER.matcher(argument).results().forEach(match -> {
            if (!values.containsKey(match.group(1))) {
                throw new IllegalArgumentException("Missing value for parameter " + match.group(1));
            }
        });
    }

    private static String substitute(String template, Map<String, String> values) {
        java.util.regex.Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(result,
                    java.util.regex.Matcher.quoteReplacement(values.get(matcher.group(1))));
        }
        matcher.appendTail(result);
        return result.toString();
    }
}
package io.linuxutils.dashboard.app;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Typed appearance preferences only. System/model credentials and commands are separate capabilities. */
@RestController
@RequestMapping("/api/config")
public class ConfigController {
    private static final Map<String, Set<String>> VALUES = Map.of(
            "appearance.theme", Set.of("system", "light", "dark"),
            "appearance.density", Set.of("comfortable", "compact"));
    private final VersionedConfigStore store;
    public ConfigController(VersionedConfigStore store) { this.store = store; }

    @GetMapping("/history")
    public List<VersionedConfigStore.Revision> history() { return store.all(); }

    @GetMapping("/latest/{section}/{key}")
    public VersionedConfigStore.Revision latest(@PathVariable("section") String section, @PathVariable("key") String key) {
        if (!VALUES.containsKey(section + "." + key))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown preference");
        return store.latest(section, key).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Preference has no saved value"));
    }

    public record AppendRequest(String section, String key, String value, Boolean secret,
                                String note, Long expectedRevision) {
        @Override public String toString() { return "Preference change"; }
    }
    public record RestoreRequest(long sourceRevision, Long expectedRevision) {}

    @PostMapping("/append")
    public VersionedConfigStore.Revision append(@RequestBody AppendRequest request, Principal principal) {
        validate(request.section(), request.key(), request.value(), Boolean.TRUE.equals(request.secret()));
        synchronized (store) {
            checkRevision(request.expectedRevision());
            return store.append(request.section(), request.key(), request.value(), principal.getName(), false, request.note());
        }
    }

    @PostMapping("/restore")
    public VersionedConfigStore.Revision restore(@RequestBody RestoreRequest request, Principal principal) {
        synchronized (store) {
            checkRevision(request.expectedRevision());
            var source = store.all().stream().filter(entry -> entry.revision() == request.sourceRevision())
                    .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Revision not available"));
            validate(source.section(), source.key(), source.value(), source.secretReference());
            return store.append(source.section(), source.key(), source.value(), principal.getName(), false,
                    "Restored revision " + source.revision());
        }
    }

    private void checkRevision(Long expected) {
        if (expected == null || expected < 0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected revision required");
        List<VersionedConfigStore.Revision> history = store.all();
        long current = history.isEmpty() ? 0 : history.getLast().revision();
        if (current != expected)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Preferences changed; refresh before saving");
    }

    private static void validate(String section, String key, String value, boolean secret) {
        Set<String> allowed = VALUES.get(section + "." + key);
        if (secret || allowed == null || value == null || !allowed.contains(value))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown or invalid preference");
    }
}

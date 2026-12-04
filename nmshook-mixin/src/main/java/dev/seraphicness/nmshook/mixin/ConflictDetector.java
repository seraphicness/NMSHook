package dev.seraphicness.nmshook.mixin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Detects Mixins that compete for the same thing on one target class:
 * <ul>
 *   <li>more than one {@code @Overwrite} of the same method — only the first (by priority) runs</li>
 *   <li>more than one {@code @Redirect} of the same instruction — only one takes effect</li>
 *   <li>a {@code @Redirect} and a {@code @WrapOperation} of the same instruction — whichever is applied first
 *       replaces the instruction and the other one never fires</li>
 *   <li>{@code @WrapOperation}s of the same instruction with different ordinals — they cannot be chained</li>
 * </ul>
 * Wrappers of the same instruction with the same ordinal are chained and do not conflict.
 */
public final class ConflictDetector {

    public record Conflict(
            Class<?> targetClass,
            String methodName,
            List<MixinDefinition> conflictingMixins,
            String reason
    ) {
        public String describe() {
            return "%s#%s — %s (%s)".formatted(targetClass.getSimpleName(), methodName, reason,
                    String.join(", ", conflictingMixins.stream().map(x -> x.getMixinClass().getName()).toList()));
        }
    }

    private record Use(MixinDefinition mixin, MixinMethod method) {
    }

    /** @param definitions all Mixins registered on one target class */
    public List<Conflict> detect(List<MixinDefinition> definitions) {
        Map<String, List<MixinDefinition>> overwrites = new LinkedHashMap<>();
        Map<String, List<Use>> instructions = new LinkedHashMap<>();
        for (MixinDefinition d : definitions) {
            for (MixinMethod m : d.getMethods()) {
                switch (m.getType()) {
                    case OVERWRITE -> addOnce(overwrites, m.getTarget().key(), d);
                    case REDIRECT, WRAP_OPERATION -> instructions
                            .computeIfAbsent(m.getTarget().key() + " -> " + (m.isField() ? "field " : "")
                                    + m.getInvokeTarget(), k -> new ArrayList<>())
                            .add(new Use(d, m));
                    default -> { }
                }
            }
        }
        List<Conflict> conflicts = new ArrayList<>();
        overwrites.forEach((key, list) -> {
            if (list.size() > 1) {
                conflicts.add(new Conflict(list.getFirst().getTargetClass(), key, List.copyOf(list),
                        "Multiple @Overwrite on the same method; only the first by priority runs"));
            }
        });
        instructions.forEach((key, uses) -> {
            List<Use> redirects = uses.stream().filter(u -> u.method().getType() == MixinMethod.Type.REDIRECT).toList();
            List<Use> wraps = uses.stream().filter(u -> u.method().getType() == MixinMethod.Type.WRAP_OPERATION).toList();
            Set<Integer> wrapOrdinals = new LinkedHashSet<>();
            wraps.forEach(w -> wrapOrdinals.add(w.method().getOrdinal()));
            String reason = null;
            if (redirects.size() > 1) {
                reason = "Multiple @Redirect of the same instruction; only one takes effect (use @WrapOperation to chain)";
            } else if (!redirects.isEmpty() && !wraps.isEmpty()) {
                reason = "@Redirect and @WrapOperation of the same instruction; only one of them takes effect";
            } else if (wrapOrdinals.size() > 1) {
                reason = "@WrapOperation of the same instruction with different ordinals " + wrapOrdinals
                        + "; only wrappers with the same ordinal can be chained";
            }
            if (reason != null) {
                List<MixinDefinition> mixins = new ArrayList<>();
                uses.forEach(u -> {
                    if (!mixins.contains(u.mixin())) mixins.add(u.mixin());
                });
                conflicts.add(new Conflict(uses.getFirst().mixin().getTargetClass(), key, List.copyOf(mixins), reason));
            }
        });
        return conflicts;
    }

    private static void addOnce(Map<String, List<MixinDefinition>> map, String key, MixinDefinition d) {
        List<MixinDefinition> list = map.computeIfAbsent(key, k -> new ArrayList<>());
        if (!list.contains(d)) list.add(d);
    }
}

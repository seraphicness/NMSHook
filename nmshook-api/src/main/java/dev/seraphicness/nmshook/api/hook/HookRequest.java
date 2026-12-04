package dev.seraphicness.nmshook.api.hook;

import dev.seraphicness.nmshook.api.target.MethodSelector;

import java.util.function.Predicate;

/**
 * DTO for a lambda hook registration request.
 * Created by {@link dev.seraphicness.nmshook.api.HookBuilder} and
 * consumed by {@link dev.seraphicness.nmshook.api.NMSHookEngine}.
 *
 * @param filter only calls for which the filter returns true reach the listener; {@code null} = all calls
 */
public record HookRequest(
        Object owner,
        Class<?> target,
        MethodSelector method,
        HookPoint at,
        boolean cancellable,
        int priority,
        HookListener listener,
        Predicate<HookContext> filter
) {

    public HookRequest(Object owner, Class<?> target, MethodSelector method, HookPoint at, boolean cancellable,
                       int priority, HookListener listener) {
        this(owner, target, method, at, cancellable, priority, listener, null);
    }
}

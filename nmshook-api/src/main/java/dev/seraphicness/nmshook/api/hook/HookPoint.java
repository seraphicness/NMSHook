package dev.seraphicness.nmshook.api.hook;

/**
 * Injection point for lambda hooks.
 */
public enum HookPoint {

    /** Just before method entry. Can change arguments and (cancellable) skip the method. */
    BEFORE,

    /**
     * Immediately after a normal return. Can modify the return value. Does not run when the method throws
     * (use {@link #THROW} for that). The only point allowed on constructors ({@code method("<init>")}).
     */
    AFTER,

    /** Completely replaces the original method. Original code does not run. */
    REPLACE,

    /**
     * When the method throws. {@link HookContext#getThrown()} is the exception;
     * {@link HookContext#setThrown(Throwable)} replaces it; {@link HookContext#cancel()} (cancellable hooks)
     * swallows it and the method returns {@link HookContext#getReturnValue()} (default 0 / false / null).
     */
    THROW
}

package dev.seraphicness.nmshook.api.callback;

/**
 * The wrapped instruction of a {@link dev.seraphicness.nmshook.api.annotation.WrapOperation} handler:
 * calling it runs the next wrapper, or the original call / field access.
 *
 * @param <R> result type ({@code Void} for void calls and field writes)
 */
@FunctionalInterface
public interface Operation<R> {

    /**
     * Runs the wrapped instruction with these operands: the receiver (instance calls / instance fields),
     * then the call arguments (or the value to write).
     *
     * @throws IllegalArgumentException if the number of operands is wrong
     */
    R call(Object... operands);
}

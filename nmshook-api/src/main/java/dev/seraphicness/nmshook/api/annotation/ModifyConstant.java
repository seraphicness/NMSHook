package dev.seraphicness.nmshook.api.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Changes a constant used inside the target method (cooldowns, limits, multipliers...).
 *
 * <p>Handler signature: {@code T handler(T original)} where {@code T} is the constant's type
 * ({@code int}, {@code long}, {@code float}, {@code double} or {@code String}).
 * <pre>{@code
 * @ModifyConstant(method = "tick", constant = @Constant(intValue = 20))
 * private int fasterCooldown(int original) {
 *     return 10;
 * }
 * }</pre>
 * If the handler throws (or is disabled), the original constant is used.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ModifyConstant {

    /** Target method, optionally with descriptor. */
    String method();

    /** The constant to replace. */
    Constant constant();
}

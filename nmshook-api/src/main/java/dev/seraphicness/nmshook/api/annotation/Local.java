package dev.seraphicness.nmshook.api.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Captures a local variable of the target method into an {@code @Inject} handler parameter
 * (INVOKE and FIELD injection points only). Locals are read-only: use {@link ModifyVariable} to change one.
 * <pre>{@code
 * @Inject(method = "compute", at = @At(value = "INVOKE", target = "Lnmshooktest/Target;helper(I)I"))
 * private void log(CallbackInfo ci, @Local(index = 2) int y) { ... }
 * }</pre>
 * Parameters annotated with {@code @Local} must come after the {@code CallbackInfo} parameter.
 *
 * <p>{@code index} is the JVM local variable slot (0 = {@code this} for instance methods, parameters follow,
 * long/double take two slots). The parameter type must be the variable's type; if the slot holds no value of
 * that type at the injection point, the JVM rejects the transformed class and the registration fails with an
 * error (nothing is changed).
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface Local {

    /** Local variable slot. */
    int index();
}

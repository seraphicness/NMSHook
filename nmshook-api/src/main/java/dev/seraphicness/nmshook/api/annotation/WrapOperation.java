package dev.seraphicness.nmshook.api.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Wraps a call (or field access) inside the target method. Unlike {@link Redirect}, several wrappers —
 * from different plugins — can wrap the same instruction: each receives an
 * {@link dev.seraphicness.nmshook.api.callback.Operation} that runs the next wrapper, and the innermost one
 * runs the original instruction. Wrappers run in priority order (lowest value outermost).
 *
 * <p>Handler signature: the operands of the instruction (as for {@link Redirect}), followed by
 * {@code Operation<R>}:
 * <pre>{@code
 * @WrapOperation(method = "hurtServer", at = @At(value = "INVOKE",
 *         target = "Lnet/minecraft/world/entity/LivingEntity;actuallyHurt(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;F)V"))
 * private void log(LivingEntity self, ServerLevel level, DamageSource source, float amount, Operation<Void> original) {
 *     original.call(self, level, source, amount * 0.5f);   // may also skip the call, or call it twice
 * }
 * }</pre>
 * {@code Operation.call} takes the same operands (receiver first for an instance call).
 *
 * <p>If a wrapper throws (or is disabled), the next wrapper / the original runs with the unchanged operands.
 * Exceptions thrown by the original instruction propagate to the target method as usual.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface WrapOperation {

    /** Target (outer) method, optionally with descriptor. */
    String method();

    /** {@code @At(value = "INVOKE", target = ...)} or {@code @At(value = "FIELD", target = ...)}. */
    At at();
}

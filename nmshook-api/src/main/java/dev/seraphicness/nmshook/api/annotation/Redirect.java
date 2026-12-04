package dev.seraphicness.nmshook.api.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Replaces a method call inside the target method with a call to the handler.
 *
 * <p>Handler signature: {@code (receiver if the call is non-static, call arguments...) -> call return type}.
 * <pre>{@code
 * @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;discard()V"))
 * private void keepAlive(Entity entity) { // skip discard() }
 * }</pre>
 * If the handler throws (or is disabled), the original call is executed instead.
 *
 * <p>Field accesses can be redirected too, with {@code @At(value = "FIELD", target = "Lowner;name:Ltype;")}:
 * <ul>
 *   <li>read of an instance field: {@code T handler(Owner receiver)}; static field: {@code T handler()}</li>
 *   <li>write of an instance field: {@code void handler(Owner receiver, T value)}; static: {@code void handler(T value)}</li>
 * </ul>
 * Only one Redirect can apply to an instruction; use {@link WrapOperation} when several plugins may want
 * to change the same call.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Redirect {

    /** Target (outer) method, optionally with descriptor. */
    String method();

    /** {@code @At(value = "INVOKE", target = ...)} or {@code @At(value = "FIELD", target = ...)}. */
    At at();
}

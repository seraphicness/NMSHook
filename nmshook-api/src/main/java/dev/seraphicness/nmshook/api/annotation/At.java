package dev.seraphicness.nmshook.api.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Specifies an injection point.
 * <ul>
 *   <li>{@code HEAD} / {@code TAIL} (= {@code RETURN}) — for {@link Inject}</li>
 *   <li>{@code INVOKE} — at a method call inside the target method ({@link Inject}, {@link Redirect},
 *       {@link WrapOperation}); {@link #target()} names the call, e.g.
 *       {@code "Lnet/minecraft/world/entity/Entity;discard()V"}</li>
 *   <li>{@code FIELD} — at a field read or write inside the target method ({@link Inject}, {@link Redirect},
 *       {@link WrapOperation}); {@link #target()} names the field, e.g.
 *       {@code "Lnet/minecraft/world/entity/Entity;invulnerableTime:I"}, and {@link #opcode()} optionally
 *       restricts it to reads or writes</li>
 *   <li>{@code LOAD} / {@code STORE} — reads / writes of a local variable ({@link ModifyVariable})</li>
 *   <li>{@code RETURN} — return instructions ({@link ModifyReturnValue})</li>
 * </ul>
 */
@Target({})
@Retention(RetentionPolicy.RUNTIME)
public @interface At {

    String HEAD = "HEAD";
    String TAIL = "TAIL";
    String INVOKE = "INVOKE";
    String FIELD = "FIELD";
    String RETURN = "RETURN";
    String LOAD = "LOAD";
    String STORE = "STORE";

    /** Where to inject, relative to the matched instruction (INVOKE only). */
    enum Shift { BEFORE, AFTER }

    /** Injection point identifier. */
    String value();

    /**
     * Call to match when using INVOKE: {@code "Lowner/Class;name(desc)ret"} or {@code "Lowner/Class;name"}
     * (any descriptor). Dotted class names are accepted.
     */
    String target() default "";

    /** Which occurrence to use (0-based). -1 means all. */
    int ordinal() default -1;

    /** INVOKE / FIELD: inject before or after the instruction. */
    Shift shift() default Shift.BEFORE;

    /**
     * FIELD only: the field instruction to match — {@link #GETFIELD}, {@link #PUTFIELD}, {@link #GETSTATIC} or
     * {@link #PUTSTATIC} (the JVM opcodes, as in Mixin). -1 = any access for {@code @Inject}; for
     * {@code @Redirect} / {@code @WrapOperation} it is inferred from the handler (void = write, otherwise read).
     */
    int opcode() default -1;

    int GETSTATIC = 178;
    int PUTSTATIC = 179;
    int GETFIELD = 180;
    int PUTFIELD = 181;
}

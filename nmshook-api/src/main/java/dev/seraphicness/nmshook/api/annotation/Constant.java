package dev.seraphicness.nmshook.api.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Selects a constant for {@link ModifyConstant}. Set exactly one of the values:
 * {@code @Constant(intValue = 20)}, {@code @Constant(floatValue = 0.5f)}, {@code @Constant(stringValue = "...")}.
 *
 * <p>Matched instructions: {@code ICONST_*}, {@code BIPUSH}, {@code SIPUSH}, {@code LCONST_*}, {@code FCONST_*},
 * {@code DCONST_*} and {@code LDC}. Note that {@code int} 0 / 1 also match {@code false} / {@code true}
 * ({@code boolean}s are ints in bytecode), and comparisons against zero ({@code if (x > 0)}) use no constant
 * at all — use {@code ordinal} and check the target with {@code javap -c}.
 */
@Target({})
@Retention(RetentionPolicy.RUNTIME)
public @interface Constant {

    int[] intValue() default {};

    long[] longValue() default {};

    float[] floatValue() default {};

    double[] doubleValue() default {};

    String[] stringValue() default {};

    /** Which occurrence of the constant (0-based); -1 = all. */
    int ordinal() default -1;
}

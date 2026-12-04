package dev.seraphicness.nmshook.hook;

import java.util.Arrays;

/** Compact, exception-safe value formatting for {@code /nmshook trace}. */
final class Trace {

    private static final int MAX = 120;

    private Trace() {
    }

    static String format(Object value) {
        if (value instanceof Object[] array) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < array.length; i++) {
                if (i > 0) sb.append(", ");
                sb.append(one(array[i]));
            }
            return sb.append(']').toString();
        }
        return one(value);
    }

    private static String one(Object value) {
        if (value == null) return "null";
        String s;
        try {
            s = value.getClass().isArray() ? arrayString(value) : String.valueOf(value);
        } catch (Throwable t) {
            s = value.getClass().getSimpleName() + "@" + Integer.toHexString(System.identityHashCode(value));
        }
        if (s.length() > MAX) s = s.substring(0, MAX) + "…";
        return value instanceof String ? '"' + s + '"' : s;
    }

    private static String arrayString(Object array) {
        if (array instanceof int[] a) return Arrays.toString(a);
        if (array instanceof long[] a) return Arrays.toString(a);
        if (array instanceof double[] a) return Arrays.toString(a);
        if (array instanceof float[] a) return Arrays.toString(a);
        if (array instanceof byte[] a) return Arrays.toString(a);
        if (array instanceof short[] a) return Arrays.toString(a);
        if (array instanceof char[] a) return Arrays.toString(a);
        if (array instanceof boolean[] a) return Arrays.toString(a);
        return Arrays.deepToString((Object[]) array);
    }
}

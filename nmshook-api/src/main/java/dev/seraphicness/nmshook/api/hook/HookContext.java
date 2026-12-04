package dev.seraphicness.nmshook.api.hook;

/**
 * Context passed during lambda hook execution.
 * Provides access to the target instance, arguments, return value, and cancellation control.
 *
 * <p>The typed accessors ({@link #arg(int, Class)}, {@link #self(Class)}, {@link #returnValue(Class)})
 * check the type and fail with a clear message instead of an unchecked cast failing later:
 * <pre>{@code
 * float damage = ctx.arg(2, float.class);
 * ServerPlayer player = ctx.self(ServerPlayer.class);
 * }</pre>
 */
public interface HookContext {

    /** The {@code this} instance of the hooked method. Null if static. */
    Object getInstance();

    /** The argument array of the original method. */
    Object[] getArgs();

    /** Returns the argument at the specified index, cast to the desired type (unchecked). */
    @SuppressWarnings("unchecked")
    default <T> T getArg(int index) {
        return (T) getArgs()[index];
    }

    /**
     * Returns the argument at {@code index}, checked against {@code type}. Primitive types are accepted
     * ({@code ctx.arg(2, float.class)} returns a {@code Float} that unboxes to {@code float}).
     *
     * @throws ClassCastException if the argument is not of that type (or null for a primitive type)
     */
    default <T> T arg(int index, Class<T> type) {
        Object[] args = getArgs();
        if (index < 0 || index >= args.length) {
            throw new IndexOutOfBoundsException("Argument index " + index + " out of range for " + getMethodName()
                    + " (" + args.length + " arguments)");
        }
        return Checked.cast(args[index], type, "argument " + index + " of " + getMethodName());
    }

    /**
     * The {@code this} instance, checked against {@code type}.
     *
     * @throws ClassCastException if the instance is not a {@code type} (or the method is static)
     */
    default <T> T self(Class<T> type) {
        Object self = getInstance();
        if (self == null) throw new ClassCastException(getMethodName() + " is static: there is no instance");
        return Checked.cast(self, type, "instance of " + getMethodName());
    }

    /** The current return value, checked against {@code type} (AFTER / REPLACE / THROW hooks). */
    default <T> T returnValue(Class<T> type) {
        return Checked.cast(getReturnValue(), type, "return value of " + getMethodName());
    }

    /** Replaces the argument at the specified index. */
    void setArg(int index, Object value);

    /**
     * Cancels the original method execution (BEFORE), or — in a {@link HookPoint#THROW} hook — swallows the
     * exception so the method returns {@link #getReturnValue()} instead. Only effective for cancellable hooks.
     */
    void cancel();

    boolean isCancelled();

    /** Overrides the return value. Used in AFTER, REPLACE or (with {@link #cancel()}) THROW hooks. */
    void setReturnValue(Object value);

    Object getReturnValue();

    /** {@link HookPoint#THROW} hooks: the exception thrown by the method; null elsewhere. */
    default Throwable getThrown() {
        return null;
    }

    /** {@link HookPoint#THROW} hooks: replaces the exception the method throws (must not be null). */
    default void setThrown(Throwable thrown) {
        throw new UnsupportedOperationException("setThrown is only available in THROW hooks");
    }

    String getMethodName();

    Class<?> getTargetClass();

    /** Type check helper for the typed accessors. */
    final class Checked {
        private Checked() {
        }

        @SuppressWarnings("unchecked")
        static <T> T cast(Object value, Class<T> type, String what) {
            if (value == null) {
                if (type.isPrimitive()) throw new ClassCastException(what + " is null, expected " + type.getName());
                return null;
            }
            Class<?> boxed = box(type);
            if (!boxed.isInstance(value)) {
                throw new ClassCastException(what + " is " + value.getClass().getName() + ", expected " + type.getName());
            }
            return (T) value;
        }

        private static Class<?> box(Class<?> type) {
            if (!type.isPrimitive()) return type;
            if (type == int.class) return Integer.class;
            if (type == long.class) return Long.class;
            if (type == float.class) return Float.class;
            if (type == double.class) return Double.class;
            if (type == boolean.class) return Boolean.class;
            if (type == byte.class) return Byte.class;
            if (type == short.class) return Short.class;
            if (type == char.class) return Character.class;
            return Void.class;
        }
    }
}

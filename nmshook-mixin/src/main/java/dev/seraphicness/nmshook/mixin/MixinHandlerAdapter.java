package dev.seraphicness.nmshook.mixin;

import dev.seraphicness.nmshook.api.callback.CallbackInfo;
import dev.seraphicness.nmshook.api.callback.CallbackInfoReturnable;
import dev.seraphicness.nmshook.api.hook.HookListener;
import dev.seraphicness.nmshook.hook.PointHandler;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.ClassFileVersion;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.implementation.InvocationHandlerAdapter;
import net.bytebuddy.matcher.ElementMatchers;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Turns the handler methods of one Mixin registration into hook listeners / point handlers.
 *
 * <ul>
 *   <li>Each thread gets its own Mixin instance (Folia: regions tick on different threads).</li>
 *   <li>{@code @Shadow} fields are copied from the target instance before the handler and written back after
 *       (through getter/setter {@link MethodHandle}s).</li>
 *   <li>Abstract {@code @Shadow} methods are implemented by forwarding to the current target instance.</li>
 *   <li>Handlers and shadow methods are called through pre-built {@link MethodHandle}s, not reflection.</li>
 *   <li>Exceptions thrown by handlers propagate to the executor (failure counting / circuit breaker).</li>
 * </ul>
 */
public final class MixinHandlerAdapter {

    private static final Logger LOGGER = Logger.getLogger(MixinHandlerAdapter.class.getName());
    private static final Object[] NO_ARGS = new Object[0];
    /** Uniform shape of every handler invoker: {@code (Object mixinInstanceOrNull, Object[] args) -> Object}. */
    private static final MethodType INVOKER_TYPE = MethodType.methodType(Object.class, Object.class, Object[].class);

    private final MixinDefinition definition;
    private final List<ShadowBinder.ShadowBinding> shadowBindings;
    private final Map<Method, ShadowBinder.ShadowMethod> shadowMethods;
    private final Class<?> concreteClass;
    private final ThreadLocal<Object> mixinInstances;
    private final ThreadLocal<Object> currentTarget = new ThreadLocal<>();

    public MixinHandlerAdapter(MixinDefinition definition) {
        this.definition = definition;
        Class<?> mixinClass = definition.getMixinClass();
        this.shadowBindings = ShadowBinder.analyze(mixinClass, definition.getTargetClass());
        this.shadowMethods = ShadowBinder.analyzeMethods(mixinClass, definition.getTargetClass());
        this.concreteClass = concreteClass(mixinClass);
        Object first = newInstance(); // fail fast at registration if it cannot be instantiated
        this.mixinInstances = ThreadLocal.withInitial(this::newInstance);
        this.mixinInstances.set(first);
    }

    private Class<?> concreteClass(Class<?> mixinClass) {
        if (!Modifier.isAbstract(mixinClass.getModifiers())) return mixinClass;
        InvocationHandler forward = (proxy, method, args) -> {
            ShadowBinder.ShadowMethod target = shadowMethods.get(method);
            if (target == null) {
                throw new AbstractMethodError(method + " is abstract and not annotated with @Shadow");
            }
            Object self = target.isStatic() ? null : currentTarget.get();
            if (self == null && !target.isStatic()) {
                throw new IllegalStateException("@Shadow method " + method.getName()
                        + " called outside of a hook on an instance method");
            }
            // local variable: a conditional expression would be typed Object at a signature-polymorphic call
            Object[] operands = args == null ? NO_ARGS : args;
            return (Object) target.invoker().invokeExact(self, operands);
        };
        return new ByteBuddy(ClassFileVersion.ofThisVm(ClassFileVersion.JAVA_V25))
                .subclass(mixinClass)
                .name(mixinClass.getName() + "$NMSHookImpl")
                .method(ElementMatchers.isAbstract())
                .intercept(InvocationHandlerAdapter.of(forward))
                .make()
                // same ClassLoader and package as the Mixin, so package-private @Shadow methods can be implemented
                .load(mixinClass.getClassLoader(), sameLoaderStrategy(mixinClass))
                .getLoaded();
    }

    private static ClassLoadingStrategy<ClassLoader> sameLoaderStrategy(Class<?> mixinClass) {
        try {
            return ClassLoadingStrategy.UsingLookup.of(
                    java.lang.invoke.MethodHandles.privateLookupIn(mixinClass, java.lang.invoke.MethodHandles.lookup()));
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException("Cannot define the implementation of abstract Mixin "
                    + mixinClass.getName() + " (package not open to NMSHook)", e);
        }
    }

    private Object newInstance() {
        try {
            var ctor = concreteClass.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("Cannot instantiate Mixin " + definition.getMixinClass().getName()
                    + ". Mixin classes need a no-arg constructor.", e);
        }
    }

    // ---------------------------------------------------------------- method advice (HEAD/TAIL/Overwrite/ModifyArg)

    public HookListener toListener(MixinMethod mixinMethod) {
        return switch (mixinMethod.getType()) {
            case INJECT_HEAD, INJECT_TAIL -> injectListener(mixinMethod);
            case OVERWRITE -> overwriteListener(mixinMethod);
            case MODIFY_ARG -> modifyArgListener(mixinMethod);
            default -> throw new IllegalArgumentException(mixinMethod.getType() + " is a point, use toPointHandler");
        };
    }

    private HookListener injectListener(MixinMethod mixinMethod) {
        Handler handler = accessible(mixinMethod.getHandlerMethod());
        int paramCount = handler.parameterCount();
        boolean returnable = CallbackInfoReturnable.class.isAssignableFrom(handler.parameterTypes()[paramCount - 1]);
        return ctx -> {
            Object[] handlerArgs = mapArguments(ctx.getArgs(), paramCount);
            CallbackInfo ci = returnable ? new CallbackInfoReturnable<>(ctx.getReturnValue()) : new CallbackInfo();
            handlerArgs[paramCount - 1] = ci;
            invoke(handler, ctx.getInstance(), handlerArgs);
            if (ci instanceof CallbackInfoReturnable<?> cir) ctx.setReturnValue(cir.getReturnValue());
            if (ci.isCancelled()) ctx.cancel();
        };
    }

    private HookListener overwriteListener(MixinMethod mixinMethod) {
        Handler handler = accessible(mixinMethod.getHandlerMethod());
        return ctx -> ctx.setReturnValue(invoke(handler, ctx.getInstance(), ctx.getArgs().clone()));
    }

    private HookListener modifyArgListener(MixinMethod mixinMethod) {
        Handler handler = accessible(mixinMethod.getHandlerMethod());
        int argIndex = mixinMethod.getArgIndex();
        return ctx -> ctx.setArg(argIndex, invoke(handler, ctx.getInstance(), new Object[]{ctx.getArgs()[argIndex]}));
    }

    // ---------------------------------------------------------------- instruction points

    /**
     * Operand layouts (the outer method's {@code this} is appended when it is an instance method):
     * <ul>
     *   <li>INVOKE/FIELD inject: {@code [outer args..., captured locals..., this?]} → {@code null}, or
     *       {@code Object[]{ret}} when cancelled</li>
     *   <li>Redirect: {@code [receiver?, call args or field value..., this?]} → call / field read result</li>
     *   <li>WrapOperation: {@code [receiver?, call args or field value..., Operation, this?]} → result</li>
     *   <li>ModifyVariable / ModifyReturnValue / ModifyConstant: {@code [value, this?]} → new value</li>
     * </ul>
     *
     * @param outerStatic whether the hooked (outer) method is static
     */
    public PointHandler toPointHandler(MixinMethod mixinMethod, boolean outerStatic) {
        Handler handler = accessible(mixinMethod.getHandlerMethod());
        int selfSlots = outerStatic ? 0 : 1;
        return switch (mixinMethod.getType()) {
            case INJECT_INVOKE -> {
                int paramCount = handler.parameterCount();
                int ciIndex = mixinMethod.callbackIndex();
                int localCount = paramCount - ciIndex - 1;
                boolean returnable = CallbackInfoReturnable.class.isAssignableFrom(handler.parameterTypes()[ciIndex]);
                boolean cancellable = mixinMethod.isCancellable();
                yield ops -> {
                    Object self = outerStatic ? null : ops[ops.length - 1];
                    int outerArgCount = ops.length - selfSlots - localCount;
                    Object[] handlerArgs = new Object[paramCount];
                    System.arraycopy(ops, 0, handlerArgs, 0, Math.min(ciIndex, outerArgCount));
                    CallbackInfo ci = returnable ? new CallbackInfoReturnable<>(null) : new CallbackInfo();
                    handlerArgs[ciIndex] = ci;
                    System.arraycopy(ops, outerArgCount, handlerArgs, ciIndex + 1, localCount);
                    invoke(handler, self, handlerArgs);
                    if (cancellable && ci.isCancelled()) {
                        Object ret = ci instanceof CallbackInfoReturnable<?> cir ? cir.getReturnValue() : null;
                        return new Object[]{ret};
                    }
                    return null;
                };
            }
            case REDIRECT, WRAP_OPERATION -> ops -> {
                Object self = outerStatic ? null : ops[ops.length - 1];
                return invoke(handler, self, Arrays.copyOf(ops, ops.length - selfSlots));
            };
            case MODIFY_VARIABLE, MODIFY_RETURN_VALUE, MODIFY_CONSTANT -> ops -> {
                Object self = outerStatic ? null : ops[ops.length - 1];
                return invoke(handler, self, new Object[]{ops[0]});
            };
            default -> throw new IllegalArgumentException(mixinMethod.getType() + " is not a point, use toListener");
        };
    }

    // ---------------------------------------------------------------- helpers

    private static Object[] mapArguments(Object[] targetArgs, int handlerParamCount) {
        Object[] handlerArgs = new Object[handlerParamCount];
        System.arraycopy(targetArgs, 0, handlerArgs, 0, Math.min(handlerParamCount - 1, targetArgs.length));
        return handlerArgs;
    }

    /** A handler method with its pre-built invoker. */
    private record Handler(Method method, MethodHandle invoker, boolean isStatic) {
        int parameterCount() {
            return method.getParameterCount();
        }

        Class<?>[] parameterTypes() {
            return method.getParameterTypes();
        }
    }

    private static Handler accessible(Method m) {
        m.setAccessible(true);
        try {
            MethodHandle mh = MethodHandles.lookup().unreflect(m);
            boolean isStatic = Modifier.isStatic(m.getModifiers());
            if (isStatic) mh = MethodHandles.dropArguments(mh, 0, Object.class);
            mh = mh.asSpreader(Object[].class, m.getParameterCount()).asType(INVOKER_TYPE);
            return new Handler(m, mh, isStatic);
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException("Cannot access handler " + m, e);
        }
    }

    /** Invokes a handler with @Shadow binding; the handler's own exception propagates unchanged. */
    private Object invoke(Handler handler, Object target, Object[] args) {
        Object instance = handler.isStatic() ? null : mixinInstances.get();
        Object previousTarget = currentTarget.get();
        currentTarget.set(target);
        bindShadows(instance, target);
        try {
            return (Object) handler.invoker().invokeExact(instance, args);
        } catch (Throwable t) {
            throw sneaky(t);
        } finally {
            writeBackShadows(instance, target);
            if (previousTarget == null) currentTarget.remove();
            else currentTarget.set(previousTarget);
        }
    }

    private void bindShadows(Object instance, Object target) {
        if (instance == null || target == null || shadowBindings.isEmpty()) return;
        for (var binding : shadowBindings) {
            try {
                binding.mixinSetter().invokeExact(instance, (Object) binding.targetGetter().invokeExact(target));
            } catch (Throwable e) {
                LOGGER.log(Level.FINE, "@Shadow read failed: " + binding.mixinField().getName(), e);
            }
        }
    }

    private void writeBackShadows(Object instance, Object target) {
        if (instance == null || target == null || shadowBindings.isEmpty()) return;
        for (var binding : shadowBindings) {
            if (!binding.writable()) continue;
            try {
                binding.targetSetter().invokeExact(target, (Object) binding.mixinGetter().invokeExact(instance));
            } catch (Throwable e) {
                LOGGER.log(Level.FINE, "@Shadow write-back failed: " + binding.mixinField().getName(), e);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException sneaky(Throwable t) throws T {
        throw (T) t;
    }
}

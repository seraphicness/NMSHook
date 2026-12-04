package dev.seraphicness.nmshook.mixin;

import dev.seraphicness.nmshook.api.annotation.At;
import dev.seraphicness.nmshook.api.annotation.Constant;
import dev.seraphicness.nmshook.api.annotation.Inject;
import dev.seraphicness.nmshook.api.annotation.Local;
import dev.seraphicness.nmshook.api.annotation.ModifyConstant;
import dev.seraphicness.nmshook.api.annotation.ModifyArg;
import dev.seraphicness.nmshook.api.annotation.ModifyReturnValue;
import dev.seraphicness.nmshook.api.annotation.ModifyVariable;
import dev.seraphicness.nmshook.api.annotation.NMSMixin;
import dev.seraphicness.nmshook.api.annotation.Overwrite;
import dev.seraphicness.nmshook.api.annotation.Redirect;
import dev.seraphicness.nmshook.api.annotation.WrapOperation;
import dev.seraphicness.nmshook.api.callback.CallbackInfo;
import dev.seraphicness.nmshook.api.callback.Operation;
import dev.seraphicness.nmshook.api.target.HookTargetException;
import dev.seraphicness.nmshook.api.target.MethodSelector;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Parses @NMSMixin classes into {@link MixinDefinition}s and checks handler signatures.
 * Target existence is checked later by the engine (it needs the target class and bytecode).
 */
public final class AnnotationParser {

    private static final List<Class<? extends Annotation>> HANDLER_ANNOTATIONS = List.of(
            Inject.class, Overwrite.class, ModifyArg.class, Redirect.class, ModifyVariable.class,
            ModifyReturnValue.class, ModifyConstant.class, WrapOperation.class);

    public MixinDefinition parse(Class<?> mixinClass) {
        return parse(mixinClass, null);
    }

    public MixinDefinition parse(Class<?> mixinClass, Object owner) {
        NMSMixin nmsMixin = mixinClass.getAnnotation(NMSMixin.class);
        if (nmsMixin == null) {
            throw new IllegalArgumentException(mixinClass.getName() + " is missing the @NMSMixin annotation.");
        }
        List<MixinMethod> methods = new ArrayList<>();
        for (Method method : mixinClass.getDeclaredMethods()) {
            MixinMethod parsed = parseMethod(method);
            if (parsed != null) methods.add(parsed);
        }
        if (methods.isEmpty()) {
            throw new IllegalArgumentException(mixinClass.getName() + " declares no handler methods "
                    + "(@Inject, @Overwrite, @ModifyArg, @Redirect, @ModifyVariable, @ModifyReturnValue, "
                    + "@ModifyConstant, @WrapOperation).");
        }
        return new MixinDefinition(owner, mixinClass, nmsMixin.target(), nmsMixin.priority(), methods);
    }

    private MixinMethod parseMethod(Method method) {
        List<Annotation> found = HANDLER_ANNOTATIONS.stream()
                .<Annotation>map(method::getAnnotation)
                .filter(a -> a != null)
                .toList();
        if (found.isEmpty()) return null;
        if (found.size() > 1) {
            throw fail(method, "has more than one handler annotation: " + found.stream()
                    .map(a -> "@" + a.annotationType().getSimpleName()).toList());
        }
        Annotation a = found.getFirst();
        if (a instanceof Inject inject) return parseInject(method, inject);
        if (a instanceof Overwrite overwrite) return parseOverwrite(method, overwrite);
        if (a instanceof ModifyArg modifyArg) return parseModifyArg(method, modifyArg);
        if (a instanceof Redirect redirect) return parseRedirect(method, redirect);
        if (a instanceof ModifyVariable modifyVariable) return parseModifyVariable(method, modifyVariable);
        if (a instanceof ModifyConstant modifyConstant) return parseModifyConstant(method, modifyConstant);
        if (a instanceof WrapOperation wrap) return parseWrapOperation(method, wrap);
        return parseModifyReturnValue(method, (ModifyReturnValue) a);
    }

    private MixinMethod parseInject(Method method, Inject inject) {
        Class<?>[] params = method.getParameterTypes();
        Parameter[] parameters = method.getParameters();
        int ci = -1;
        for (int i = 0; i < params.length; i++) {
            if (CallbackInfo.class.isAssignableFrom(params[i])) {
                ci = i;
                break;
            }
        }
        if (ci < 0) {
            throw fail(method, "@Inject handlers must take CallbackInfo (or CallbackInfoReturnable) after the target's "
                    + "parameters (followed only by @Local parameters)");
        }
        int[] locals = new int[params.length - ci - 1];
        for (int i = ci + 1; i < params.length; i++) {
            Local local = parameters[i].getAnnotation(Local.class);
            if (local == null) {
                throw fail(method, "parameter " + i + " (" + params[i].getSimpleName() + ") comes after the CallbackInfo "
                        + "and must be annotated with @Local(index = ...)");
            }
            if (local.index() < 0) throw fail(method, "@Local index must be >= 0");
            locals[i - ci - 1] = local.index();
        }
        for (int i = 0; i < ci; i++) {
            if (parameters[i].isAnnotationPresent(Local.class)) {
                throw fail(method, "@Local parameters must come after the CallbackInfo");
            }
        }
        MethodSelector selector = MethodSelector.parse(inject.method());
        if (!selector.hasDescriptor() && ci > 0) {
            // handler declares the target's parameters: use them to pick the overload
            selector = MethodSelector.of(selector.name(), Arrays.copyOf(params, ci));
        }
        At at = inject.at();
        if (locals.length > 0 && !At.INVOKE.equals(at.value()) && !At.FIELD.equals(at.value())) {
            throw fail(method, "@Local is only supported with @At(\"INVOKE\") and @At(\"FIELD\")");
        }
        if (selector.isConstructor() && !At.TAIL.equals(at.value()) && !At.RETURN.equals(at.value())) {
            throw fail(method, "constructors (<init>) only support @At(\"TAIL\"): before the super constructor "
                    + "call the instance does not exist yet");
        }
        return switch (at.value()) {
            case At.HEAD -> MixinMethod.method(method, MixinMethod.Type.INJECT_HEAD, selector, inject.cancellable(), -1);
            case At.TAIL, At.RETURN -> MixinMethod.method(method, MixinMethod.Type.INJECT_TAIL, selector, false, -1);
            case At.INVOKE -> {
                requireTarget(method, at);
                yield MixinMethod.invoke(method, MixinMethod.Type.INJECT_INVOKE, selector, inject.cancellable(),
                        at.target(), at.shift() == At.Shift.AFTER, at.ordinal()).withLocals(locals);
            }
            case At.FIELD -> {
                requireFieldTarget(method, at);
                int opcode = at.opcode();
                if (opcode != -1 && (opcode < At.GETSTATIC || opcode > At.PUTFIELD)) {
                    throw fail(method, "@At(\"FIELD\") opcode must be GETFIELD, PUTFIELD, GETSTATIC, PUTSTATIC or -1");
                }
                yield MixinMethod.field(method, MixinMethod.Type.INJECT_INVOKE, selector, inject.cancellable(),
                        at.target(), opcode, at.shift() == At.Shift.AFTER, at.ordinal()).withLocals(locals);
            }
            default -> throw fail(method, "@Inject does not support @At(\"" + at.value()
                    + "\"); use HEAD, TAIL, RETURN, INVOKE or FIELD");
        };
    }

    private MixinMethod parseOverwrite(Method method, Overwrite overwrite) {
        String name = overwrite.method().isEmpty() ? method.getName() : overwrite.method();
        return MixinMethod.method(method, MixinMethod.Type.OVERWRITE,
                new MethodSelector(name, MethodSelector.descriptorOf(method)), false, -1);
    }

    private MixinMethod parseModifyArg(Method method, ModifyArg modifyArg) {
        requireUnary(method, "@ModifyArg");
        if (modifyArg.index() < 0) throw fail(method, "@ModifyArg index must be >= 0");
        return MixinMethod.method(method, MixinMethod.Type.MODIFY_ARG, MethodSelector.parse(modifyArg.method()),
                false, modifyArg.index());
    }

    private MixinMethod parseRedirect(Method method, Redirect redirect) {
        At at = redirect.at();
        MethodSelector selector = MethodSelector.parse(redirect.method());
        if (At.FIELD.equals(at.value())) {
            requireFieldTarget(method, at);
            int opcode = fieldOpcode(method, at, method.getParameterCount(), "@Redirect");
            return MixinMethod.field(method, MixinMethod.Type.REDIRECT, selector, false, at.target(), opcode, false,
                    at.ordinal());
        }
        if (!At.INVOKE.equals(at.value())) {
            throw fail(method, "@Redirect requires @At(value = \"INVOKE\" or \"FIELD\", target = ...)");
        }
        requireTarget(method, at);
        return MixinMethod.invoke(method, MixinMethod.Type.REDIRECT, selector, false, at.target(), false, at.ordinal());
    }

    private MixinMethod parseWrapOperation(Method method, WrapOperation wrap) {
        At at = wrap.at();
        Class<?>[] params = method.getParameterTypes();
        if (params.length == 0 || params[params.length - 1] != Operation.class) {
            throw fail(method, "@WrapOperation handlers must take Operation<R> as the last parameter");
        }
        MethodSelector selector = MethodSelector.parse(wrap.method());
        if (At.FIELD.equals(at.value())) {
            requireFieldTarget(method, at);
            int opcode = fieldOpcode(method, at, params.length - 1, "@WrapOperation");
            return MixinMethod.field(method, MixinMethod.Type.WRAP_OPERATION, selector, false, at.target(), opcode,
                    false, at.ordinal());
        }
        if (!At.INVOKE.equals(at.value())) {
            throw fail(method, "@WrapOperation requires @At(value = \"INVOKE\" or \"FIELD\", target = ...)");
        }
        requireTarget(method, at);
        return MixinMethod.invoke(method, MixinMethod.Type.WRAP_OPERATION, selector, false, at.target(), false,
                at.ordinal());
    }

    /**
     * Field opcode for Redirect / WrapOperation: explicit {@code opcode}, otherwise inferred from the handler
     * (void = write; operand count tells instance from static).
     */
    private int fieldOpcode(Method method, At at, int operands, String annotation) {
        boolean write = method.getReturnType() == void.class;
        int opcode = at.opcode();
        if (opcode == -1) {
            opcode = write ? (operands == 2 ? At.PUTFIELD : At.PUTSTATIC) : (operands == 1 ? At.GETFIELD : At.GETSTATIC);
        }
        int expected = switch (opcode) {
            case At.GETSTATIC -> 0;
            case At.GETFIELD, At.PUTSTATIC -> 1;
            case At.PUTFIELD -> 2;
            default -> throw fail(method, "@At(\"FIELD\") opcode must be GETFIELD, PUTFIELD, GETSTATIC or PUTSTATIC");
        };
        boolean put = opcode == At.PUTFIELD || opcode == At.PUTSTATIC;
        if (put != write || operands != expected) {
            throw fail(method, annotation + " of a field " + (put ? "write" : "read") + " must look like "
                    + switch (opcode) {
                        case At.GETSTATIC -> "'T handler()'";
                        case At.GETFIELD -> "'T handler(Owner receiver)'";
                        case At.PUTSTATIC -> "'void handler(T value)'";
                        default -> "'void handler(Owner receiver, T value)'";
                    } + (annotation.equals("@WrapOperation") ? " followed by Operation<R>" : ""));
        }
        return opcode;
    }

    private MixinMethod parseModifyConstant(Method method, ModifyConstant modifyConstant) {
        requireUnary(method, "@ModifyConstant");
        Constant c = modifyConstant.constant();
        List<Object> values = new ArrayList<>();
        for (int v : c.intValue()) values.add(v);
        for (long v : c.longValue()) values.add(v);
        for (float v : c.floatValue()) values.add(v);
        for (double v : c.doubleValue()) values.add(v);
        values.addAll(Arrays.asList(c.stringValue()));
        if (values.size() != 1) {
            throw fail(method, "@Constant needs exactly one value (e.g. @Constant(intValue = 20)), found " + values.size());
        }
        Object value = values.getFirst();
        Class<?> expected = switch (value) {
            case Integer i -> int.class;
            case Long l -> long.class;
            case Float f -> float.class;
            case Double d -> double.class;
            default -> String.class;
        };
        if (method.getReturnType() != expected) {
            throw fail(method, "@ModifyConstant handler for " + expected.getSimpleName() + " constant " + value
                    + " must look like '" + expected.getSimpleName() + " handler(" + expected.getSimpleName() + " original)'");
        }
        return MixinMethod.constant(method, MethodSelector.parse(modifyConstant.method()), value, c.ordinal());
    }

    private MixinMethod parseModifyVariable(Method method, ModifyVariable modifyVariable) {
        requireUnary(method, "@ModifyVariable");
        At at = modifyVariable.at();
        boolean load = switch (at.value()) {
            case At.LOAD -> true;
            case At.STORE -> false;
            default -> throw fail(method, "@ModifyVariable supports @At(\"LOAD\") or @At(\"STORE\")");
        };
        if (modifyVariable.index() < 0) throw fail(method, "@ModifyVariable index must be >= 0");
        return MixinMethod.variable(method, MethodSelector.parse(modifyVariable.method()), modifyVariable.index(),
                load, at.ordinal());
    }

    private MixinMethod parseModifyReturnValue(Method method, ModifyReturnValue modifyReturnValue) {
        requireUnary(method, "@ModifyReturnValue");
        if (!At.RETURN.equals(modifyReturnValue.at().value())) {
            throw fail(method, "@ModifyReturnValue supports only @At(\"RETURN\")");
        }
        return MixinMethod.returnValue(method, MethodSelector.parse(modifyReturnValue.method()),
                modifyReturnValue.at().ordinal());
    }

    private void requireUnary(Method method, String annotation) {
        if (method.getParameterCount() != 1 || method.getReturnType() == void.class
                || method.getReturnType() != method.getParameterTypes()[0]) {
            throw fail(method, annotation + " handlers must look like 'T handler(T value)'");
        }
    }

    private void requireFieldTarget(Method method, At at) {
        if (at.target().isBlank()) {
            throw fail(method, "@At(\"FIELD\") requires target = \"Lowner/Class;field:Ltype;\"");
        }
    }

    private void requireTarget(Method method, At at) {
        if (at.target().isBlank()) {
            throw fail(method, "@At(\"INVOKE\") requires target = \"Lowner/Class;method(desc)ret\"");
        }
    }

    private static HookTargetException fail(Method method, String message) {
        return new HookTargetException(method.getDeclaringClass().getName() + "#" + method.getName() + ": " + message);
    }
}

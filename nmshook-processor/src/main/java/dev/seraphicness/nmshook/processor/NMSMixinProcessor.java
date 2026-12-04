package dev.seraphicness.nmshook.processor;

import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedOptions;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.tools.Diagnostic;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Compile-time checks for {@code @NMSMixin} classes, so a wrong method name or descriptor fails the build
 * instead of the plugin's {@code onEnable}.
 *
 * <p>Checked against the target class on the compile classpath (the paperweight dev bundle provides the
 * Mojang-named server classes):
 * <ul>
 *   <li>the target method exists and is declared in the target class (name alternatives {@code "a|b"}: at least
 *       one), the descriptor matches, constructors only with TAIL</li>
 *   <li>handler signatures: CallbackInfo placement and {@code @Local}, unary {@code Modify*} handlers,
 *       {@code @WrapOperation}'s {@code Operation} parameter, {@code @Overwrite} matching a method</li>
 *   <li>{@code @Shadow} fields and methods exist with compatible types</li>
 *   <li>INVOKE / FIELD targets: the owner class exists and has a method / field of that name and descriptor</li>
 * </ul>
 * What only the bytecode can tell (whether the call or constant actually occurs inside the method, local
 * variable slots) is still checked at registration.
 *
 * <p>Options: {@code -Anmshook.warnOnly=true} reports problems as warnings instead of errors.
 */
@SupportedOptions(NMSMixinProcessor.WARN_ONLY)
public final class NMSMixinProcessor extends AbstractProcessor {

    static final String WARN_ONLY = "nmshook.warnOnly";
    private static final String PKG = "dev.seraphicness.nmshook.api.annotation.";

    /** Created by javac through {@code META-INF/services/javax.annotation.processing.Processor}. */
    public NMSMixinProcessor() {
    }
    private static final String NMS_MIXIN = PKG + "NMSMixin";
    private static final String CALLBACK_INFO = "dev.seraphicness.nmshook.api.callback.CallbackInfo";
    private static final String OPERATION = "dev.seraphicness.nmshook.api.callback.Operation";

    @Override
    public Set<String> getSupportedAnnotationTypes() {
        return Set.of(NMS_MIXIN);
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(Set<? extends TypeElement> annotations, RoundEnvironment round) {
        TypeElement nmsMixin = processingEnv.getElementUtils().getTypeElement(NMS_MIXIN);
        if (nmsMixin == null) return false;
        for (Element e : round.getElementsAnnotatedWith(nmsMixin)) {
            if (e instanceof TypeElement mixin) checkMixin(mixin);
        }
        return false;
    }

    // ------------------------------------------------------------------ mixin

    private void checkMixin(TypeElement mixin) {
        AnnotationMirror ann = annotation(mixin, NMS_MIXIN);
        TypeMirror targetType = (TypeMirror) value(ann, "target");
        if (!(targetType instanceof DeclaredType dt) || !(dt.asElement() instanceof TypeElement target)) {
            error(mixin, ann, "@NMSMixin target is not a class");
            return;
        }
        if (!hasNoArgConstructor(mixin)) {
            error(mixin, ann, "Mixin classes need a no-arg constructor");
        }
        for (Element member : mixin.getEnclosedElements()) {
            if (member instanceof VariableElement field && annotation(field, PKG + "Shadow") != null) {
                checkShadowField(field, target);
            } else if (member instanceof ExecutableElement method && member.getKind() == ElementKind.METHOD) {
                if (annotation(method, PKG + "Shadow") != null) checkShadowMethod(method, target);
                checkHandler(method, target);
            }
        }
    }

    private boolean hasNoArgConstructor(TypeElement type) {
        List<ExecutableElement> ctors = ElementFilter.constructorsIn(type.getEnclosedElements());
        return ctors.isEmpty() || ctors.stream().anyMatch(c -> c.getParameters().isEmpty());
    }

    private void checkHandler(ExecutableElement method, TypeElement target) {
        List<String> kinds = List.of("Inject", "Overwrite", "ModifyArg", "Redirect", "ModifyVariable",
                "ModifyReturnValue", "ModifyConstant", "WrapOperation");
        List<AnnotationMirror> found = new ArrayList<>();
        for (String k : kinds) {
            AnnotationMirror a = annotation(method, PKG + k);
            if (a != null) found.add(a);
        }
        if (found.isEmpty()) return;
        if (found.size() > 1) {
            error(method, found.get(1), "has more than one handler annotation");
            return;
        }
        AnnotationMirror a = found.getFirst();
        String kind = ((TypeElement) a.getAnnotationType().asElement()).getSimpleName().toString();
        switch (kind) {
            case "Inject" -> checkInject(method, a, target);
            case "Overwrite" -> checkOverwrite(method, a, target);
            case "ModifyArg" -> {
                List<ExecutableElement> targets = resolve(method, a, target, string(a, "method"), false);
                requireUnary(method, a, "@ModifyArg");
                int index = (Integer) value(a, "index");
                for (ExecutableElement t : targets) {
                    if (index >= t.getParameters().size()) {
                        error(method, a, "@ModifyArg index " + index + " but " + pretty(t) + " has "
                                + t.getParameters().size() + " parameter(s)");
                    } else if (!sameErasure(t.getParameters().get(index).asType(), method.getReturnType())) {
                        error(method, a, "@ModifyArg handler type " + method.getReturnType() + " does not match parameter "
                                + index + " (" + t.getParameters().get(index).asType() + ") of " + pretty(t));
                    }
                }
            }
            case "ModifyVariable" -> {
                resolve(method, a, target, string(a, "method"), false);
                requireUnary(method, a, "@ModifyVariable");
            }
            case "ModifyReturnValue" -> {
                List<ExecutableElement> targets = resolve(method, a, target, string(a, "method"), false);
                requireUnary(method, a, "@ModifyReturnValue");
                for (ExecutableElement t : targets) {
                    if (!sameErasure(t.getReturnType(), method.getReturnType())) {
                        error(method, a, "@ModifyReturnValue handler type " + method.getReturnType()
                                + " does not match the return type of " + pretty(t));
                    }
                }
            }
            case "ModifyConstant" -> {
                resolve(method, a, target, string(a, "method"), false);
                requireUnary(method, a, "@ModifyConstant");
                checkConstant(method, a);
            }
            case "Redirect" -> {
                resolve(method, a, target, string(a, "method"), false);
                checkInstructionTarget(method, a, (AnnotationMirror) value(a, "at"), false);
            }
            case "WrapOperation" -> {
                resolve(method, a, target, string(a, "method"), false);
                List<? extends VariableElement> params = method.getParameters();
                if (params.isEmpty() || !erasedName(params.getLast().asType()).equals(OPERATION)) {
                    error(method, a, "@WrapOperation handlers must take Operation<R> as the last parameter");
                }
                checkInstructionTarget(method, a, (AnnotationMirror) value(a, "at"), true);
            }
            default -> { }
        }
    }

    private void checkInject(ExecutableElement method, AnnotationMirror a, TypeElement target) {
        List<? extends VariableElement> params = method.getParameters();
        int ci = -1;
        for (int i = 0; i < params.size(); i++) {
            if (isCallbackInfo(params.get(i).asType())) {
                ci = i;
                break;
            }
        }
        if (ci < 0) {
            error(method, a, "@Inject handlers must take CallbackInfo (or CallbackInfoReturnable)");
            return;
        }
        for (int i = ci + 1; i < params.size(); i++) {
            if (annotation(params.get(i), PKG + "Local") == null) {
                error(params.get(i), null, "parameters after the CallbackInfo must be annotated with @Local(index = ...)");
            }
        }
        AnnotationMirror at = (AnnotationMirror) value(a, "at");
        String point = string(at, "value");
        String spec = string(a, "method");
        boolean ctor = spec.equals("<init>") || spec.startsWith("<init>(");
        if (ctor && !point.equals("TAIL") && !point.equals("RETURN")) {
            error(method, a, "constructors (<init>) only support @At(\"TAIL\")");
        }
        if (ci < params.size() - 1 && !point.equals("INVOKE") && !point.equals("FIELD")) {
            error(method, a, "@Local is only supported with @At(\"INVOKE\") and @At(\"FIELD\")");
        }
        List<ExecutableElement> targets = resolve(method, a, target, spec, ctor);
        if (ci > 0 && !spec.contains("(")) {
            // declared parameters select the overload
            List<TypeMirror> declared = params.subList(0, ci).stream().map(VariableElement::asType)
                    .map(t -> (TypeMirror) t).toList();
            boolean any = targets.stream().anyMatch(t -> sameParams(t, declared));
            if (!targets.isEmpty() && !any) {
                error(method, a, "handler parameters before the CallbackInfo must match one of: "
                        + String.join(", ", targets.stream().map(NMSMixinProcessor::pretty).toList()));
            }
        }
        switch (point) {
            case "HEAD", "TAIL", "RETURN" -> { }
            case "INVOKE", "FIELD" -> checkInstructionTarget(method, a, at, false);
            default -> error(method, a, "@Inject does not support @At(\"" + point + "\")");
        }
    }

    private void checkOverwrite(ExecutableElement method, AnnotationMirror a, TypeElement target) {
        String name = string(a, "method");
        if (name.isEmpty()) name = method.getSimpleName().toString();
        List<TypeMirror> params = method.getParameters().stream().map(VariableElement::asType)
                .map(t -> (TypeMirror) t).toList();
        String finalName = name;
        boolean found = ElementFilter.methodsIn(target.getEnclosedElements()).stream()
                .anyMatch(m -> m.getSimpleName().contentEquals(finalName) && sameParams(m, params));
        if (!found) {
            error(method, a, "@Overwrite: " + target.getQualifiedName() + " declares no method " + name + "("
                    + String.join(", ", params.stream().map(this::simple).toList()) + ")" + suggestions(target, name));
        }
    }

    private void checkConstant(ExecutableElement method, AnnotationMirror a) {
        AnnotationMirror c = (AnnotationMirror) value(a, "constant");
        Map<String, String> types = Map.of("intValue", "int", "longValue", "long", "floatValue", "float",
                "doubleValue", "double", "stringValue", "java.lang.String");
        int count = 0;
        String type = null;
        for (var e : processingEnv.getElementUtils().getElementValuesWithDefaults(c).entrySet()) {
            String name = e.getKey().getSimpleName().toString();
            if (!types.containsKey(name)) continue;
            int n = ((List<?>) e.getValue().getValue()).size();
            count += n;
            if (n > 0) type = types.get(name);
        }
        if (count != 1) {
            error(method, a, "@Constant needs exactly one value (e.g. @Constant(intValue = 20)), found " + count);
        } else if (!erasedName(method.getReturnType()).equals(type)) {
            error(method, a, "@ModifyConstant handler for a " + type + " constant must look like '" + type
                    + " handler(" + type + " original)'");
        }
    }

    // ------------------------------------------------------------------ INVOKE / FIELD targets

    private void checkInstructionTarget(ExecutableElement method, AnnotationMirror a, AnnotationMirror at,
                                        boolean wrap) {
        String point = string(at, "value");
        String target = string(at, "target").trim();
        if (!point.equals("INVOKE") && !point.equals("FIELD")) {
            error(method, a, "requires @At(value = \"INVOKE\" or \"FIELD\", target = ...)");
            return;
        }
        int semi = target.indexOf(';');
        if (target.isEmpty() || semi < 0) {
            error(method, a, point.equals("INVOKE")
                    ? "@At(\"INVOKE\") requires target = \"Lowner/Class;method(desc)ret\""
                    : "@At(\"FIELD\") requires target = \"Lowner/Class;field:Ltype;\"");
            return;
        }
        String ownerName = target.substring(target.startsWith("L") ? 1 : 0, semi).replace('/', '.');
        TypeElement owner = typeByBinaryName(ownerName);
        if (owner == null) {
            warn(method, a, "class " + ownerName + " is not on the compile classpath; the target is checked at "
                    + "registration only");
            return;
        }
        String rest = target.substring(semi + 1);
        if (point.equals("INVOKE")) {
            int paren = rest.indexOf('(');
            String name = paren < 0 ? rest : rest.substring(0, paren);
            String desc = paren < 0 ? null : rest.substring(paren).replace('.', '/');
            List<String> found = new ArrayList<>();
            for (TypeElement c : hierarchy(owner)) {
                for (ExecutableElement m : ElementFilter.methodsIn(c.getEnclosedElements())) {
                    if (m.getSimpleName().contentEquals(name)) found.add(descriptor(m));
                }
            }
            if (found.isEmpty()) {
                error(method, a, ownerName + " has no method " + name + suggestions(owner, name));
            } else if (desc != null && found.stream().noneMatch(d -> desc.endsWith(")") ? d.startsWith(desc) : d.equals(desc))) {
                error(method, a, "no method " + ownerName + "." + name + desc + "; available: "
                        + String.join(", ", new LinkedHashSet<>(found)));
            }
        } else {
            int colon = rest.indexOf(':');
            String name = colon < 0 ? rest : rest.substring(0, colon);
            String desc = colon < 0 ? null : rest.substring(colon + 1).replace('.', '/');
            VariableElement field = null;
            for (TypeElement c : hierarchy(owner)) {
                for (VariableElement f : ElementFilter.fieldsIn(c.getEnclosedElements())) {
                    if (f.getSimpleName().contentEquals(name) && field == null) field = f;
                }
            }
            if (field == null) {
                error(method, a, ownerName + " has no field " + name);
            } else if (desc != null && !descriptor(field.asType()).equals(desc)) {
                error(method, a, "field " + ownerName + "." + name + " has type " + descriptor(field.asType())
                        + ", not " + desc);
            }
        }
    }

    // ------------------------------------------------------------------ @Shadow

    private void checkShadowField(VariableElement field, TypeElement target) {
        for (TypeElement c : hierarchy(target)) {
            for (VariableElement f : ElementFilter.fieldsIn(c.getEnclosedElements())) {
                if (!f.getSimpleName().contentEquals(field.getSimpleName())) continue;
                if (!processingEnv.getTypeUtils().isAssignable(types().erasure(f.asType()), types().erasure(field.asType()))) {
                    error(field, null, "@Shadow field has type " + field.asType() + " but " + c.getSimpleName() + "."
                            + f.getSimpleName() + " is " + f.asType());
                }
                return;
            }
        }
        error(field, null, "@Shadow field not found: " + field.getSimpleName() + " in " + target.getQualifiedName()
                + " or its superclasses");
    }

    private void checkShadowMethod(ExecutableElement method, TypeElement target) {
        if (!method.getModifiers().contains(Modifier.ABSTRACT)) {
            error(method, null, "@Shadow methods must be abstract");
            return;
        }
        List<TypeMirror> params = method.getParameters().stream().map(VariableElement::asType)
                .map(t -> (TypeMirror) t).toList();
        for (TypeElement c : hierarchy(target)) {
            for (ExecutableElement m : ElementFilter.methodsIn(c.getEnclosedElements())) {
                if (m.getSimpleName().contentEquals(method.getSimpleName()) && sameParams(m, params)) return;
            }
        }
        error(method, null, "@Shadow method not found: " + method.getSimpleName() + " in "
                + target.getQualifiedName() + " or its superclasses");
    }

    // ------------------------------------------------------------------ target method resolution

    /**
     * Resolves {@code spec} ({@code name}, {@code a|b}, {@code name(params)}, {@code name(params)ret},
     * {@code <init>}) on the target class; reports an error if nothing matches.
     */
    private List<ExecutableElement> resolve(ExecutableElement handler, AnnotationMirror a, TypeElement target,
                                            String spec, boolean allowConstructor) {
        String s = spec.trim();
        int paren = s.indexOf('(');
        String names = paren < 0 ? s : s.substring(0, paren);
        String desc = paren < 0 ? null : s.substring(paren).replace('.', '/');
        List<String> alternatives = List.of(names.split("\\|")).stream().map(String::trim)
                .filter(n -> !n.isEmpty()).toList();
        for (String name : alternatives) {
            List<ExecutableElement> candidates = new ArrayList<>();
            if (name.equals("<init>")) {
                if (!allowConstructor) {
                    error(handler, a, "constructors only support @Inject(method = \"<init>\", at = @At(\"TAIL\"))");
                    return List.of();
                }
                candidates.addAll(ElementFilter.constructorsIn(target.getEnclosedElements()));
            } else {
                for (ExecutableElement m : ElementFilter.methodsIn(target.getEnclosedElements())) {
                    if (m.getSimpleName().contentEquals(name)) candidates.add(m);
                }
            }
            List<ExecutableElement> matching = candidates.stream().filter(m -> desc == null
                    || (desc.endsWith(")") ? descriptor(m).startsWith(desc) : descriptor(m).equals(desc))).toList();
            if (!matching.isEmpty()) {
                for (ExecutableElement m : matching) {
                    if (m.getModifiers().contains(Modifier.ABSTRACT) || m.getModifiers().contains(Modifier.NATIVE)) {
                        error(handler, a, pretty(m) + " is abstract or native and cannot be hooked");
                    }
                }
                return matching;
            }
            if (!candidates.isEmpty()) {
                error(handler, a, "no overload of " + target.getSimpleName() + "#" + name + " matches " + desc
                        + ". Available: " + String.join(", ", candidates.stream()
                        .map(m -> name + descriptor(m)).toList()));
                return List.of();
            }
        }
        String first = alternatives.isEmpty() ? names : alternatives.getFirst();
        for (TypeElement c : hierarchy(target)) {
            if (c == target) continue;
            if (ElementFilter.methodsIn(c.getEnclosedElements()).stream().anyMatch(m -> m.getSimpleName().contentEquals(first))) {
                error(handler, a, target.getQualifiedName() + "#" + first + " is inherited from " + c.getQualifiedName()
                        + "; hook " + c.getSimpleName() + " instead (only declared methods can be instrumented)");
                return List.of();
            }
        }
        error(handler, a, target.getQualifiedName() + "#" + (alternatives.size() > 1 ? alternatives : first)
                + " does not exist" + suggestions(target, first));
        return List.of();
    }

    private String suggestions(TypeElement type, String name) {
        String lower = name.toLowerCase();
        Set<String> close = new LinkedHashSet<>();
        for (TypeElement c : hierarchy(type)) {
            for (ExecutableElement m : ElementFilter.methodsIn(c.getEnclosedElements())) {
                String n = m.getSimpleName().toString();
                String nl = n.toLowerCase();
                if (nl.contains(lower) || lower.contains(nl) || distance(lower, nl) <= Math.max(2, lower.length() / 3)) {
                    close.add(n);
                }
            }
        }
        return close.isEmpty() ? "" : ". Did you mean: " + String.join(", ", close.stream().limit(5).toList()) + "?";
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    // ------------------------------------------------------------------ type helpers

    private List<TypeElement> hierarchy(TypeElement type) {
        List<TypeElement> result = new ArrayList<>();
        for (TypeElement c = type; c != null; ) {
            result.add(c);
            TypeMirror sup = c.getSuperclass();
            c = sup instanceof DeclaredType d && d.asElement() instanceof TypeElement t ? t : null;
        }
        return result;
    }

    private TypeElement typeByBinaryName(String binaryName) {
        TypeElement t = processingEnv.getElementUtils().getTypeElement(binaryName.replace('$', '.'));
        if (t != null) return t;
        return processingEnv.getElementUtils().getTypeElement(binaryName);
    }

    private boolean sameParams(ExecutableElement m, List<TypeMirror> params) {
        if (m.getParameters().size() != params.size()) return false;
        for (int i = 0; i < params.size(); i++) {
            if (!sameErasure(m.getParameters().get(i).asType(), params.get(i))) return false;
        }
        return true;
    }

    private boolean sameErasure(TypeMirror a, TypeMirror b) {
        return types().isSameType(types().erasure(a), types().erasure(b));
    }

    private void requireUnary(ExecutableElement method, AnnotationMirror a, String annotation) {
        if (method.getParameters().size() != 1 || method.getReturnType().getKind() == TypeKind.VOID
                || !sameErasure(method.getReturnType(), method.getParameters().getFirst().asType())) {
            error(method, a, annotation + " handlers must look like 'T handler(T value)'");
        }
    }

    private boolean isCallbackInfo(TypeMirror type) {
        TypeElement ci = processingEnv.getElementUtils().getTypeElement(CALLBACK_INFO);
        return ci != null && types().isAssignable(types().erasure(type), types().erasure(ci.asType()));
    }

    private String descriptor(ExecutableElement m) {
        StringBuilder sb = new StringBuilder("(");
        for (VariableElement p : m.getParameters()) sb.append(descriptor(p.asType()));
        return sb.append(')').append(m.getKind() == ElementKind.CONSTRUCTOR ? "V" : descriptor(m.getReturnType()))
                .toString();
    }

    private String descriptor(TypeMirror type) {
        TypeMirror t = types().erasure(type);
        return switch (t.getKind()) {
            case BOOLEAN -> "Z";
            case BYTE -> "B";
            case CHAR -> "C";
            case SHORT -> "S";
            case INT -> "I";
            case LONG -> "J";
            case FLOAT -> "F";
            case DOUBLE -> "D";
            case VOID -> "V";
            case ARRAY -> "[" + descriptor(((ArrayType) t).getComponentType());
            case DECLARED -> "L" + processingEnv.getElementUtils()
                    .getBinaryName((TypeElement) ((DeclaredType) t).asElement()).toString().replace('.', '/') + ";";
            default -> "Ljava/lang/Object;";
        };
    }

    private String erasedName(TypeMirror type) {
        TypeMirror t = types().erasure(type);
        return t.getKind() == TypeKind.DECLARED
                ? ((TypeElement) ((DeclaredType) t).asElement()).getQualifiedName().toString() : t.toString();
    }

    private String simple(TypeMirror type) {
        String s = types().erasure(type).toString();
        return s.substring(s.lastIndexOf('.') + 1);
    }

    private static String pretty(ExecutableElement m) {
        return (m.getKind() == ElementKind.CONSTRUCTOR ? "<init>" : m.getSimpleName()) + "("
                + String.join(", ", m.getParameters().stream().map(p -> {
                    String s = p.asType().toString();
                    return s.substring(s.lastIndexOf('.') + 1);
                }).toList()) + ")";
    }

    private javax.lang.model.util.Types types() {
        return processingEnv.getTypeUtils();
    }

    // ------------------------------------------------------------------ annotation helpers

    private static AnnotationMirror annotation(Element e, String type) {
        for (AnnotationMirror m : e.getAnnotationMirrors()) {
            if (((TypeElement) m.getAnnotationType().asElement()).getQualifiedName().contentEquals(type)) return m;
        }
        return null;
    }

    private Object value(AnnotationMirror a, String name) {
        for (Map.Entry<? extends ExecutableElement, ? extends AnnotationValue> e
                : processingEnv.getElementUtils().getElementValuesWithDefaults(a).entrySet()) {
            if (e.getKey().getSimpleName().contentEquals(name)) return e.getValue().getValue();
        }
        return null;
    }

    private String string(AnnotationMirror a, String name) {
        Object v = value(a, name);
        return v == null ? "" : v.toString();
    }

    private boolean warnOnly() {
        return Boolean.parseBoolean(processingEnv.getOptions().getOrDefault(WARN_ONLY, "false"));
    }

    private void error(Element e, AnnotationMirror a, String message) {
        processingEnv.getMessager().printMessage(warnOnly() ? Diagnostic.Kind.WARNING : Diagnostic.Kind.ERROR,
                "[NMSHook] " + message, e, a);
    }

    private void warn(Element e, AnnotationMirror a, String message) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.WARNING, "[NMSHook] " + message, e, a);
    }
}

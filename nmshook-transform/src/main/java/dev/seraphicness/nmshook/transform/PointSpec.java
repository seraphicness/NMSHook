package dev.seraphicness.nmshook.transform;

import java.util.List;

/**
 * Describes an instruction-level injection point inside a target method.
 *
 * @param kind        one of {@code HookDispatcher.KIND_*}
 * @param invokeOwner INVOKE/FIELD: internal name of the called method's / accessed field's owner ({@code a/b/C})
 * @param invokeName  INVOKE/FIELD: called method name / field name
 * @param invokeDesc  INVOKE: called method descriptor, FIELD: field type descriptor, or {@code null} for any
 * @param field       the instruction is a field access (GETFIELD / PUTFIELD / GETSTATIC / PUTSTATIC), not a call
 * @param fieldOpcode FIELD: the JVM opcode to match, or -1 for any field access
 * @param shiftAfter  INVOKE/FIELD inject: inject after the instruction instead of before
 * @param ordinal     occurrence to use (0-based), -1 for all
 * @param localIndex  MODIFY_VARIABLE: local variable slot
 * @param localLoad   MODIFY_VARIABLE: true = on load, false = on store
 * @param valueDesc   MODIFY_VARIABLE / MODIFY_CONSTANT: descriptor of the value type (from the handler)
 * @param cancellable INVOKE/FIELD inject: whether the injection may cancel (return early)
 * @param constant    MODIFY_CONSTANT: the constant to match ({@link Integer}, {@link Long}, {@link Float},
 *                    {@link Double} or {@link String})
 * @param locals      INVOKE/FIELD inject: local variables passed to the handler after the method's parameters
 */
public record PointSpec(
        int kind,
        String invokeOwner,
        String invokeName,
        String invokeDesc,
        boolean field,
        int fieldOpcode,
        boolean shiftAfter,
        int ordinal,
        int localIndex,
        boolean localLoad,
        String valueDesc,
        boolean cancellable,
        Object constant,
        List<Local> locals
) {

    /** A captured local variable: its slot and type descriptor. */
    public record Local(int slot, String desc) {
    }

    public PointSpec {
        locals = locals == null ? List.of() : List.copyOf(locals);
    }

    public static PointSpec inject(String owner, String name, String desc, boolean after, int ordinal,
                                   boolean cancellable) {
        return inject(owner, name, desc, after, ordinal, cancellable, List.of());
    }

    public static PointSpec inject(String owner, String name, String desc, boolean after, int ordinal,
                                   boolean cancellable, List<Local> locals) {
        return new PointSpec(HookDispatcher.KIND_INJECT, owner, name, desc, false, -1, after, ordinal, -1, false,
                null, cancellable, null, locals);
    }

    /** Inject before/after a field access. */
    public static PointSpec injectField(String owner, String name, String desc, int opcode, boolean after,
                                        int ordinal, boolean cancellable, List<Local> locals) {
        return new PointSpec(HookDispatcher.KIND_INJECT, owner, name, desc, true, opcode, after, ordinal, -1, false,
                null, cancellable, null, locals);
    }

    public static PointSpec redirect(String owner, String name, String desc, int ordinal) {
        return new PointSpec(HookDispatcher.KIND_REDIRECT, owner, name, desc, false, -1, false, ordinal, -1, false,
                null, false, null, null);
    }

    /** Redirect of a field access; {@code opcode} must be one specific field opcode. */
    public static PointSpec redirectField(String owner, String name, String desc, int opcode, int ordinal) {
        return new PointSpec(HookDispatcher.KIND_REDIRECT, owner, name, desc, true, opcode, false, ordinal, -1,
                false, null, false, null, null);
    }

    /** WrapOperation around a call ({@code field = false}) or a field access ({@code field = true}). */
    public static PointSpec wrap(String owner, String name, String desc, boolean field, int opcode, int ordinal) {
        return new PointSpec(HookDispatcher.KIND_WRAP, owner, name, desc, field, field ? opcode : -1, false, ordinal,
                -1, false, null, false, null, null);
    }

    public static PointSpec modifyVariable(int index, boolean load, String valueDesc, int ordinal) {
        return new PointSpec(HookDispatcher.KIND_MODIFY_VARIABLE, null, null, null, false, -1, false, ordinal, index,
                load, valueDesc, false, null, null);
    }

    public static PointSpec modifyReturn(int ordinal) {
        return new PointSpec(HookDispatcher.KIND_MODIFY_RETURN, null, null, null, false, -1, false, ordinal, -1,
                false, null, false, null, null);
    }

    /**
     * @param constant  Integer, Long, Float, Double or String
     * @param valueDesc descriptor of the constant's type ({@code I}, {@code J}, {@code F}, {@code D},
     *                  {@code Ljava/lang/String;})
     */
    public static PointSpec modifyConstant(Object constant, String valueDesc, int ordinal) {
        return new PointSpec(HookDispatcher.KIND_MODIFY_CONSTANT, null, null, null, false, -1, false, ordinal, -1,
                false, valueDesc, false, constant, null);
    }

    /** True if the point matches a call or field instruction (INVOKE inject, Redirect, WrapOperation). */
    public boolean isInstructionTarget() {
        return kind == HookDispatcher.KIND_INJECT || kind == HookDispatcher.KIND_REDIRECT
                || kind == HookDispatcher.KIND_WRAP;
    }

    /**
     * Parses a Mixin-style invoke target: {@code "Lowner/Class;name(desc)ret"}, {@code "Lowner/Class;name"},
     * or dotted {@code "owner.Class;name(...)"}.
     *
     * @return {owner, name, descOrNull}
     */
    public static String[] parseInvokeTarget(String target) {
        if (target == null || target.isBlank()) {
            throw new IllegalArgumentException("@At(\"INVOKE\") requires target = \"Lowner/Class;method(desc)ret\"");
        }
        String t = target.trim();
        int semi = t.indexOf(';');
        if (semi < 0) {
            throw new IllegalArgumentException("Invalid invoke target (expected \"Lowner/Class;method(desc)ret\"): " + target);
        }
        String owner = t.substring(0, semi);
        if (owner.startsWith("L")) owner = owner.substring(1);
        owner = owner.replace('.', '/');
        String rest = t.substring(semi + 1);
        int paren = rest.indexOf('(');
        String name = paren < 0 ? rest : rest.substring(0, paren);
        String desc = paren < 0 ? null : rest.substring(paren).replace('.', '/');
        if (owner.isEmpty() || name.isEmpty()) {
            throw new IllegalArgumentException("Invalid invoke target: " + target);
        }
        return new String[]{owner, name, desc};
    }

    /**
     * Parses a Mixin-style field target: {@code "Lowner/Class;name:Ltype;"} or {@code "Lowner/Class;name"}
     * (any type). Dotted names are accepted.
     *
     * @return {owner, name, typeDescOrNull}
     */
    public static String[] parseFieldTarget(String target) {
        if (target == null || target.isBlank()) {
            throw new IllegalArgumentException("@At(\"FIELD\") requires target = \"Lowner/Class;field:Ltype;\"");
        }
        String t = target.trim();
        int semi = t.indexOf(';');
        if (semi < 0) {
            throw new IllegalArgumentException("Invalid field target (expected \"Lowner/Class;field:Ltype;\"): " + target);
        }
        String owner = t.substring(0, semi);
        if (owner.startsWith("L")) owner = owner.substring(1);
        owner = owner.replace('.', '/');
        String rest = t.substring(semi + 1);
        int colon = rest.indexOf(':');
        String name = colon < 0 ? rest : rest.substring(0, colon);
        String desc = colon < 0 ? null : rest.substring(colon + 1).replace('.', '/');
        if (owner.isEmpty() || name.isEmpty() || (desc != null && desc.isEmpty())) {
            throw new IllegalArgumentException("Invalid field target: " + target);
        }
        return new String[]{owner, name, desc};
    }

    public String describe() {
        String ord = ordinal >= 0 ? " #" + ordinal : "";
        return switch (kind) {
            case HookDispatcher.KIND_INJECT, HookDispatcher.KIND_REDIRECT, HookDispatcher.KIND_WRAP -> {
                String what = field
                        ? "FIELD " + opcodeName(fieldOpcode) + " " + invokeOwner + "." + invokeName
                        + (invokeDesc != null ? ":" + invokeDesc : "")
                        : "INVOKE " + invokeOwner + "." + invokeName + (invokeDesc != null ? invokeDesc : "");
                String mode = switch (kind) {
                    case HookDispatcher.KIND_INJECT -> shiftAfter ? " (after)" : " (before)";
                    case HookDispatcher.KIND_WRAP -> " (wrap)";
                    default -> "";
                };
                yield what + mode + ord + (locals.isEmpty() ? "" : " locals=" + locals.stream()
                        .map(l -> l.slot() + ":" + l.desc()).toList());
            }
            case HookDispatcher.KIND_MODIFY_VARIABLE -> (localLoad ? "LOAD" : "STORE") + " slot " + localIndex + ord;
            case HookDispatcher.KIND_MODIFY_RETURN -> "RETURN" + ord;
            case HookDispatcher.KIND_MODIFY_CONSTANT -> "CONSTANT " + (constant instanceof String s ? '"' + s + '"'
                    : constant + " (" + valueDesc + ")") + ord;
            default -> "?";
        };
    }

    public static String opcodeName(int opcode) {
        return switch (opcode) {
            case 178 -> "GETSTATIC";
            case 179 -> "PUTSTATIC";
            case 180 -> "GETFIELD";
            case 181 -> "PUTFIELD";
            default -> "any";
        };
    }
}

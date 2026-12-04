package dev.seraphicness.nmshook.transform;

import net.bytebuddy.jar.asm.Handle;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import net.bytebuddy.jar.asm.Type;
import net.bytebuddy.utility.OpenedClassReader;

import java.util.ArrayList;
import java.util.List;

/**
 * Rewrites the instructions matched by a {@link PointSpec} inside one method.
 *
 * <p>Every rewrite is an {@code invokedynamic} that is stack-neutral with respect to the original code:
 * <ul>
 *   <li>INVOKE inject: loads the method's parameters (+ {@code this}) and calls {@code (P..., Self)V}</li>
 *   <li>INVOKE/FIELD inject: loads the method's parameters, captured locals (+ {@code this}) and calls
 *       {@code (P..., L..., Self)V}</li>
 *   <li>Redirect / WrapOperation of a call: replaces {@code invokeX owner.name(A...)R} with
 *       {@code indy (Owner?, A..., Self?)R}</li>
 *   <li>Redirect / WrapOperation of a field: {@code GETFIELD} → {@code indy (Owner, Self?)T},
 *       {@code PUTFIELD} → {@code indy (Owner, T, Self?)V}, {@code GETSTATIC} → {@code indy (Self?)T},
 *       {@code PUTSTATIC} → {@code indy (T, Self?)V}</li>
 *   <li>ModifyVariable / ModifyReturnValue / ModifyConstant: value on the stack goes through
 *       {@code indy (T, Self?)T}</li>
 * </ul>
 * No branches are inserted, so existing stack map frames stay valid (only max stack grows, which the
 * writer recomputes with {@code COMPUTE_MAXS}).
 *
 * <p>With {@code emit = false} the visitor only counts matches (used for registration-time validation).
 */
final class PointMethodVisitor extends MethodVisitor {

    private static final String DISPATCHER = "dev/seraphicness/nmshook/transform/HookDispatcher";
    private static final String INDY_NAME = "nmshook";

    private static final Handle BOOTSTRAP = new Handle(Opcodes.H_INVOKESTATIC, DISPATCHER, "bootstrap",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;III)"
                    + "Ljava/lang/invoke/CallSite;", false);

    private static final Handle BOOTSTRAP_REDIRECT = new Handle(Opcodes.H_INVOKESTATIC, DISPATCHER,
            "bootstrapRedirect",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;II"
                    + "Ljava/lang/invoke/MethodHandle;)Ljava/lang/invoke/CallSite;", false);

    private static final Handle BOOTSTRAP_WRAP = new Handle(Opcodes.H_INVOKESTATIC, DISPATCHER,
            "bootstrapWrap",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;II"
                    + "Ljava/lang/invoke/MethodHandle;)Ljava/lang/invoke/CallSite;", false);

    private final PointSpec spec;
    private final int id;
    private final boolean emit;
    private final boolean isStatic;
    private final String selfDesc;
    private final Type methodType;

    /** Occurrences seen so far (all candidates of the right kind, before ordinal filtering). */
    private int occurrences;
    /** Occurrences that were (or would be) rewritten. */
    private int applied;
    /** Instruction kinds: every call / field access / constant seen in the method, for diagnostics. */
    private final List<String> seenCalls;

    PointMethodVisitor(MethodVisitor delegate, PointSpec spec, int id, boolean emit,
                       String ownerInternalName, boolean isStatic, String methodDescriptor,
                       List<String> seenCalls) {
        super(OpenedClassReader.ASM_API, delegate);
        this.spec = spec;
        this.id = id;
        this.emit = emit;
        this.isStatic = isStatic;
        this.selfDesc = "L" + ownerInternalName + ";";
        this.methodType = Type.getMethodType(methodDescriptor);
        this.seenCalls = seenCalls;
    }

    int occurrences() {
        return occurrences;
    }

    int applied() {
        return applied;
    }

    private boolean selectOccurrence() {
        int index = occurrences++;
        boolean hit = spec.ordinal() < 0 || spec.ordinal() == index;
        if (hit) applied++;
        return hit && emit;
    }

    private String selfSuffix() {
        return isStatic ? "" : selfDesc;
    }

    private void pushSelf() {
        if (!isStatic) super.visitVarInsn(Opcodes.ALOAD, 0);
    }

    // ------------------------------------------------------------------ INVOKE / REDIRECT

    @Override
    public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
        if (!spec.isInstructionTarget() || spec.field()) {
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
            return;
        }
        if (seenCalls != null) seenCalls.add(owner + "." + name + descriptor);

        boolean matches = owner.equals(spec.invokeOwner()) && name.equals(spec.invokeName())
                && (spec.invokeDesc() == null || spec.invokeDesc().equals(descriptor))
                && !name.equals("<init>");
        if (!matches || !selectOccurrence()) {
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
            return;
        }

        if (spec.kind() == HookDispatcher.KIND_REDIRECT || spec.kind() == HookDispatcher.KIND_WRAP) {
            emitRedirect(opcode, owner, name, descriptor, isInterface);
        } else if (spec.shiftAfter()) {
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
            emitInject();
        } else {
            emitInject();
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }
    }

    // ------------------------------------------------------------------ FIELD

    @Override
    public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
        if (!spec.isInstructionTarget() || !spec.field()) {
            super.visitFieldInsn(opcode, owner, name, descriptor);
            return;
        }
        if (seenCalls != null) seenCalls.add(PointSpec.opcodeName(opcode) + " " + owner + "." + name + ":" + descriptor);
        boolean matches = owner.equals(spec.invokeOwner()) && name.equals(spec.invokeName())
                && (spec.invokeDesc() == null || spec.invokeDesc().equals(descriptor))
                && (spec.fieldOpcode() < 0 || spec.fieldOpcode() == opcode);
        if (!matches || !selectOccurrence()) {
            super.visitFieldInsn(opcode, owner, name, descriptor);
            return;
        }
        if (spec.kind() == HookDispatcher.KIND_INJECT) {
            if (spec.shiftAfter()) {
                super.visitFieldInsn(opcode, owner, name, descriptor);
                emitInject();
            } else {
                emitInject();
                super.visitFieldInsn(opcode, owner, name, descriptor);
            }
            return;
        }
        StringBuilder desc = new StringBuilder("(");
        boolean instance = opcode == Opcodes.GETFIELD || opcode == Opcodes.PUTFIELD;
        boolean put = opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC;
        if (instance) desc.append('L').append(owner).append(';');
        if (put) desc.append(descriptor);
        pushSelf();
        desc.append(selfSuffix()).append(')').append(put ? "V" : descriptor);
        int tag = switch (opcode) {
            case Opcodes.GETFIELD -> Opcodes.H_GETFIELD;
            case Opcodes.PUTFIELD -> Opcodes.H_PUTFIELD;
            case Opcodes.GETSTATIC -> Opcodes.H_GETSTATIC;
            default -> Opcodes.H_PUTSTATIC;
        };
        Handle original = new Handle(tag, owner, name, descriptor, false);
        super.visitInvokeDynamicInsn(INDY_NAME, desc.toString(),
                spec.kind() == HookDispatcher.KIND_WRAP ? BOOTSTRAP_WRAP : BOOTSTRAP_REDIRECT,
                id, isStatic ? 0 : 1, original);
    }

    private void emitInject() {
        StringBuilder desc = new StringBuilder("(");
        int slot = isStatic ? 0 : 1;
        for (Type param : methodType.getArgumentTypes()) {
            super.visitVarInsn(param.getOpcode(Opcodes.ILOAD), slot);
            slot += param.getSize();
            desc.append(param.getDescriptor());
        }
        for (PointSpec.Local local : spec.locals()) {
            Type type = Type.getType(local.desc());
            super.visitVarInsn(type.getOpcode(Opcodes.ILOAD), local.slot());
            desc.append(local.desc());
        }
        pushSelf();
        desc.append(selfSuffix()).append(")V");
        super.visitInvokeDynamicInsn(INDY_NAME, desc.toString(), BOOTSTRAP,
                id, HookDispatcher.KIND_INJECT, isStatic ? 0 : 1);
    }

    private void emitRedirect(int opcode, String owner, String name, String descriptor, boolean isInterface) {
        Type call = Type.getMethodType(descriptor);
        StringBuilder desc = new StringBuilder("(");
        if (opcode != Opcodes.INVOKESTATIC) desc.append("L").append(owner).append(";");
        for (Type arg : call.getArgumentTypes()) desc.append(arg.getDescriptor());
        pushSelf();
        desc.append(selfSuffix()).append(")").append(call.getReturnType().getDescriptor());

        int tag = switch (opcode) {
            case Opcodes.INVOKESTATIC -> Opcodes.H_INVOKESTATIC;
            case Opcodes.INVOKEINTERFACE -> Opcodes.H_INVOKEINTERFACE;
            case Opcodes.INVOKESPECIAL -> Opcodes.H_INVOKESPECIAL;
            default -> Opcodes.H_INVOKEVIRTUAL;
        };
        Handle original = new Handle(tag, owner, name, descriptor, isInterface);
        super.visitInvokeDynamicInsn(INDY_NAME, desc.toString(),
                spec.kind() == HookDispatcher.KIND_WRAP ? BOOTSTRAP_WRAP : BOOTSTRAP_REDIRECT,
                id, isStatic ? 0 : 1, original);
    }

    // ------------------------------------------------------------------ MODIFY_VARIABLE

    @Override
    public void visitVarInsn(int opcode, int varIndex) {
        if (spec.kind() != HookDispatcher.KIND_MODIFY_VARIABLE || varIndex != spec.localIndex()) {
            super.visitVarInsn(opcode, varIndex);
            return;
        }
        boolean isLoad = opcode >= Opcodes.ILOAD && opcode <= Opcodes.ALOAD;
        boolean isStore = opcode >= Opcodes.ISTORE && opcode <= Opcodes.ASTORE;
        if (isLoad && spec.localLoad()) {
            super.visitVarInsn(opcode, varIndex);
            if (selectOccurrence()) emitValueTransform(valueType(opcode - Opcodes.ILOAD), HookDispatcher.KIND_MODIFY_VARIABLE);
        } else if (isStore && !spec.localLoad()) {
            if (selectOccurrence()) emitValueTransform(valueType(opcode - Opcodes.ISTORE), HookDispatcher.KIND_MODIFY_VARIABLE);
            super.visitVarInsn(opcode, varIndex);
        } else {
            super.visitVarInsn(opcode, varIndex);
        }
    }

    /** @param kindOffset 0=int, 1=long, 2=float, 3=double, 4=reference */
    private String valueType(int kindOffset) {
        return switch (kindOffset) {
            case 0 -> spec.valueDesc() != null && isIntLike(spec.valueDesc()) ? spec.valueDesc() : "I";
            case 1 -> "J";
            case 2 -> "F";
            case 3 -> "D";
            default -> spec.valueDesc() != null ? spec.valueDesc() : "Ljava/lang/Object;";
        };
    }

    private static boolean isIntLike(String desc) {
        return desc.equals("I") || desc.equals("Z") || desc.equals("B") || desc.equals("C") || desc.equals("S");
    }

    // ------------------------------------------------------------------ MODIFY_RETURN

    @Override
    public void visitInsn(int opcode) {
        if (spec.kind() == HookDispatcher.KIND_MODIFY_RETURN
                && opcode >= Opcodes.IRETURN && opcode <= Opcodes.ARETURN
                && selectOccurrence()) {
            emitValueTransform(methodType.getReturnType().getDescriptor(), HookDispatcher.KIND_MODIFY_RETURN);
        }
        super.visitInsn(opcode);
        if (spec.kind() == HookDispatcher.KIND_MODIFY_CONSTANT) {
            Object value = switch (opcode) {
                case Opcodes.ICONST_M1, Opcodes.ICONST_0, Opcodes.ICONST_1, Opcodes.ICONST_2, Opcodes.ICONST_3,
                     Opcodes.ICONST_4, Opcodes.ICONST_5 -> opcode - Opcodes.ICONST_0;
                case Opcodes.LCONST_0, Opcodes.LCONST_1 -> (long) (opcode - Opcodes.LCONST_0);
                case Opcodes.FCONST_0, Opcodes.FCONST_1, Opcodes.FCONST_2 -> (float) (opcode - Opcodes.FCONST_0);
                case Opcodes.DCONST_0, Opcodes.DCONST_1 -> (double) (opcode - Opcodes.DCONST_0);
                default -> null;
            };
            if (value != null) constant(value);
        }
    }

    // ------------------------------------------------------------------ MODIFY_CONSTANT

    @Override
    public void visitIntInsn(int opcode, int operand) {
        super.visitIntInsn(opcode, operand);
        if (spec.kind() == HookDispatcher.KIND_MODIFY_CONSTANT
                && (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH)) {
            constant(operand);
        }
    }

    @Override
    public void visitLdcInsn(Object value) {
        super.visitLdcInsn(value);
        if (spec.kind() == HookDispatcher.KIND_MODIFY_CONSTANT
                && (value instanceof Number || value instanceof String)) {
            constant(value);
        }
    }

    /** Called after a constant was pushed: rewrites it if it is the wanted one. */
    private void constant(Object value) {
        if (seenCalls != null) seenCalls.add(value instanceof String str ? '"' + str + '"'
                : value + " (" + value.getClass().getSimpleName() + ")");
        if (value.equals(spec.constant()) && selectOccurrence()) {
            emitValueTransform(spec.valueDesc(), HookDispatcher.KIND_MODIFY_CONSTANT);
        }
    }

    private void emitValueTransform(String valueDesc, int kind) {
        pushSelf();
        String desc = "(" + valueDesc + selfSuffix() + ")" + valueDesc;
        super.visitInvokeDynamicInsn(INDY_NAME, desc, BOOTSTRAP, id, kind, isStatic ? 0 : 1);
    }
}

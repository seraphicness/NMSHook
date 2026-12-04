package dev.seraphicness.nmshook.transform;

import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

/**
 * Advice inlined into hooked constructors. Only the exit is instrumented: before the super constructor
 * call {@code this} is uninitialized and cannot be passed anywhere, so constructors support AFTER / TAIL
 * hooks only. The return value passed to the dispatcher is always {@code null} and is ignored.
 */
public final class ConstructorAdvice {

    private ConstructorAdvice() {
    }

    @Advice.OnMethodExit
    public static void exit(
            @HookId int id,
            @Advice.This(typing = Assigner.Typing.DYNAMIC) Object self,
            @Advice.AllArguments(typing = Assigner.Typing.DYNAMIC) Object[] args) {
        if (HookDispatcher.exitActive(id)) {
            HookDispatcher.exit(id, self, args, null);
        }
    }
}

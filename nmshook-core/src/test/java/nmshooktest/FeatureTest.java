package nmshooktest;

import dev.seraphicness.nmshook.api.HookHandle;
import dev.seraphicness.nmshook.api.NMSHookLib;
import dev.seraphicness.nmshook.api.annotation.At;
import dev.seraphicness.nmshook.api.annotation.Constant;
import dev.seraphicness.nmshook.api.annotation.Inject;
import dev.seraphicness.nmshook.api.annotation.Local;
import dev.seraphicness.nmshook.api.annotation.ModifyConstant;
import dev.seraphicness.nmshook.api.annotation.NMSMixin;
import dev.seraphicness.nmshook.api.annotation.Overwrite;
import dev.seraphicness.nmshook.api.annotation.Redirect;
import dev.seraphicness.nmshook.api.annotation.WrapOperation;
import dev.seraphicness.nmshook.api.callback.CallbackInfo;
import dev.seraphicness.nmshook.api.callback.CallbackInfoReturnable;
import dev.seraphicness.nmshook.api.callback.Operation;
import dev.seraphicness.nmshook.api.hook.HookPoint;
import dev.seraphicness.nmshook.api.target.HookTargetException;
import dev.seraphicness.nmshook.core.DefaultNMSHookEngine;
import dev.seraphicness.nmshook.hook.HookDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;

import static org.junit.jupiter.api.Assertions.*;

/** Field points, ModifyConstant, @Local, WrapOperation, constructors, THROW, aliases, filters, diagnostics. */
class FeatureTest {

    private TestSupport.CapturingLogger log;
    private DefaultNMSHookEngine engine;
    static final List<String> EVENTS = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() {
        log = new TestSupport.CapturingLogger("feature");
        engine = new DefaultNMSHookEngine(TestSupport.instrumentation(), log.logger);
        NMSHookLib.bootstrap(engine);
        EVENTS.clear();
        Target.LIMIT = 3;
    }

    @AfterEach
    void tearDown() {
        engine.shutdown();
        NMSHookLib.bootstrap(null);
    }

    // ================================================================== @At("FIELD")

    @NMSMixin(target = Target.class)
    public static class FieldInjectMixin {
        @Inject(method = "bump", at = @At(value = At.FIELD, target = "Lnmshooktest/Target;counter:I",
                opcode = At.PUTFIELD))
        private void beforeWrite(CallbackInfo ci) {
            EVENTS.add("write");
        }

        @Inject(method = "bump", at = @At(value = At.FIELD, target = "Lnmshooktest/Target;counter:I"))
        private void anyAccess(CallbackInfo ci) {
            EVENTS.add("access");
        }
    }

    @Test
    void injectAtFieldAccess() {
        NMSHookLib.registerMixin(FieldInjectMixin.class);
        assertEquals(1, new Target().bump());
        // bump(): GETFIELD counter, PUTFIELD counter, GETFIELD counter -> 3 accesses, 1 write
        assertEquals(3, EVENTS.stream().filter("access"::equals).count(), EVENTS.toString());
        assertEquals(1, EVENTS.stream().filter("write"::equals).count(), EVENTS.toString());
    }

    @NMSMixin(target = Target.class)
    public static class FieldRedirectMixin {
        // read of an instance field: T handler(Owner)
        @Redirect(method = "readSecret", at = @At(value = At.FIELD, target = "Lnmshooktest/Target;secret:I"))
        private int fakeSecret(Target self) {
            return 99;
        }

        // write of an instance field: void handler(Owner, T)
        @Redirect(method = "bump", at = @At(value = At.FIELD, target = "Lnmshooktest/Target;counter:I"))
        private void doubleWrite(Target self, int value) {
            self.counter = value * 10;
        }

        // read of a static field: T handler()
        @Redirect(method = "limit", at = @At(value = At.FIELD, target = "Lnmshooktest/Target;LIMIT:I"))
        private static int fakeLimit() {
            return 50;
        }
    }

    @Test
    void redirectFieldReadsAndWrites() {
        NMSHookLib.registerMixin(FieldRedirectMixin.class);
        Target t = new Target();
        assertEquals(99, t.readSecret());
        assertEquals(10, t.bump(), "counter = (0 + 1) * 10");
        assertEquals(100, t.limit());
    }

    @NMSMixin(target = Target.class)
    public static class BadFieldMixin {
        @Redirect(method = "bump", at = @At(value = At.FIELD, target = "Lnmshooktest/Target;countr:I"))
        private void r(Target self, int value) {
        }
    }

    @Test
    void missingFieldListsAccesses() {
        var e = assertThrows(HookTargetException.class, () -> NMSHookLib.registerMixin(BadFieldMixin.class));
        assertTrue(e.getMessage().contains("nmshooktest/Target.counter:I"), e.getMessage());
    }

    // ================================================================== @ModifyConstant

    @NMSMixin(target = Target.class)
    public static class ConstantMixin {
        @ModifyConstant(method = "cooldown", constant = @Constant(intValue = 20))
        private int shorter(int original) {
            return 5;
        }

        @ModifyConstant(method = "cooldown", constant = @Constant(intValue = 100000))
        private int ldc(int original) {
            return original * 2;
        }

        @ModifyConstant(method = "bigNumber", constant = @Constant(longValue = 1L))
        private long big(long original) {
            return 1_000_000_000_000L;
        }

        @ModifyConstant(method = "scale", constant = @Constant(floatValue = 0.5f))
        private float quarter(float original) {
            return 0.25f;
        }

        @ModifyConstant(method = "tag", constant = @Constant(stringValue = "plain"))
        private String fancy(String original) {
            return "*" + original + "*";
        }
    }

    @Test
    void modifyConstants() {
        NMSHookLib.registerMixin(ConstantMixin.class);
        Target t = new Target();
        assertEquals(5 + 200000, t.cooldown());
        assertEquals(1_000_000_000_000L, t.bigNumber());
        assertEquals(1f, t.scale(4f));
        assertEquals("*plain*", t.tag());
    }

    @NMSMixin(target = Target.class)
    public static class MissingConstantMixin {
        @ModifyConstant(method = "cooldown", constant = @Constant(intValue = 21))
        private int c(int original) {
            return original;
        }
    }

    @Test
    void missingConstantListsConstants() {
        var e = assertThrows(HookTargetException.class, () -> NMSHookLib.registerMixin(MissingConstantMixin.class));
        assertTrue(e.getMessage().contains("20 (Integer)"), e.getMessage());
    }

    @NMSMixin(target = Target.class)
    public static class WrongConstantTypeMixin {
        @ModifyConstant(method = "cooldown", constant = @Constant(intValue = 20))
        private long c(long original) {
            return original;
        }
    }

    @Test
    void constantHandlerTypeMustMatch() {
        var e = assertThrows(HookTargetException.class, () -> NMSHookLib.registerMixin(WrongConstantTypeMixin.class));
        assertTrue(e.getMessage().contains("int handler(int original)"), e.getMessage());
    }

    // ================================================================== @Local

    @NMSMixin(target = Target.class)
    public static class LocalMixin {
        // sum3(int a): slot 0 = this, 1 = a, 2 = b, 3 = c
        @Inject(method = "sum3", at = @At(value = "INVOKE", target = "Lnmshooktest/Target;helper(I)I"))
        private void capture(int a, CallbackInfo ci, @Local(index = 2) int b, @Local(index = 3) int c) {
            EVENTS.add("a=" + a + " b=" + b + " c=" + c);
        }
    }

    @Test
    void injectCapturesLocals() {
        NMSHookLib.registerMixin(LocalMixin.class);
        assertEquals((4 + 1) * 2 + 10, new Target().sum3(4));
        assertEquals(List.of("a=4 b=5 c=10"), EVENTS);
    }

    @NMSMixin(target = Target.class)
    public static class LocalWithoutAnnotationMixin {
        @Inject(method = "sum3", at = @At(value = "INVOKE", target = "Lnmshooktest/Target;helper(I)I"))
        private void capture(CallbackInfo ci, int b) {
        }
    }

    @Test
    void parametersAfterCallbackInfoNeedLocal() {
        var e = assertThrows(HookTargetException.class,
                () -> NMSHookLib.registerMixin(LocalWithoutAnnotationMixin.class));
        assertTrue(e.getMessage().contains("@Local"), e.getMessage());
    }

    @NMSMixin(target = Target.class)
    public static class LocalWrongTypeMixin {
        @Inject(method = "sum3", at = @At(value = "INVOKE", target = "Lnmshooktest/Target;helper(I)I"))
        private void capture(CallbackInfo ci, @Local(index = 2) String b) {
        }
    }

    @Test
    void wrongLocalTypeIsRejectedByTheVerifierAndRolledBack() {
        assertThrows(HookTargetException.class, () -> NMSHookLib.registerMixin(LocalWrongTypeMixin.class));
        assertEquals(0, engine.instrumentedClassCount());
        assertEquals((4 + 1) * 2 + 10, new Target().sum3(4));
    }

    // ================================================================== @WrapOperation

    @NMSMixin(target = Target.class, priority = 100)
    public static class OuterWrap {
        @WrapOperation(method = "compute", at = @At(value = "INVOKE", target = "Lnmshooktest/Target;helper(I)I"))
        private int outer(Target self, int v, Operation<Integer> original) {
            EVENTS.add("outer " + v);
            return original.call(self, v + 1) * 2;
        }
    }

    @NMSMixin(target = Target.class, priority = 200)
    public static class InnerWrap {
        @WrapOperation(method = "compute", at = @At(value = "INVOKE", target = "Lnmshooktest/Target;helper(I)I"))
        private int inner(Target self, int v, Operation<Integer> original) {
            EVENTS.add("inner " + v);
            return original.call(self, v) + 1000;
        }
    }

    @Test
    void wrapOperationsChainInPriorityOrder() {
        HookHandle inner = NMSHookLib.registerMixin(InnerWrap.class);
        HookHandle outer = NMSHookLib.registerMixin(OuterWrap.class);
        // compute(1): y = 2; helper(y) wrapped: outer(2) -> inner(3) -> helper(3) = 13 -> +1000 -> *2 ; +1
        assertEquals((13 + 1000) * 2 + 1, new Target().compute(1));
        assertEquals(List.of("outer 2", "inner 3"), EVENTS);
        assertTrue(engine.conflicts().isEmpty(), engine.conflicts().toString());

        outer.unregister();
        EVENTS.clear();
        assertEquals(12 + 1000 + 1, new Target().compute(1));
        assertEquals(List.of("inner 2"), EVENTS);
        inner.unregister();
        assertEquals(13, new Target().compute(1));
        assertEquals(0, engine.instrumentedClassCount());
    }

    @NMSMixin(target = Target.class)
    public static class FailingWrap {
        @WrapOperation(method = "compute", at = @At(value = "INVOKE", target = "Lnmshooktest/Target;helper(I)I"))
        private int broken(Target self, int v, Operation<Integer> original) {
            throw new IllegalStateException("broken wrapper");
        }
    }

    @Test
    void failingWrapperIsSkipped() {
        NMSHookLib.registerMixin(FailingWrap.class);
        NMSHookLib.registerMixin(InnerWrap.class);
        assertEquals(12 + 1000 + 1, new Target().compute(1));
        assertTrue(log.contains(Level.WARNING, "threw an exception"));
    }

    @NMSMixin(target = Target.class)
    public static class PassThroughWrap {
        @WrapOperation(method = "throwingHelper", at = @At(value = "INVOKE",
                target = "Ljava/lang/Integer;parseInt(Ljava/lang/String;)I"))
        private static int wrap(String s, Operation<Integer> original) {
            EVENTS.add("wrapped " + s);
            return original.call(s);
        }
    }

    @Test
    void exceptionOfTheOriginalInstructionPropagates() {
        NMSHookLib.registerMixin(PassThroughWrap.class);
        assertThrows(NumberFormatException.class, () -> new Target().throwingHelper());
        assertEquals(List.of("wrapped plain"), EVENTS);
        HookDefinition hook = engine.hooks().getFirst();
        assertEquals(0, hook.getFailures(), "the original's exception is not the wrapper's failure");
    }

    @NMSMixin(target = Target.class)
    public static class FieldWrap {
        @WrapOperation(method = "readSecret", at = @At(value = At.FIELD, target = "Lnmshooktest/Target;secret:I"))
        private int wrap(Target self, Operation<Integer> original) {
            return original.call(self) + 1;
        }
    }

    @Test
    void wrapFieldRead() {
        NMSHookLib.registerMixin(FieldWrap.class);
        assertEquals(8, new Target().readSecret());
    }

    @NMSMixin(target = Target.class)
    public static class RedirectHelper {
        @Redirect(method = "compute", at = @At(value = "INVOKE", target = "Lnmshooktest/Target;helper(I)I"))
        private int r(Target self, int v) {
            return 0;
        }
    }

    @Test
    void redirectAndWrapOfTheSameCallConflict() {
        NMSHookLib.registerMixin(InnerWrap.class);
        NMSHookLib.registerMixin(RedirectHelper.class);
        assertTrue(log.contains(Level.WARNING, "only one of them takes effect"));
        assertEquals(1, engine.conflicts().size(), engine.conflicts().toString());
    }

    @Test
    void strictConflictsRejectsTheSecondMixin() {
        engine.setStrictConflicts(true);
        NMSHookLib.registerMixin(InnerWrap.class);
        var e = assertThrows(HookTargetException.class, () -> NMSHookLib.registerMixin(RedirectHelper.class));
        assertTrue(e.getMessage().contains("strict-conflicts"), e.getMessage());
        assertEquals(12 + 1000 + 1, new Target().compute(1), "first Mixin still active");
    }

    // ================================================================== constructors

    @NMSMixin(target = Target.class)
    public static class ConstructorMixin {
        @Inject(method = "<init>", at = @At("TAIL"))
        private void created(String label, CallbackInfo ci) {
            EVENTS.add("created " + label);
        }
    }

    @Test
    void injectAtConstructorTail() {
        NMSHookLib.registerMixin(ConstructorMixin.class);
        new Target("a");
        new Target(); // this("default") also runs <init>(String)
        assertEquals(List.of("created a", "created default"), EVENTS);
    }

    @Test
    void lambdaAfterConstructor() {
        NMSHookLib.hook().target(Target.class).method("<init>").params(String.class).at(HookPoint.AFTER)
                .listener(ctx -> {
                    Target t = ctx.self(Target.class);
                    t.counter = 41;
                    EVENTS.add(t.label);
                }).register();
        assertEquals(41, new Target("x").counter);
        assertEquals(List.of("x"), EVENTS);
    }

    @Test
    void constructorsRejectBeforeHooks() {
        var e = assertThrows(HookTargetException.class, () -> NMSHookLib.hook().target(Target.class)
                .method("<init>").at(HookPoint.BEFORE).listener(ctx -> { }).register());
        assertTrue(e.getMessage().contains("constructors only support AFTER"), e.getMessage());
    }

    @NMSMixin(target = Target.class)
    public static class ConstructorHeadMixin {
        @Inject(method = "<init>", at = @At("HEAD"))
        private void created(CallbackInfo ci) {
        }
    }

    @Test
    void constructorsRejectHeadInject() {
        var e = assertThrows(HookTargetException.class, () -> NMSHookLib.registerMixin(ConstructorHeadMixin.class));
        assertTrue(e.getMessage().contains("TAIL"), e.getMessage());
    }

    // ================================================================== THROW

    @Test
    void throwHookSwallowsException() {
        NMSHookLib.hook().target(Target.class).method("risky").at(HookPoint.THROW).cancellable(true)
                .listener(ctx -> {
                    assertInstanceOf(IllegalArgumentException.class, ctx.getThrown());
                    ctx.setReturnValue(-1);
                    ctx.cancel();
                }).register();
        Target t = new Target();
        assertEquals(-1, t.risky(-5));
        assertEquals(5, t.risky(5));
    }

    @Test
    void throwHookReplacesException() {
        NMSHookLib.hook().target(Target.class).method("risky").at(HookPoint.THROW)
                .listener(ctx -> ctx.setThrown(new UnsupportedOperationException("wrapped", ctx.getThrown())))
                .register();
        var e = assertThrows(UnsupportedOperationException.class, () -> new Target().risky(-1));
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
    }

    @Test
    void nonCancellableThrowHookCannotSwallow() {
        NMSHookLib.hook().target(Target.class).method("risky").at(HookPoint.THROW)
                .listener(ctx -> {
                    EVENTS.add("saw " + ctx.getThrown().getMessage());
                    ctx.cancel();
                }).register();
        assertThrows(IllegalArgumentException.class, () -> new Target().risky(-2));
        assertEquals(List.of("saw negative: -2"), EVENTS);
    }

    @Test
    void afterHookDoesNotRunOnException() {
        NMSHookLib.hook().target(Target.class).method("risky").at(HookPoint.AFTER)
                .listener(ctx -> EVENTS.add("after")).register();
        assertThrows(IllegalArgumentException.class, () -> new Target().risky(-2));
        assertEquals(1, new Target().risky(1));
        assertEquals(List.of("after"), EVENTS);
    }

    // ================================================================== aliases, filters, typed context

    @Test
    void nameAlternativesPickTheExistingName() {
        NMSHookLib.hook().target(Target.class).method("greetOld|greet").at(HookPoint.AFTER)
                .listener(ctx -> ctx.setReturnValue("alias")).register();
        assertEquals("alias", new Target().greet("x"));
        assertEquals("greet", engine.hooks().getFirst().getMethodName());
    }

    @Test
    void nameAlternativesNoneExists() {
        var e = assertThrows(HookTargetException.class, () -> NMSHookLib.hook().target(Target.class)
                .method("nope|nada").at(HookPoint.BEFORE).listener(ctx -> { }).register());
        assertTrue(e.getMessage().contains("[nope, nada]"), e.getMessage());
    }

    @NMSMixin(target = Target.class)
    public static class AliasMixin {
        @Inject(method = "oldName|greet", at = @At("TAIL"))
        private void t(CallbackInfoReturnable<String> cir) {
            cir.setReturnValue("mixin alias");
        }
    }

    @Test
    void mixinNameAlternatives() {
        NMSHookLib.registerMixin(AliasMixin.class);
        assertEquals("mixin alias", new Target().greet("x"));
    }

    @Test
    void filterAndInstanceOf() {
        class Sub extends Target {
        }
        NMSHookLib.hook().target(Target.class).method("add").params(int.class, int.class).at(HookPoint.AFTER)
                .filter(ctx -> ctx.arg(0, int.class) > 10)
                .listener(ctx -> ctx.setReturnValue(-1)).register();
        NMSHookLib.hook().target(Target.class).method("greet").at(HookPoint.AFTER)
                .instanceOf(Sub.class)
                .listener(ctx -> ctx.setReturnValue("sub")).register();
        Target t = new Target();
        assertEquals(3, t.add(1, 2));
        assertEquals(-1, t.add(11, 2));
        assertEquals("hello x", t.greet("x"));
        assertEquals("sub", new Sub().greet("x"));
    }

    @Test
    void typedContextAccessors() {
        AtomicReference<String> seen = new AtomicReference<>();
        NMSHookLib.hook().target(Target.class).method("add").params(int.class, int.class).at(HookPoint.BEFORE)
                .listener(ctx -> {
                    int a = ctx.arg(0, int.class);
                    Target self = ctx.self(Target.class);
                    seen.set(a + " " + (self != null));
                    assertThrows(ClassCastException.class, () -> ctx.arg(1, String.class));
                    assertThrows(IndexOutOfBoundsException.class, () -> ctx.arg(5, int.class));
                }).register();
        new Target().add(7, 1);
        assertEquals("7 true", seen.get());
    }

    // ================================================================== diagnostics

    @Test
    void traceLogsTheNextCalls() {
        HookHandle h = NMSHookLib.hook().target(Target.class).method("greet").at(HookPoint.AFTER)
                .listener(ctx -> ctx.setReturnValue("traced")).register();
        assertTrue(engine.trace(h.id(), 1));
        new Target().greet("bob");
        new Target().greet("alice");
        assertTrue(log.contains(Level.INFO, "[Trace]"));
        assertTrue(log.contains(Level.INFO, "\"bob\""));
        assertFalse(log.contains(Level.INFO, "\"alice\""), "only one call traced");
    }

    @Test
    void multipleReplaceHooksAreReportedAsConflicts() {
        NMSHookLib.hook().target(Target.class).method("greet").at(HookPoint.REPLACE)
                .listener(ctx -> ctx.setReturnValue("a")).register();
        NMSHookLib.hook().target(Target.class).method("greet").at(HookPoint.REPLACE)
                .listener(ctx -> ctx.setReturnValue("b")).register();
        assertEquals(1, engine.conflicts().size());
        assertTrue(engine.conflicts().getFirst().contains("REPLACE"));
    }

    @NMSMixin(target = Target.class)
    public static class OverwriteGreet {
        @Overwrite
        public String greet(String name) {
            return "o";
        }
    }

    @Test
    void bytecodeOfInstrumentedClassIsAvailable() {
        assertNull(engine.bytecode(Target.class));
        NMSHookLib.registerMixin(OverwriteGreet.class);
        byte[][] code = engine.bytecode(Target.class);
        assertNotNull(code);
        assertNotEquals(code[0].length, code[1].length);
        assertEquals(List.of(Target.class), engine.instrumentedClasses());
        String diff = dev.seraphicness.nmshook.transform.BytecodeDiff.diff(Target.class.getName(), code[0], code[1]);
        assertTrue(diff.contains("@@ greet(Ljava/lang/String;)Ljava/lang/String; @@"), diff);
        assertTrue(diff.contains("+ INVOKESTATIC dev/seraphicness/nmshook/transform/HookDispatcher.enterActive(I)Z"), diff);
        assertFalse(diff.contains("@@ add(II)I @@"), "unchanged methods are not listed");
    }

    // ================================================================== concurrency

    @Test
    void concurrentCallsWhileRegisteringAndUnregistering() throws Exception {
        int threads = 4;
        AtomicBoolean stop = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch started = new CountDownLatch(threads);
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Thread w = new Thread(() -> {
                Target t = new Target();
                started.countDown();
                while (!stop.get()) {
                    try {
                        int r = t.add(1, 2);
                        if (r != 3 && r != 103 && r != 30 && r != 1030) throw new AssertionError("unexpected " + r);
                    } catch (Throwable e) {
                        failure.compareAndSet(null, e);
                    }
                }
            });
            w.start();
            workers.add(w);
        }
        started.await();
        for (int i = 0; i < 30; i++) {
            HookHandle before = NMSHookLib.hook().target(Target.class).method("add").params(int.class, int.class)
                    .at(HookPoint.BEFORE).listener(ctx -> ctx.setArg(0, 101)).register();
            HookHandle after = NMSHookLib.hook().target(Target.class).method("add").params(int.class, int.class)
                    .at(HookPoint.AFTER).listener(ctx -> ctx.setReturnValue(ctx.returnValue(Integer.class) * 10))
                    .register();
            Thread.sleep(2);
            before.unregister();
            Thread.sleep(1);
            after.unregister();
        }
        stop.set(true);
        for (Thread w : workers) w.join(5000);
        if (failure.get() != null) throw new AssertionError(failure.get());
        assertEquals(3, new Target().add(1, 2));
        assertEquals(0, engine.instrumentedClassCount());
    }

    @Test
    void callCountsAreExactAcrossThreads() throws Exception {
        NMSHookLib.hook().target(Target.class).method("touch").at(HookPoint.BEFORE).listener(ctx -> { }).register();
        int threads = 4;
        int perThread = 20_000;
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Thread w = new Thread(() -> {
                Target t = new Target();
                for (int k = 0; k < perThread; k++) t.touch();
            });
            w.start();
            workers.add(w);
        }
        for (Thread w : workers) w.join();
        assertEquals((long) threads * perThread, engine.hooks().getFirst().getCalls());
    }
}

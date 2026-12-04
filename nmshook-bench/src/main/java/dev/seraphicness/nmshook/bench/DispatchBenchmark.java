package dev.seraphicness.nmshook.bench;

import dev.seraphicness.nmshook.api.HookHandle;
import dev.seraphicness.nmshook.api.NMSHookLib;
import dev.seraphicness.nmshook.api.annotation.At;
import dev.seraphicness.nmshook.api.annotation.Inject;
import dev.seraphicness.nmshook.api.annotation.NMSMixin;
import dev.seraphicness.nmshook.api.annotation.Redirect;
import dev.seraphicness.nmshook.api.annotation.WrapOperation;
import dev.seraphicness.nmshook.api.callback.CallbackInfo;
import dev.seraphicness.nmshook.api.callback.Operation;
import dev.seraphicness.nmshook.api.hook.HookPoint;
import dev.seraphicness.nmshook.core.DefaultNMSHookEngine;
import net.bytebuddy.agent.ByteBuddyAgent;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Cost per call of a trivial method ({@code int add(int, int)}) in each hook configuration.
 * Compare against {@link #plain}: the difference is NMSHook's overhead.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 1, jvmArgsAppend = {"-XX:+EnableDynamicAgentLoading", "-Djdk.attach.allowAttachSelf=true"})
@State(Scope.Benchmark)
public class DispatchBenchmark {

    private DefaultNMSHookEngine engine;
    private final BenchTargets.Plain plain = new BenchTargets.Plain();
    private final BenchTargets.Idle idle = new BenchTargets.Idle();
    private final BenchTargets.Before before = new BenchTargets.Before();
    private final BenchTargets.BeforeAfter beforeAfter = new BenchTargets.BeforeAfter();
    private final BenchTargets.MixinHead mixinHead = new BenchTargets.MixinHead();
    private final BenchTargets.Redirected redirected = new BenchTargets.Redirected();
    private final BenchTargets.Wrapped wrapped = new BenchTargets.Wrapped();
    private int a = 1;
    private int b = 2;

    @NMSMixin(target = BenchTargets.MixinHead.class)
    public static class HeadMixin {
        @Inject(method = "add", at = @At("HEAD"))
        private void head(CallbackInfo ci) {
        }
    }

    @NMSMixin(target = BenchTargets.Redirected.class)
    public static class RedirectMixin {
        @Redirect(method = "add", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"))
        private static int max(int x, int y) {
            return x > y ? x : y;
        }
    }

    @NMSMixin(target = BenchTargets.Wrapped.class)
    public static class WrapMixin {
        @WrapOperation(method = "add", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"))
        private static int max(int x, int y, Operation<Integer> original) {
            return original.call(x, y);
        }
    }

    @Setup(Level.Trial)
    public void setUp() {
        System.setProperty("net.bytebuddy.experimental", "true");
        Logger logger = Logger.getLogger("nmshook-bench");
        logger.setLevel(java.util.logging.Level.WARNING);
        engine = new DefaultNMSHookEngine(ByteBuddyAgent.install(), logger);
        NMSHookLib.bootstrap(engine);

        // instrumented, but the only hook is disabled -> flag check only
        HookHandle h = NMSHookLib.hook().target(BenchTargets.Idle.class).method("add").at(HookPoint.BEFORE)
                .listener(ctx -> { }).register();
        engine.setEnabled(h.id(), false);

        NMSHookLib.hook().target(BenchTargets.Before.class).method("add").at(HookPoint.BEFORE)
                .listener(ctx -> { }).register();
        NMSHookLib.hook().target(BenchTargets.BeforeAfter.class).method("add").at(HookPoint.BEFORE)
                .listener(ctx -> { }).register();
        NMSHookLib.hook().target(BenchTargets.BeforeAfter.class).method("add").at(HookPoint.AFTER)
                .listener(ctx -> { }).register();
        NMSHookLib.registerMixin(HeadMixin.class);
        NMSHookLib.registerMixin(RedirectMixin.class);
        NMSHookLib.registerMixin(WrapMixin.class);
    }

    @TearDown(Level.Trial)
    public void tearDown() {
        engine.shutdown();
        NMSHookLib.bootstrap(null);
    }

    @Benchmark
    public int plain() {
        return plain.add(a, b);
    }

    @Benchmark
    public int instrumentedNoActiveHook() {
        return idle.add(a, b);
    }

    @Benchmark
    public int lambdaBefore() {
        return before.add(a, b);
    }

    @Benchmark
    public int lambdaBeforeAndAfter() {
        return beforeAfter.add(a, b);
    }

    @Benchmark
    public int mixinInjectHead() {
        return mixinHead.add(a, b);
    }

    @Benchmark
    public int mixinRedirect() {
        return redirected.add(a, b);
    }

    @Benchmark
    public int mixinWrapOperation() {
        return wrapped.add(a, b);
    }
}

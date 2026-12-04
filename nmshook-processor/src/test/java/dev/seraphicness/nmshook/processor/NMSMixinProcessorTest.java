package dev.seraphicness.nmshook.processor;

import org.junit.jupiter.api.Test;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class NMSMixinProcessorTest {

    private static final String TARGET = """
            package nms;
            public class Target extends Base {
                public int counter;
                private int secret;
                public static int LIMIT;
                public Target(String s) { }
                public int add(int a, int b) { return a + b; }
                public int add(int a, int b, int c) { return a + b + c; }
                public String greet(String name) { return name; }
                int helper(int v) { return v; }
            }
            """;
    private static final String BASE = """
            package nms;
            public class Base {
                public int inherited() { return 1; }
            }
            """;

    private static final String IMPORTS = """
            package plugin;
            import dev.seraphicness.nmshook.api.annotation.*;
            import dev.seraphicness.nmshook.api.callback.*;
            import nms.Target;
            """;

    private List<String> compile(String mixin) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        Path out = Files.createTempDirectory("nmshook-processor-test");
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(diagnostics, Locale.ROOT, null)) {
            List<JavaFileObject> sources = List.of(source("nms.Target", TARGET), source("nms.Base", BASE),
                    source("plugin.M", IMPORTS + mixin));
            var task = compiler.getTask(null, fm, diagnostics,
                    List.of("-d", out.toString(), "-classpath", System.getProperty("java.class.path"), "-proc:full"),
                    null, sources);
            task.setProcessors(List.of(new NMSMixinProcessor()));
            task.call();
        }
        List<String> errors = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) errors.add(d.getMessage(Locale.ROOT));
        }
        return errors;
    }

    private static JavaFileObject source(String name, String code) {
        return new SimpleJavaFileObject(URI.create("string:///" + name.replace('.', '/') + ".java"),
                JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return code;
            }
        };
    }

    @Test
    void validMixinCompiles() throws IOException {
        List<String> errors = compile("""
                @NMSMixin(target = Target.class)
                public abstract class M {
                    @Shadow private int secret;
                    @Shadow abstract int helper(int v);
                    @Inject(method = "add", at = @At("HEAD"))
                    private void a(int a, int b, CallbackInfo ci) { }
                    @Inject(method = "<init>", at = @At("TAIL"))
                    private void c(CallbackInfo ci) { }
                    @Inject(method = "greet", at = @At(value = "INVOKE", target = "Ljava/lang/String;length()I"))
                    private void inv(CallbackInfo ci, @Local(index = 2) int x) { }
                    @ModifyArg(method = "add(II)I", index = 1)
                    private int m(int b) { return b; }
                    @Overwrite public String greet(String name) { return name; }
                    @Redirect(method = "add(II)I", at = @At(value = "FIELD", target = "Lnms/Target;counter:I"))
                    private int r(Target t) { return 0; }
                    @ModifyConstant(method = "add(II)I", constant = @Constant(intValue = 3))
                    private int k(int v) { return v; }
                    @WrapOperation(method = "old|add(II)I", at = @At(value = "INVOKE", target = "Lnms/Target;helper(I)I"))
                    private int w(Target t, int v, Operation<Integer> o) { return o.call(t, v); }
                }
                """);
        assertEquals(List.of(), errors);
    }

    @Test
    void missingMethodWithSuggestion() throws IOException {
        List<String> errors = compile("""
                @NMSMixin(target = Target.class)
                public class M {
                    @Inject(method = "gret", at = @At("HEAD"))
                    private void a(CallbackInfo ci) { }
                }
                """);
        assertEquals(1, errors.size(), errors.toString());
        assertTrue(errors.getFirst().contains("Did you mean: greet"), errors.toString());
    }

    @Test
    void inheritedMethodAndWrongDescriptor() throws IOException {
        List<String> errors = compile("""
                @NMSMixin(target = Target.class)
                public class M {
                    @Inject(method = "inherited", at = @At("HEAD"))
                    private void a(CallbackInfo ci) { }
                    @Inject(method = "add(J)", at = @At("HEAD"))
                    private void b(CallbackInfo ci) { }
                }
                """);
        assertEquals(2, errors.size(), errors.toString());
        assertTrue(errors.get(0).contains("inherited from nms.Base"), errors.toString());
        assertTrue(errors.get(1).contains("Available: add(II)I, add(III)I"), errors.toString());
    }

    @Test
    void badSignaturesShadowsAndTargets() throws IOException {
        List<String> errors = compile("""
                @NMSMixin(target = Target.class)
                public abstract class M {
                    @Shadow private String secret;
                    @Shadow private int missing;
                    @Inject(method = "add", at = @At("HEAD"))
                    private void noCi(int a) { }
                    @ModifyArg(method = "add(II)I", index = 5)
                    private int m(int b) { return b; }
                    @Redirect(method = "greet", at = @At(value = "INVOKE", target = "Lnms/Target;nope()V"))
                    private void r(Target t) { }
                    @Redirect(method = "greet", at = @At(value = "FIELD", target = "Lnms/Target;counter:J"))
                    private long f(Target t) { return 0; }
                    @Inject(method = "<init>", at = @At("HEAD"))
                    private void ctor(CallbackInfo ci) { }
                    @ModifyConstant(method = "add(II)I", constant = @Constant(intValue = 3))
                    private long k(long v) { return v; }
                }
                """);
        String all = String.join("\n", errors);
        assertTrue(all.contains("@Shadow field has type"), all);
        assertTrue(all.contains("@Shadow field not found: missing"), all);
        assertTrue(all.contains("must take CallbackInfo"), all);
        assertTrue(all.contains("@ModifyArg index 5"), all);
        assertTrue(all.contains("has no method nope"), all);
        assertTrue(all.contains("has type I, not J"), all);
        assertTrue(all.contains("only support @At(\"TAIL\")"), all);
        assertTrue(all.contains("int handler(int original)"), all);
    }
}

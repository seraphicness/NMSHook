package dev.seraphicness.nmshook.transform;

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.Handle;
import net.bytebuddy.jar.asm.Label;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;
import net.bytebuddy.utility.OpenedClassReader;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal disassembler and line diff for {@code /nmshook dump}: shows, per method, the instructions an
 * instrumentation added or removed (ByteBuddy does not ship ASM's Textifier).
 */
public final class BytecodeDiff {

    private static final String[] OPCODES = opcodeNames();

    private BytecodeDiff() {
    }

    /** Disassembles every method: {@code "name(desc)" -> instruction lines}. */
    public static Map<String, List<String>> disassemble(byte[] classFile) {
        Map<String, List<String>> methods = new LinkedHashMap<>();
        new ClassReader(classFile).accept(new ClassVisitor(OpenedClassReader.ASM_API) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                                             String[] exceptions) {
                List<String> lines = new ArrayList<>();
                methods.put(name + descriptor, lines);
                return new Printer(lines);
            }
        }, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        return methods;
    }

    /**
     * Unified-style diff of the methods that differ between two versions of a class.
     *
     * @return the diff, or a note that nothing differs
     */
    public static String diff(String className, byte[] original, byte[] transformed) {
        Map<String, List<String>> a = disassemble(original);
        Map<String, List<String>> b = disassemble(transformed);
        StringBuilder out = new StringBuilder("--- " + className + " (original)\n+++ " + className
                + " (instrumented)\n");
        int changed = 0;
        for (var e : b.entrySet()) {
            List<String> before = a.getOrDefault(e.getKey(), List.of());
            if (before.equals(e.getValue())) continue;
            changed++;
            out.append("\n@@ ").append(e.getKey()).append(" @@\n");
            for (String line : lineDiff(before, e.getValue())) out.append(line).append('\n');
        }
        for (String removed : a.keySet()) {
            if (!b.containsKey(removed)) out.append("\n@@ ").append(removed).append(" @@ (method removed)\n");
        }
        if (changed == 0) out.append("\n(no method differs)\n");
        return out.toString();
    }

    /** LCS line diff: unchanged lines start with two spaces, others with "- " / "+ ". */
    static List<String> lineDiff(List<String> a, List<String> b) {
        int n = a.size();
        int m = b.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a.get(i).equals(b.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<String> out = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            if (a.get(i).equals(b.get(j))) {
                out.add("  " + a.get(i++));
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                out.add("- " + a.get(i++));
            } else {
                out.add("+ " + b.get(j++));
            }
        }
        while (i < n) out.add("- " + a.get(i++));
        while (j < m) out.add("+ " + b.get(j++));
        return out;
    }

    private static String[] opcodeNames() {
        String[] names = new String[256];
        for (Field f : Opcodes.class.getFields()) {
            String n = f.getName();
            if (f.getType() != int.class || !Modifier.isStatic(f.getModifiers())) continue;
            if (n.startsWith("ACC_") || n.startsWith("T_") || n.startsWith("H_") || n.startsWith("F_")
                    || n.startsWith("V") || n.startsWith("ASM") || n.startsWith("SOURCE_")) continue;
            try {
                int v = f.getInt(null);
                if (v >= 0 && v < 256 && names[v] == null) names[v] = n;
            } catch (IllegalAccessException ignored) {
                // public constant
            }
        }
        return names;
    }

    private static String op(int opcode) {
        String n = opcode >= 0 && opcode < 256 ? OPCODES[opcode] : null;
        return n != null ? n : "OP_" + opcode;
    }

    /** Prints instructions; labels are numbered per method so equal code prints equal lines. */
    private static final class Printer extends MethodVisitor {
        private final List<String> lines;
        private final Map<Label, String> labels = new HashMap<>();

        Printer(List<String> lines) {
            super(OpenedClassReader.ASM_API);
            this.lines = lines;
        }

        private String label(Label l) {
            return labels.computeIfAbsent(l, k -> "L" + labels.size());
        }

        @Override
        public void visitInsn(int opcode) {
            lines.add(op(opcode));
        }

        @Override
        public void visitIntInsn(int opcode, int operand) {
            lines.add(op(opcode) + " " + operand);
        }

        @Override
        public void visitVarInsn(int opcode, int varIndex) {
            lines.add(op(opcode) + " " + varIndex);
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            lines.add(op(opcode) + " " + type);
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
            lines.add(op(opcode) + " " + owner + "." + name + " : " + descriptor);
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
            lines.add(op(opcode) + " " + owner + "." + name + descriptor);
        }

        @Override
        public void visitInvokeDynamicInsn(String name, String descriptor, Handle bsm, Object... args) {
            StringBuilder sb = new StringBuilder("INVOKEDYNAMIC " + name + descriptor + " [" + bsm.getOwner() + "."
                    + bsm.getName());
            for (Object arg : args) sb.append(", ").append(arg instanceof Handle h ? h.getOwner() + "." + h.getName() : arg);
            lines.add(sb.append(']').toString());
        }

        @Override
        public void visitJumpInsn(int opcode, Label label) {
            lines.add(op(opcode) + " " + label(label));
        }

        @Override
        public void visitLabel(Label label) {
            lines.add(label(label) + ":");
        }

        @Override
        public void visitLdcInsn(Object value) {
            lines.add("LDC " + (value instanceof String s ? '"' + s + '"' : value));
        }

        @Override
        public void visitIincInsn(int varIndex, int increment) {
            lines.add("IINC " + varIndex + " " + increment);
        }

        @Override
        public void visitTableSwitchInsn(int min, int max, Label dflt, Label... targets) {
            lines.add("TABLESWITCH " + min + ".." + max);
        }

        @Override
        public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] targets) {
            lines.add("LOOKUPSWITCH " + keys.length + " keys");
        }

        @Override
        public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
            lines.add("MULTIANEWARRAY " + descriptor + " " + numDimensions);
        }

        @Override
        public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
            lines.add("TRYCATCH " + label(start) + " " + label(end) + " -> " + label(handler) + " " + type);
        }
    }
}

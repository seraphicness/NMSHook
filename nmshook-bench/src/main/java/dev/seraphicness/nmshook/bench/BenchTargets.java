package dev.seraphicness.nmshook.bench;

/** One class per scenario, so instrumentation of one scenario never affects another. */
public final class BenchTargets {

    private BenchTargets() {
    }

    public static class Plain {
        public int add(int a, int b) {
            return a + b;
        }
    }

    public static class Idle {
        public int add(int a, int b) {
            return a + b;
        }
    }

    public static class Before {
        public int add(int a, int b) {
            return a + b;
        }
    }

    public static class BeforeAfter {
        public int add(int a, int b) {
            return a + b;
        }
    }

    public static class MixinHead {
        public int add(int a, int b) {
            return a + b;
        }
    }

    public static class Redirected {
        public int add(int a, int b) {
            return Math.max(a, b) + b;
        }
    }

    public static class Wrapped {
        public int add(int a, int b) {
            return Math.max(a, b) + b;
        }
    }

    public static class Unwrapped {
        public int add(int a, int b) {
            return Math.max(a, b) + b;
        }
    }
}

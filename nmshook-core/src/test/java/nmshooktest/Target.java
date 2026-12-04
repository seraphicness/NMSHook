package nmshooktest;

import java.util.List;

/** Stand-in for an NMS class. Lives outside dev.seraphicness.* like real server classes. */
public class Target extends TargetBase {

    public int counter;
    private int secret = 7;
    public static int LIMIT = 3;
    public final String label;

    public Target() {
        this("default");
    }

    public Target(String label) {
        this.label = label;
    }

    public int add(int a, int b) {
        return a + b;
    }

    public int add(int a, int b, int c) {
        return a + b + c;
    }

    public String greet(String name) {
        return "hello " + name;
    }

    public void touch() {
        counter++;
    }

    public static long square(long x) {
        return x * x;
    }

    public int compute(int x) {
        int y = x * 2;
        y = helper(y);
        return y + 1;
    }

    int helper(int v) {
        return v + 10;
    }

    public int sizeOf(List<?> list) {
        return list.size();
    }

    public int maxOf(int a, int b) {
        return Math.max(a, b);
    }

    public boolean flag() {
        return true;
    }

    public int readSecret() {
        return secret;
    }

    public double half(double d) {
        double h = d / 2;
        return h;
    }

    public String chain(String s) {
        String t = s.trim();
        return t.toUpperCase();
    }

    public int bump() {
        counter = counter + 1;
        return counter;
    }

    public int limit() {
        return LIMIT * 2;
    }

    public int cooldown() {
        int base = 20;
        return base + 100000;
    }

    public long bigNumber() {
        return 1L;
    }

    public float scale(float f) {
        return f * 0.5f;
    }

    public String tag() {
        return "plain";
    }

    public int risky(int x) {
        if (x < 0) throw new IllegalArgumentException("negative: " + x);
        return x;
    }

    public int sum3(int a) {
        int b = a + 1;
        int c = b * 2;
        return helper(c);
    }

    public static String hello(String name) {
        return "hi " + name;
    }

    public String callHello() {
        return hello("x");
    }

    public int throwingHelper() {
        return Integer.parseInt(tag());
    }
}

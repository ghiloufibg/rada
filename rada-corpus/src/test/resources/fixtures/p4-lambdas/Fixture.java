import java.util.function.IntBinaryOperator;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;

public class Fixture {
  interface Op {
    int apply(int a, int b);
  }

  interface Len {
    int length(String s);
  }

  interface Maker {
    StringBuilder make();
  }

  interface Adder {
    IntUnaryOperator by(int amount);
  }

  interface Action {
    void run();
  }

  private int base = 100;
  private static int counter;

  static int twice(Op op, int x) {
    return op.apply(x, x);
  }

  static int plain() {
    Op add = (a, b) -> a + b;
    return twice(add, 4);
  }

  static int capturing(int k) {
    Op scaled = (a, b) -> (a + b) * k;
    return twice(scaled, 3);
  }

  int usesThis(int x) {
    IntUnaryOperator f = v -> v + base + x;
    return f.applyAsInt(1);
  }

  static int blockBody(int n) {
    IntUnaryOperator f =
        v -> {
          int r = 0;
          for (int i = 0; i < v; i++) {
            r += i;
          }
          return r + n;
        };
    return f.applyAsInt(5);
  }

  static int methodRefStatic() {
    IntBinaryOperator op = Integer::sum;
    return op.applyAsInt(2, 3);
  }

  static int helper(int a, int b) {
    return a * 10 + b;
  }

  static int methodRefOwn() {
    Op op = Fixture::helper;
    return op.apply(4, 2);
  }

  static int unboundRef(String s) {
    Len len = String::length;
    return len.length(s);
  }

  int instanceMethod(int a, int b) {
    return a - b + base;
  }

  int boundRef() {
    Op op = this::instanceMethod;
    return op.apply(9, 4);
  }

  static String constructorRef() {
    Maker m = StringBuilder::new;
    return m.make().append("ok").toString();
  }

  static int nested(int base) {
    Adder adder = amount -> v -> v + amount + base;
    return adder.by(3).applyAsInt(10);
  }

  static int voidLambda() {
    Action a = () -> counter += 5;
    a.run();
    a.run();
    return counter;
  }

  static boolean predicate(int x) {
    IntPredicate even = v -> v % 2 == 0;
    return even.test(x);
  }

  static int supplier(int x) {
    IntSupplier s = () -> x * x;
    return s.getAsInt();
  }

  static int shadowedNames(int a) {
    int b = 2;
    IntUnaryOperator f =
        c -> {
          int d = c + b;
          return d * a;
        };
    return f.applyAsInt(3);
  }

  public static String run() {
    final Fixture f = new Fixture();
    return new StringBuilder()
        .append(plain()).append('|')
        .append(capturing(5)).append('|')
        .append(f.usesThis(7)).append('|')
        .append(blockBody(1)).append('|')
        .append(methodRefStatic()).append('|')
        .append(methodRefOwn()).append('|')
        .append(unboundRef("abcd")).append('|')
        .append(f.boundRef()).append('|')
        .append(constructorRef()).append('|')
        .append(nested(100)).append('|')
        .append(voidLambda()).append('|')
        .append(predicate(4)).append(predicate(5)).append('|')
        .append(supplier(6)).append('|')
        .append(shadowedNames(4))
        .toString();
  }
}

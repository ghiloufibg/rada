public class Fixture {
  private int base = 10;
  private static int hits;

  class Inner {
    int v = 3;

    int get() {
      return v + base;
    }

    void bump() {
      base++;
    }
  }

  static class Nested {
    int twice(int x) {
      return x * 2;
    }
  }

  interface Greeter {
    String greet(String name);
  }

  int useInner() {
    Inner in = new Inner();
    in.bump();
    return in.get();
  }

  Runnable anonymous(int k) {
    return new Runnable() {
      @Override
      public void run() {
        hits += k + base;
      }
    };
  }

  int local(int k) {
    class Loc {
      int f() {
        return k * 2 + base;
      }
    }
    return new Loc().f();
  }

  static int staticAnonymous(int k) {
    Runnable r =
        new Runnable() {
          int calls;

          @Override
          public void run() {
            calls++;
            hits += k * calls;
          }
        };
    r.run();
    r.run();
    return hits;
  }

  static Greeter greeter(String prefix) {
    return new Greeter() {
      @Override
      public String greet(String name) {
        return prefix.concat(name);
      }
    };
  }

  class Counter {
    private int c;

    int next() {
      return ++c + base;
    }
  }

  int nestedInner() {
    Counter c = new Counter();
    c.next();
    return c.next();
  }

  private int secret() {
    return 99;
  }

  class Peek {
    int look() {
      return secret() + base;
    }
  }

  int privateAccess() {
    return new Peek().look();
  }

  public static String run() {
    Fixture f = new Fixture();
    f.anonymous(5).run();
    return new StringBuilder()
        .append(f.useInner()).append('|')
        .append(hits).append('|')
        .append(f.local(4)).append('|')
        .append(staticAnonymous(3)).append('|')
        .append(greeter("hi ").greet("bob")).append('|')
        .append(f.nestedInner()).append('|')
        .append(f.privateAccess()).append('|')
        .append(new Nested().twice(21))
        .toString();
  }
}

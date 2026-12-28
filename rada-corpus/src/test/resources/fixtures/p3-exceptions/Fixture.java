public class Fixture {
  static class Resource implements AutoCloseable {
    final String name;
    final StringBuilder log;
    final boolean failOnClose;

    Resource(String name, StringBuilder log, boolean failOnClose) {
      this.name = name;
      this.log = log;
      this.failOnClose = failOnClose;
      log.append("open:").append(name).append(';');
    }

    void use(boolean fail) {
      log.append("use:").append(name).append(';');
      if (fail) {
        throw new IllegalStateException("use-".concat(name));
      }
    }

    @Override
    public void close() {
      log.append("close:").append(name).append(';');
      if (failOnClose) {
        throw new IllegalArgumentException("close-".concat(name));
      }
    }
  }

  static int parse(String s) {
    try {
      return Integer.parseInt(s);
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  static String catchAndContinue(String s) {
    String result = "start";
    try {
      result = "parsed".concat(String.valueOf(Integer.parseInt(s)));
    } catch (NumberFormatException e) {
      result = "bad";
    }
    return result.concat("!");
  }

  static String multiCatch(int mode) {
    try {
      if (mode == 0) {
        throw new IllegalStateException("state");
      } else if (mode == 1) {
        throw new IllegalArgumentException("argument");
      } else if (mode == 2) {
        throw new UnsupportedOperationException("unsupported");
      }
      return "none";
    } catch (IllegalStateException | IllegalArgumentException e) {
      return "first:".concat(e.getMessage());
    } catch (RuntimeException e) {
      return "second:".concat(e.getMessage());
    }
  }

  static String nestedTry(int mode) {
    StringBuilder sb = new StringBuilder();
    try {
      sb.append("a");
      try {
        sb.append("b");
        if (mode == 1) {
          throw new IllegalStateException("inner");
        }
        if (mode == 2) {
          throw new IllegalArgumentException("outer");
        }
        sb.append("c");
      } catch (IllegalStateException e) {
        sb.append("[").append(e.getMessage()).append("]");
      }
      sb.append("d");
    } catch (IllegalArgumentException e) {
      sb.append("{").append(e.getMessage()).append("}");
    }
    return sb.toString();
  }

  static String finallyNormal(StringBuilder log) {
    try {
      log.append("body;");
    } finally {
      log.append("finally;");
    }
    return log.toString();
  }

  static String finallyThrows(StringBuilder log) {
    try {
      try {
        log.append("body;");
        throw new IllegalStateException("boom");
      } finally {
        log.append("finally;");
      }
    } catch (IllegalStateException e) {
      log.append("caught:").append(e.getMessage()).append(';');
    }
    return log.toString();
  }

  static int finallyReturn(StringBuilder log, boolean early) {
    try {
      if (early) {
        return 1;
      }
      log.append("late;");
      return 2;
    } finally {
      log.append("cleanup;");
    }
  }

  static String catchFinally(String s) {
    StringBuilder log = new StringBuilder();
    try {
      log.append("try;");
      int n = Integer.parseInt(s);
      log.append(n).append(';');
    } catch (NumberFormatException e) {
      log.append("catch;");
    } finally {
      log.append("finally;");
    }
    log.append("after");
    return log.toString();
  }

  static int finallyInLoop(int n) {
    int total = 0;
    for (int i = 0; i < n; i++) {
      try {
        if (i == 2) {
          continue;
        }
        if (i == 5) {
          break;
        }
        total += i;
      } finally {
        total += 100;
      }
    }
    return total;
  }

  static int overridingReturn() {
    try {
      return 1;
    } finally {
      System.out.print("");
    }
  }

  static String rethrow(int mode) {
    StringBuilder sb = new StringBuilder();
    try {
      try {
        if (mode > 0) {
          throw new IllegalStateException("original");
        }
        sb.append("ok;");
      } catch (IllegalStateException e) {
        sb.append("wrapping;");
        throw new RuntimeException("wrapped:".concat(e.getMessage()), e);
      }
    } catch (RuntimeException e) {
      sb.append(e.getMessage()).append(';').append(e.getCause().getMessage());
    }
    return sb.toString();
  }

  static String tryWithResources(boolean failUse, boolean failClose) {
    StringBuilder log = new StringBuilder();
    try (Resource r = new Resource("r", log, failClose)) {
      r.use(failUse);
    } catch (RuntimeException e) {
      log.append("caught:").append(e.getMessage());
      for (Throwable s : e.getSuppressed()) {
        log.append("+suppressed:").append(s.getMessage());
      }
    }
    return log.toString();
  }

  static String twoResources(boolean failUse) {
    StringBuilder log = new StringBuilder();
    try (Resource a = new Resource("a", log, false);
        Resource b = new Resource("b", log, false)) {
      a.use(false);
      b.use(failUse);
    } catch (IllegalStateException e) {
      log.append("caught:").append(e.getMessage());
    }
    return log.toString();
  }

  static int returnFromResource(StringBuilder log) {
    try (Resource r = new Resource("x", log, false)) {
      r.use(false);
      return 7;
    }
  }

  private static final Object LOCK = new Object();
  private static int counter;

  static int synchronizedBlock(int delta) {
    synchronized (LOCK) {
      counter += delta;
      return counter;
    }
  }

  static void synchronizedThrows(boolean fail) {
    synchronized (LOCK) {
      counter++;
      if (fail) {
        throw new IllegalStateException("inside");
      }
    }
  }

  static String synchronizedCaught() {
    try {
      synchronizedThrows(true);
    } catch (IllegalStateException e) {
      return new StringBuilder().append("caught:").append(e.getMessage()).append(":").append(Thread.holdsLock(LOCK)).toString();
    }
    return "none";
  }

  public static String run() {
    return new StringBuilder()
        .append(parse("42")).append(parse("x")).append('|')
        .append(catchAndContinue("7")).append(catchAndContinue("q")).append('|')
        .append(multiCatch(0)).append(multiCatch(1)).append(multiCatch(2)).append(multiCatch(3)).append('|')
        .append(nestedTry(0)).append(',').append(nestedTry(1)).append(',').append(nestedTry(2)).append('|')
        .append(finallyNormal(new StringBuilder())).append('|')
        .append(finallyThrows(new StringBuilder())).append('|')
        .append(finallyReturn(new StringBuilder(), true)).append(finallyReturn(new StringBuilder(), false)).append('|')
        .append(catchFinally("5")).append(',').append(catchFinally("z")).append('|')
        .append(finallyInLoop(8)).append('|')
        .append(overridingReturn()).append('|')
        .append(rethrow(0)).append(',').append(rethrow(1)).append('|')
        .append(tryWithResources(false, false)).append(',').append(tryWithResources(true, false)).append(',').append(tryWithResources(true, true)).append(',').append(tryWithResources(false, true)).append('|')
        .append(twoResources(false)).append(',').append(twoResources(true)).append('|')
        .append(returnFromResource(new StringBuilder())).append('|')
        .append(synchronizedBlock(3)).append(synchronizedBlock(4)).append('|')
        .append(synchronizedCaught())
        .toString();
  }
}

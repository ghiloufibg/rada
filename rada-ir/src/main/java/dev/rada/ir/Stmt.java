package dev.rada.ir;

import java.util.List;

public sealed interface Stmt {
  /** target is a Var, FieldGet or ArrayGet expression. */
  record Assign(Expr target, Expr value) implements Stmt {}

  /** Variable declaration; init may be null. Created by declaration placement. */
  record Declare(Variable variable, Expr init) implements Stmt {}

  record ExprStmt(Expr expr) implements Stmt {}

  /** value is null for void methods. */
  record Return(Expr value) implements Stmt {}

  /**
   * Evaluated right after a pattern matched: when false, the switch resumes with the next label.
   * Only exists between structuring and pattern switch recovery.
   */
  record Guard(Expr condition) implements Stmt {}

  /** message is null when the assertion has none. */
  record Assert(Expr condition, Expr message) implements Stmt {}

  record Throw(Expr value) implements Stmt {}

  record MonitorEnter(Expr lock) implements Stmt {}

  record MonitorExit(Expr lock) implements Stmt {}

  record Comment(String text) implements Stmt {}

  record If(Expr condition, List<Stmt> thenBranch, List<Stmt> elseBranch) implements Stmt {
    public If {
      thenBranch = List.copyOf(thenBranch);
      elseBranch = List.copyOf(elseBranch);
    }
  }

  record While(Expr condition, List<Stmt> body) implements Stmt {
    public While {
      body = List.copyOf(body);
    }
  }

  record DoWhile(List<Stmt> body, Expr condition) implements Stmt {
    public DoWhile {
      body = List.copyOf(body);
    }
  }

  /** init and update are lists of simple statements; either may be empty. */
  record For(List<Stmt> init, Expr condition, List<Stmt> update, List<Stmt> body) implements Stmt {
    public For {
      init = List.copyOf(init);
      update = List.copyOf(update);
      body = List.copyOf(body);
    }
  }

  record ForEach(Variable variable, Expr iterable, List<Stmt> body) implements Stmt {
    public ForEach {
      body = List.copyOf(body);
    }
  }

  record Labeled(String label, List<Stmt> body) implements Stmt {
    public Labeled {
      body = List.copyOf(body);
    }
  }

  /** label is null for an unlabelled break. */
  record Break(String label) implements Stmt {}

  record Continue(String label) implements Stmt {}

  /** A case with labels; an empty label list means default. */
  record SwitchCase(List<Expr> labels, boolean isDefault, List<Stmt> body) {
    public SwitchCase {
      labels = List.copyOf(labels);
      body = List.copyOf(body);
    }
  }

  record Switch(Expr selector, List<SwitchCase> cases) implements Stmt {
    public Switch {
      cases = List.copyOf(cases);
    }
  }

  record CatchClause(List<java.lang.constant.ClassDesc> types, Variable variable, List<Stmt> body) {
    public CatchClause {
      types = List.copyOf(types);
      body = List.copyOf(body);
    }
  }

  /** resources non-empty means try-with-resources; finallyBlock is null when absent. */
  record Try(
      List<Stmt> resources, List<Stmt> body, List<CatchClause> catches, List<Stmt> finallyBlock)
      implements Stmt {
    public Try {
      resources = List.copyOf(resources);
      body = List.copyOf(body);
      catches = List.copyOf(catches);
      finallyBlock = finallyBlock == null ? null : List.copyOf(finallyBlock);
    }
  }

  record Synchronized(Expr lock, List<Stmt> body) implements Stmt {
    public Synchronized {
      body = List.copyOf(body);
    }
  }
}

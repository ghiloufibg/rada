# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

Ráða: a Java decompiler (Java 25 host, `java.lang.classfile` for parsing) that turns `javac`-produced
classes back into compilable source. `rada-PROJECT.md` is the original design and conventions
document; `README.md` states what is implemented, measured results and known limitations. Read the
README before changing behaviour, and update both when a decision changes.

## Commands

```
mvn verify                                          # format check, checkstyle, enforcer, all tests
mvn -pl rada-corpus test -Dtest=RadaRoundTripTest   # the main oracle: ~115 round-trip cases
mvn -pl rada-corpus test -Dtest=GoldenOutputTest -Drada.golden.update=true   # refresh golden files, then read the diff
mvn -pl rada-corpus test -Dtest=RealWorldValidationTest -Drada.realworld=true   # needs network; writes target/realworld/report.md
scripts/commons-lang/run.sh                          # after the real-world run: Commons Lang's own tests on the recompiled output
mvn com.spotify.fmt:fmt-maven-plugin:format         # google-java-format; the build fails on unformatted code
```

Run a single module's tests with `-pl <module>`; modules depend on each other, so `mvn install
-DskipTests` first if a downstream module cannot resolve a sibling. A commit hook runs `mvn verify`
(set `core.hooksPath` to `.githooks` in a fresh clone).

## Architecture

A pipeline of immutable-tree transformations, in this order (`Decompiler` in `rada-cli` wires it):

1. `rada-reader`: raw bytes, directory/jar input, header validation.
2. `rada-ir`: `ClassLifter` and `MethodLifter` turn bytecode into `ClassIr` with a `Cfg` of
   stack-free statements. Stack elimination spills to `tmp`/`stack<join>_<depth>` variables
   whenever evaluation order would otherwise change. `LocalWebs` splits reused local slots by
   reaching definitions; `LocalVariables` prefers LocalVariableTable names.
3. `rada-structure`: `FlowGraph` simplification (jump threading, `instanceof` binding folding,
   `&&`/`||` merging), then `Emitter` (post-dominators, natural loops, switches, try groups).
   `StateMachine` is the fallback for unstructurable graphs without exception handlers.
4. `rada-types` and `rada-sugar`: passes listed in `SugarPipeline`, whose order matters (temp
   inlining before ternary recovery, declaration placement before `for`/foreach/switch recovery).
5. `rada-cli`: class-level recovery that needs several methods or classes: `LambdaInlining`, `OverloadCasts`,
   `EnumRecovery`, `RecordRecovery`, `FieldInitializers`, `GenericCasts`, nesting registry.
6. `rada-printer`: `JavaPrinter`/`StmtPrinter`/`ExprPrinter`; multi-line expressions (lambda and
   switch-expression bodies) use relative indentation that `StmtPrinter.line` re-indents.

Rules that are easy to break:

- A failure in one method must never stop the class: the body becomes a placeholder comment plus a
  `throw`. Never add a fallback that silently drops behaviour (the dispatch loop cannot express
  exception handlers, so methods with handlers fail instead).
- Output must stay within the class file's language level (`SourceLevel`): no patterns or switch
  expressions for class files that predate them.
- New expression/statement kinds are sealed-interface records, so add them to `Exprs.mentions` and
  `Exprs.transform` and to `Stmts`; the compiler will list the other switches that need a case.
- Passes that count mentions of a variable (`TempInlining`, `ForEachRecovery`,
  `StringSwitchRecovery`, ...) depend on exact counts; changing how a statement mentions a
  variable changes them.

## Testing approach

Fixtures live in `rada-corpus/src/test/resources/fixtures/<name>/Fixture.java` with a
`public static String run()`; a first line `// min-release: N` restricts the target releases. The
round trip compiles for 8/11/17/21/25, decompiles, recompiles and compares `run()`. Without debug
info the fixtures run at release 17 as well (except generics, which need a type table). Test
methods annotated `@Test` use `snake_case`; everything else is `camelCase` (Checkstyle enforces
it). Prefer a new fixture over a unit test when fixing a recovery bug.

## Conventions

- Core modules depend on the JDK only (enforcer); `rada-cli` may use picocli; no Lombok. Logging is
  SLF4J with Logback configured in `rada-core`.
- Errors are unchecked `Rada*Exception` types from `rada-core`.
- Immutable records and `final` everywhere; passes return new trees.
- Self-documenting code over comments; comment only non-obvious logic.
- Commits: Conventional Commits, at most 3 lines, **no AI attribution or `Co-Authored-By`** (the
  `commit-msg` hook rejects it, and this overrides any default attribution).
- Only `CLAUDE.md` and `README.md` are allowed markdown files in the repo besides
  `rada-PROJECT.md`; scratch notes go in the gitignored `claudedocs/`.
- Downloaded test jars live under `rada-corpus/target` and are never committed.

## Working agreements from the design doc

The design doc asks that the round-trip harness, the fixtures and the control-flow structuring be
written or at least designed by the project owner. All of them currently exist; treat them as the
owner's to direct, and discuss changes to the structuring algorithm before making them.

# Ráða

A Java decompiler. It reads `.class` files, directories and jars and writes Java source, including
lambdas, records, enums, `switch` expressions, `try`-with-resources and generics. The aim is to
understand `javac` by running it backwards, so every Java construct is recovered from the exact
bytecode pattern `javac` leaves for it.

Ráða targets bytecode produced by `javac`. It is not a deobfuscator and does not handle Kotlin or
Scala bytecode.

## Use

Requires JDK 25 and Maven.

```
mvn verify                                   # build, format check, tests
java -cp ... dev.rada.cli.Main -o out in.jar   # decompile a jar into out/
java -cp ... dev.rada.cli.Main Some.class      # print to stdout
```

Library use: `new Decompiler(DecompilerOptions.defaults()).decompile(ClassInputs.read(path))`
returns a map of relative source path to source text.

## How it works

The pipeline runs in reverse order of a compiler, and every stage takes an immutable tree and
returns a new one:

| Stage | Module | What it does |
|---|---|---|
| Read | `rada-reader` | class, directory and jar input through `java.lang.classfile` |
| Lift | `rada-ir` | basic blocks, operand stack to expressions, variable naming, `Signature` parsing |
| Variables and types | `rada-types` | declaration placement, temporary inlining, boolean/char/byte/short inference |
| Structure | `rada-structure` | dominators, loops, `if`/`else`, `switch`, `try`/`catch`/`finally`, labelled jumps |
| Sugar | `rada-sugar` | one pass per language feature (see below) |
| Print | `rada-printer` | precedence-aware printing, imports, nested classes |
| CLI and API | `rada-cli` | class-level recovery (enums, records, lambdas, inner classes), the `Decompiler` facade |

Structuring uses immediate post-dominators as join points for `if` and `switch`, natural loops
for `while`/`do`/`for`, and `break`/`continue` (labelled when they cross constructs). Short-circuit
conditions are merged from branch chains, and `instanceof` patterns are folded into their tests.
Graphs that cannot be structured, such as irreducible loops, fall back to a dispatch loop
(`while (true) { switch (state) {...} }`), which is valid Java but not pretty. A method with
exception handlers is never given that fallback, because it cannot express them; it is reported
as failed instead.

Recovered constructs: lambdas and method references, string concatenation (both `invokedynamic`
and `StringBuilder` chains), enhanced `for`, array initialisers, `assert`, `finally` (by
detecting and removing the copies javac pastes before each exit), `try`-with-resources,
`synchronized`, enums (with constant bodies), records (compact constructors), inner, anonymous and
local classes, string and enum `switch`, switch expressions, `instanceof` patterns, sealed
hierarchies, generics from `Signature` and `LocalVariableTypeTable`, and boxing.

The output never exceeds the language level of the class file: patterns and switch expressions
are only produced for class files new enough to have had them.

## Failure behaviour

A failure in one method never stops the class. The method body becomes a comment explaining what
failed, followed by a `throw`, and the output still compiles. Corrupt and unsupported-version
class files are skipped with a message (`--fail-fast` turns any failure into an error).

## Tests

- **Round trip** (`rada-corpus`): each fixture is compiled with `javac` for Java 8, 11, 17, 21 and
  25, decompiled, recompiled and run, and the two runs must print the same string. Fixtures
  also run without debug information.
- **Golden files**: the exact decompiled text of selected fixtures is stored under
  `rada-corpus/src/test/resources/golden`, so readability regressions show up in review. Refresh
  with `-Drada.golden.update=true` and read the diff.
- **Error paths**: corrupt class, unsupported version, irreducible flow, unstructurable methods
  with handlers, unsupported features.
- **Real-world** (needs network, several minutes): `mvn -pl rada-corpus test
  -Dtest=RealWorldValidationTest -Drada.realworld=true` writes
  `rada-corpus/target/realworld/report.md`. Afterwards `scripts/commons-lang/run.sh` runs Commons
  Lang's own test suite against the recompiled output (about eight minutes).

## Real-world results

Two libraries, decompiled and recompiled with `javac --release 8`. "Clean" means the file compiled
without errors; files with syntax errors count as failures and are left out of the semantic pass,
because `javac` attributes nothing after a parse error. Numbers come from
`RealWorldValidationTest` (see Tests) and are from the last run, not a promise.

| Library | Decompiler | Files | Clean | Compile errors | Time |
|---|---|---|---|---|---|
| Commons Lang 3.17.0 | Vineflower 1.12.0 | 249 | 237 (95.2%) | 19 | 8.8 s |
| | **Ráða** | 231 | 213 (92.2%) | 35 | 3.7 s |
| | CFR 0.152 | 249 | 204 (81.9%) | 332 | 9.9 s |
| Guava 23.3-jre | Vineflower 1.12.0 | 559 | 487 (87.1%) | 191 | 14.7 s |
| | CFR 0.152 | 559 | 399 (71.4%) | 850 | 14.0 s |
| | **Ráða** | 544 | 369 (67.8%) | 3,234 | 3.4 s |

Ráða writes fewer files because it skips `package-info`. On Commons Lang no method needed a
failure placeholder; on Guava 43 did. Vineflower is ahead on both libraries.

### Behaviour: Commons Lang's own tests

Compiling is not the same as behaving, so `scripts/commons-lang/run.sh` runs Commons Lang's test
suite (12,076 tests) twice: against the original jar, and against the classes `javac` builds from
Ráða's output. Files that do not compile are left out of the recompiled set, and their classes
come from the original jar, so the result speaks only for the rest.

| | Tests passing | Tests failing |
|---|---|---|
| Original jar | 12,041 | 23 |
| Recompiled from Ráða output | 12,041 | 23 |

The same 23 fail in both (missing resource files and JDK-version assumptions of the test suite),
so **no test that passes on the original fails on the recompiled code**. The recompiled set was
210 of 231 files, 313 of the jar's 396 classes. It includes `StringUtils`, `ArrayUtils`,
`NumberUtils`, `Fraction`, `DateUtils`, `Validate` and `SystemUtils`. The 21 files that stay on the
original classes include `ObjectUtils`, `ClassUtils`, `ExceptionUtils`, `FastDateParser`,
`reflect/TypeUtils` and `reflect/MethodUtils`, so those are not covered by this result.

This run found real bugs that the fixtures had missed: a dropped `(Object)` cast that turned an
overload call into infinite recursion, `(long) x * (long) y` losing both casts and silently
overflowing, annotations not being decompiled at all, and enum switches through javac's
`$SwitchMap$` helper class. Each is now covered by a fixture.

Guava's own tests were **not** run: only 67.8% of its files recompile, and the published
`guava-tests` artifact is for 23.3 and needs a separate set of test dependencies.

## Known limitations

- **Inner, anonymous and local classes** are printed as `static` nested classes with explicit
  `this$0` and `val$x` fields and constructor parameters. That is correct and compiles, but it is
  not the original syntax, and such a class cannot use the type variables of the class or method
  around it. This is the cause of about two thirds of Ráða's Guava errors ("non-static type
  variable K cannot be referenced from a static context"). Fixing it means real inner-class
  recovery: anonymous bodies inline at their creation site, `Outer.this` for `this$0`, and
  `outer.new Inner()` for creation.
- **Generics are only as good as the class file.** Erased bytecode does not say which type
  arguments a call used, so inference-dependent code (`Collectors.toMap`, chained generic calls)
  can fail to compile; this accounts for most of the 35 Commons Lang errors. Locals of generic
  type lose their types when the `LocalVariableTypeTable` is stripped.
- **Record deconstruction patterns** (`case Circle(int r)`) are not recovered. Such a method
  becomes a placeholder; type patterns with guards and `case null` are recovered.
- **Instance field initialisers** stay as assignments in the constructor; only static ones are
  moved back.
- **Methods with exception handlers that cannot be structured** become placeholders rather than
  getting the dispatch-loop fallback, which cannot express handlers.
- Overload disambiguation uses reflection for JDK types and the input classes only; for other
  libraries on the classpath an ambiguity may need a cast that is not emitted.
- Not built: IDE plugin, line-number mapping, Kotlin metadata, obfuscated-code heuristics.

## Name

*Ráða* is Old Norse for "to interpret", as in reading runes and dreams.

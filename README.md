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
  `rada-corpus/target/realworld/report.md`.

## Real-world results

Apache Commons Lang 3.17.0 (395 classes), decompiled and recompiled with `javac --release 8`.
Files with syntax errors are counted as failures and left out of the semantic pass, because
`javac` attributes nothing after a parse error. "Clean" means the file compiled without errors.
This measures whether the output compiles. **It does not measure behaviour**: Commons Lang's own
test suite was not run against the recompiled code.

| Decompiler | Source files | Clean | Compile errors | Time |
|---|---|---|---|---|
| Vineflower 1.12.0 | 249 | 237 (95.2%) | 19 | 9.2 s |
| **Ráða** | 231 | 199 (86.1%) | 83 | 2.6 s |
| CFR 0.152 | 249 | 204 (81.9%) | 332 | 8.0 s |

Ráða writes 18 fewer files because it skips `package-info` classes. Ten methods were replaced by
a failure placeholder. Vineflower is clearly ahead on this metric.

Ráða's remaining errors are mostly generics (inference that the erased bytecode cannot show),
member-ized inner classes that need an outer type variable, and a few methods that fall back to
the dispatch loop.

## Known limitations

- **Pattern-matching `switch`** (`case Circle c ->`) is not recovered. It compiles to
  `SwitchBootstraps.typeSwitch` with restart indices; such a method becomes a placeholder.
- **Generics without debug information**: locals of generic type lose their types when the
  `LocalVariableTypeTable` is stripped, so output for such classes can fail to compile.
- **Inner, anonymous and local classes** are printed as static nested classes with explicit
  `this$0` and `val$x` fields. This is correct and always compiles, but it is not the original
  syntax, and it cannot refer to the outer class's type variables.
- **Instance field initialisers** stay as assignments in the constructor; only static ones are
  moved back.
- Not built: IDE plugin, line-number mapping, Kotlin metadata, obfuscated-code heuristics.

## Name

*Ráða* is Old Norse for "to interpret", as in reading runes and dreams.

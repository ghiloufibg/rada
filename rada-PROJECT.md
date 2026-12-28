# Ráða

A Java decompiler: it turns compiled `.class` and `.jar` files back into readable, compilable Java source, including modern features like lambdas, records, enhanced `switch` and pattern matching.

## Goal

Understand exactly how `javac` translates Java into bytecode, by doing the translation in reverse. Every Java construct leaves a recognisable trace in bytecode: a `for-each` loop becomes an iterator pattern, a string `switch` becomes a `hashCode` switch followed by `equals` checks, a lambda becomes an `invokedynamic` call and a hidden method, a `finally` block is copied onto every exit path. A decompiler must recognise all of them.

The design lessons: a multi-stage compiler pipeline (in reverse), graph algorithms on control flow, type inference, and the trade-off between perfect correctness and readable output.

## Non-goals

- Not a deobfuscator. Obfuscated code (renamed members, junk instructions, broken control flow) is out of scope; Ráða must not crash on it, but may produce poor output.
- Not a decompiler for Kotlin, Scala or other JVM languages. Their bytecode follows different patterns. Ráða targets bytecode produced by `javac`.
- Not an IDE plugin in v1. A CLI and a library API.
- Not built on another decompiler (CFR, Vineflower, Procyon). They are allowed in test scope only, for comparison.

## Host language

**Java 25** (LTS).

- **Class-File API** (`java.lang.classfile`, final since JDK 24): reads class files, constant pools, attributes and bytecode. Parsing the format by hand is already covered by Skald; here the learning target is what comes after parsing.
- **Sealed interfaces and records**: the intermediate representation (expressions, statements, control-flow nodes) and the final Java syntax tree.
- **Pattern matching for switch**: every pass is a transformation over sealed trees.
- **Structured concurrency**: decompiling the classes of a jar in parallel.

## The decompilation pipeline

1. **Read**: load the class with the Class-File API: methods, bytecode, constant pool, and attributes such as `LineNumberTable`, `LocalVariableTable`, `Signature` (generics), `InnerClasses`, `NestMembers`, `Record`, `PermittedSubclasses`, `BootstrapMethods`.
2. **Control-flow graph**: split bytecode into basic blocks, connect jumps and exception handlers.
3. **Stack elimination**: the JVM is a stack machine; Java is not. Simulate the operand stack to turn instructions into expressions and assignments to temporary variables, then merge temporaries back into nested expressions where it is safe.
4. **Variables and types**: split and merge local variable slots, which `javac` reuses for different variables. Infer each variable's type from how it is used, use `LocalVariableTable` names when present, and restore generics from `Signature` attributes.
5. **Control-flow structuring**: the hardest part. Bytecode only has jumps; Java has `if`, `while`, `do-while`, `for`, `switch`, `break`, `continue` and labelled blocks. Using dominator trees and loop detection, rebuild structured code. Code that cannot be structured cleanly falls back to labelled blocks with `break`, which is still valid Java, never to invalid `goto`.
6. **Exception handling**: rebuild `try/catch/finally` from exception tables. `javac` copies a `finally` block onto every exit path, so the copies must be detected and merged back into one block. `try-with-resources` follows its own recognisable pattern.
7. **Sugar recovery**: rewrite low-level patterns back into the Java features that produced them (see below).
8. **Printing**: produce formatted Java source, with imports, inner classes in place and a header noting the decompiler version.

## Java features to recover

| Feature | What `javac` produces |
|---|---|
| Lambdas and method references | `invokedynamic` with `LambdaMetafactory` and a hidden `lambda$...` method |
| String concatenation (JDK 9+) | `invokedynamic` with `StringConcatFactory` |
| Records | Fields, accessors, and `equals`/`hashCode`/`toString` through `ObjectMethods` |
| Pattern matching `switch` | `invokedynamic` with `SwitchBootstraps.typeSwitch` |
| `switch` on strings | `hashCode` switch, then `equals`, then a second switch |
| `switch` on enums | A synthetic `$SwitchMap$` array in a helper class |
| Enhanced `for` | Iterator calls or an indexed array loop |
| `try-with-resources` | Nested try blocks with `close` and `addSuppressed` |
| Autoboxing | `valueOf` and `xxxValue` calls |
| `assert` | A synthetic `$assertionsDisabled` field |
| Inner and anonymous classes | `this$0` fields, captured variables as constructor parameters |
| Enums | `$VALUES` array, `values()` and `valueOf()` methods |
| Sealed classes | `PermittedSubclasses` attribute |

Support is checked against class files compiled for every LTS target: 8, 11, 17, 21 and 25, since the patterns changed over time (synthetic accessors before nestmates in JDK 11, `StringBuilder` concatenation before JDK 9).

## Architecture

- `rada-core`: shared types, exceptions, configuration.
- `rada-reader`: class and jar loading through the Class-File API, class hierarchy for type inference.
- `rada-ir`: intermediate representation, control-flow graph, stack elimination.
- `rada-types`: variable splitting, type inference, generics restoration.
- `rada-structure`: dominator trees, loop detection, control-flow structuring, exception handler reconstruction.
- `rada-sugar`: one pass per Java feature to recover.
- `rada-printer`: Java source printer and import management.
- `rada-cli`: decompile a class, a directory or a jar, with output to a directory.
- `rada-corpus`: fixture sources compiled for each Java target, used by the tests.

Each stage takes an immutable tree and returns a new one, so every stage can be tested alone and its output inspected.

## Phases

### Phase 1: Straight-line code (weeks 1–2)
- Reading classes, control-flow graph, stack elimination.
- Methods without branches decompiled correctly: arithmetic, field access, calls, object creation, arrays.
- The round-trip test harness (see Testing) working from day one.

### Phase 2: Control flow (weeks 3–4)
- Dominator trees, loops, `if/else`, `break`, `continue`, labelled blocks.
- Variable splitting and type inference.

### Phase 3: Exceptions (week 5)
- `try/catch`, `finally` with copy detection, `try-with-resources`, `synchronized` blocks.

### Phase 4: Modern Java (weeks 6–7)
- Lambdas, method references, string concatenation, records, enums, inner classes.
- String and enum `switch`, switch expressions, pattern matching `switch`, `instanceof` patterns.
- Generics from signatures.

### Phase 5: Real code (week 8)
- Decompile open-source jars (for example Apache Commons Lang and Guava), recompile, and run their tests.
- Readability comparison with CFR and Vineflower on the same classes, published in the README.

### Phase 6: Stretch goals
- An IntelliJ plugin or a Language Server so editors can show decompiled sources.
- Line number mapping, so stack traces point to the right lines in decompiled code.
- Kotlin metadata awareness.
- Partial output for obfuscated code.

## Testing

- **Round trip**: the main oracle. For each fixture: compile it with `javac`, decompile it with Ráða, recompile the output, and run the fixture's own tests against the recompiled classes. They must compile and behave identically. Run for every target version (8, 11, 17, 21, 25).
- **Fixture corpus**: small Java files, one per feature and edge case: nested loops with `break` to outer labels, `finally` with `return`, lambdas capturing variables, switch fall-through, ternaries inside conditions, and so on.
- **Real-world corpus**: open-source jars whose test suites must pass on recompiled decompiled code.
- **Golden files**: for selected fixtures, the expected decompiled source is stored and compared, so readability regressions are caught, not only correctness.
- **Comparison**: CFR and Vineflower in test scope, on the same classes, to spot cases where they produce clearly better output.
- **Error paths**: corrupt class file, unsupported class file version, missing referenced classes (type inference must degrade gracefully), irreducible control flow, code without debug attributes.

## Working with Claude Code

- **Write the round-trip harness and the fixture corpus yourself.** Each fixture is a precise spec of a Java feature, and the harness checks every generated pass.
- **Write the control-flow structuring by hand**, or design it on paper before asking Claude: dominators, loop detection and the `if/else` recovery rules. It is the heart of every decompiler, and the published literature (for example the "No More Gotos" paper) is worth reading first.
- **One feature per session**: compile a fixture, look at the bytecode with `javap -c -v`, understand the pattern, then implement the recovery.

## Tooling & conventions

- **Build tool**: Maven.
- **Code formatting**: Google Java Format, enforced (e.g. `fmt-maven-plugin`), run in CI and as a pre-commit hook.
- **Git hooks**:
  - `commit-msg` hook rejecting any commit message that mentions an AI assistant (Claude, Copilot, ChatGPT, etc.).
  - Commit messages follow Conventional Commits style: prefix (`feat`, `fix`, `chore`, `refactor`, `docs`, `test`, ...), short subject, max 3 lines total.
  - `pre-commit` hook running `mvn verify` (build + tests) and blocking the commit on failure.
- **Code style**: clean, self-documenting code (clear names, small methods) preferred over Javadoc/comments. Add a comment only where logic is genuinely complex or non-obvious (e.g. structuring rules, `finally` copy detection, slot reuse by `javac`, version-specific bytecode patterns). Applies to test code as well as production code.
- **Naming convention**: standard Java `camelCase` for all regular methods. Only test methods annotated `@Test` use `snake_case`, for readable test names. Enforced via a Checkstyle `MethodName` rule scoped to `@Test`-annotated methods, not Google Java Format.
- **Test coverage**: tests must cover both normal/happy paths and exception/error paths (see Testing), not just the success case.
- **Error types**: Ráða-specific failures use dedicated unchecked exception types in `rada-core` (e.g. `RadaClassReadException`, `RadaStructuringException`, `RadaTypeInferenceException`, `RadaPrintException`), all extending `RuntimeException`. No checked exceptions anywhere in the project. A failure in one method must never stop the rest of the class: the method body is replaced by a comment explaining what failed, and decompilation continues.
- **Immutability**: immutable data structures (records, `List.of`/unmodifiable collections) preferred over mutable ones wherever feasible. Every intermediate tree is immutable; passes produce new trees rather than mutating in place.
- **References**: use `final` for variables, fields, and parameters wherever possible.
- **Dependencies**: core modules use only the JDK, enforced by `maven-enforcer-plugin`. `rada-cli` may use picocli. No Lombok. Test scope only: JUnit 5, AssertJ, CFR and Vineflower for comparison.
- **Logging**: SLF4J API with Logback as the binding, configured once in `rada-core` and inherited by all modules.
- **Project structure**: multi-module Maven project, as listed in Architecture.
- **Repo hygiene**: commit only essential source code and config files. No generated reports or ad-hoc markdown files, except `CLAUDE.md` and `README.md`. A `claudedocs/` folder is gitignored. Third-party jars used for testing are downloaded by the build, not committed.

## Naming

Norse/Viking naming line, consistent with the other projects. *Ráða* is Old Norse for "to interpret" — reading runes and dreams, turning signs back into meaning. Ráða reads the runes the compiler carved and gives back the meaning behind them.

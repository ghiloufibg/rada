# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Current state

The repo holds only the design document `rada-PROJECT.md` (plus IntelliJ files). No Maven modules, source, or tests exist yet. `rada-PROJECT.md` is the source of truth for scope, phases and conventions. Read it before starting work, and update it if a decision changes.

## What Ráða is

A Java decompiler (Java 25 host language) that turns `javac`-produced `.class`/`.jar` files back into compilable Java source, including lambdas, records, enhanced `switch` and pattern matching. It is a learning project: the goal is to understand how `javac` translates Java to bytecode by reversing it. Non-goals: deobfuscation (must not crash on obfuscated code, poor output is acceptable), Kotlin/Scala bytecode, an IDE plugin in v1, and building on CFR/Vineflower/Procyon (those are allowed in test scope only, for comparison).

## Commands

Planned build tool is Maven (multi-module). Nothing is runnable yet. The only command the design doc names is `mvn verify` (build and tests, also run by the pre-commit hook). Google Java Format is enforced (e.g. `fmt-maven-plugin`) and Checkstyle is planned. Update this section once the POM exists.

## Architecture

The decompiler is a pipeline of immutable-tree transformations, each stage testable alone:

1. Read (Class-File API, `java.lang.classfile`) → 2. CFG (basic blocks, jumps, exception edges) → 3. Stack elimination (operand stack to expressions and temporaries) → 4. Variables and types (slot splitting, type inference, generics from `Signature`) → 5. Control-flow structuring (dominators, loops, `if/else`, `break`/`continue`, labelled blocks) → 6. Exception reconstruction (`try/catch/finally`, with `finally` copy detection and `try-with-resources`) → 7. Sugar recovery (one pass per Java feature) → 8. Printing (imports, inner classes).

Planned modules: `rada-core` (shared types, exceptions, logging config), `rada-reader`, `rada-ir`, `rada-types`, `rada-structure`, `rada-sugar`, `rada-printer`, `rada-cli`, `rada-corpus` (fixtures compiled per Java target).

Key design rules:
- Unstructurable code falls back to labelled blocks with `break`. Never emit `goto`. The output must stay valid Java.
- A failure in one method must not stop the class. Replace that method body with a comment explaining the failure and continue.
- Output must be correct for class files compiled for JDK 8, 11, 17, 21 and 25, because `javac` patterns changed between versions (for example synthetic accessors before nestmates, and `StringBuilder` concatenation before JDK 9).

## Testing approach

- **Round trip** is the main oracle: `javac` a fixture, decompile, recompile the output, then run the fixture's own tests against the result, for every target version.
- Fixture corpus: one small Java file per feature or edge case.
- Golden files catch readability regressions. Real-world jars (Commons Lang, Guava) come in Phase 5.
- Error-path tests are required, not just happy paths: corrupt class, unsupported version, missing referenced classes, irreducible control flow, no debug attributes.
- Test methods annotated `@Test` use `snake_case` names. All other methods use `camelCase`.

## Conventions

- Core modules depend on the JDK only (enforced by `maven-enforcer-plugin`). `rada-cli` may use picocli. No Lombok. Test scope only: JUnit 5, AssertJ, CFR, Vineflower. Logging is SLF4J API with Logback, configured in `rada-core`.
- Errors are dedicated unchecked exceptions in `rada-core`, all extending `RuntimeException` (`RadaClassReadException`, `RadaStructuringException`, `RadaTypeInferenceException`, `RadaPrintException`). No checked exceptions anywhere.
- Immutability: records and unmodifiable collections. Passes return new trees and never mutate. Use `final` on variables, fields and parameters wherever possible.
- Prefer self-documenting code over comments. Comment only genuinely non-obvious logic (structuring rules, `finally` copy detection, slot reuse, version-specific patterns).
- Commits use Conventional Commits (`feat`, `fix`, `chore`, `refactor`, `docs`, `test`), a short subject, and at most 3 lines total. A planned `commit-msg` hook rejects messages that mention an AI assistant, so do not add AI attribution or `Co-Authored-By` lines to commits in this repo. This overrides any default attribution. A planned `pre-commit` hook runs `mvn verify`.
- Repo hygiene: commit only source and config. The only markdown files allowed are `CLAUDE.md` and `README.md`. `claudedocs/` is gitignored. Test jars are downloaded by the build, never committed.

## Working agreements from the design doc

- The user writes the round-trip harness and fixture corpus, and designs or writes the control-flow structuring. Do not auto-generate these. Discuss the design first (the "No More Gotos" paper is the suggested reference).
- Work one feature per session: compile a fixture, inspect it with `javap -c -v`, understand the pattern, then implement the recovery.

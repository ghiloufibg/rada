#!/bin/bash
# Runs Apache Commons Lang's own test suite twice: against the original jar, and against the
# classes that javac produces from Rada's decompiled sources (the "overlay"), then lists the tests
# that pass on the original but fail on the overlay.
#
# Needs: a prior `mvn -pl rada-corpus test -Dtest=RealWorldValidationTest -Drada.realworld=true`,
# which writes the decompiled sources to rada-corpus/target/realworld/commons-lang3-3.17.0/rada-src.
# Files that do not recompile are left out of the overlay, so their classes come from the original
# jar. The script prints how many files that is; the result only speaks for the rest.
set -e
cd "$(dirname "$0")/../.."
ROOT=$(pwd)
VERSION=3.17.0
BASE=https://repo1.maven.org/maven2/org/apache/commons/commons-lang3/$VERSION
SRC=$ROOT/rada-corpus/target/realworld/commons-lang3-$VERSION/rada-src
WORK=$ROOT/rada-corpus/target/realworld/commons-lang-tests
SEP=':'; case "$OSTYPE" in msys*|cygwin*) SEP=';' ;; esac

[ -d "$SRC" ] || { echo "no decompiled sources at $SRC; run RealWorldValidationTest first" >&2; exit 1; }
mkdir -p "$WORK/cache" "$WORK/lib"

for f in commons-lang3-$VERSION.jar commons-lang3-$VERSION-tests.jar; do
  [ -f "$WORK/cache/$f" ] || curl -sf -o "$WORK/cache/$f" "$BASE/$f"
done
if [ -z "$(ls "$WORK/lib" 2>/dev/null)" ]; then
  mvn -q -B -f scripts/commons-lang/pom.xml dependency:copy-dependencies -DoutputDirectory="$WORK/lib"
  # junit-pioneer drags in older JUnit jars that clash with the console launcher's own
  rm -f "$WORK"/lib/junit-jupiter-*.jar "$WORK"/lib/junit-platform-commons* \
        "$WORK"/lib/junit-platform-engine* "$WORK"/lib/junit-platform-launcher* \
        "$WORK"/lib/opentest4j* "$WORK"/lib/apiguardian*
fi

# Recompile, dropping the files with errors until the rest compiles cleanly.
cd "$SRC/.."
find rada-src -name '*.java' | sort > "$WORK/current.txt"
total=$(wc -l < "$WORK/current.txt")
for round in 1 2 3 4 5 6 7 8 9 10; do
  rm -rf "$WORK/overlay"; mkdir -p "$WORK/overlay"
  javac --release 8 -proc:none -nowarn -Xmaxerrs 100000 -encoding UTF-8 \
    -cp "$WORK/cache/commons-lang3-$VERSION.jar" -d "$WORK/overlay" @"$WORK/current.txt" \
    > "$WORK/javac.txt" 2>&1 || true
  grep 'error:' "$WORK/javac.txt" | sed 's/:[0-9]*: error:.*//' | tr '\' '/' | sort -u > "$WORK/bad.txt"
  [ -s "$WORK/bad.txt" ] || break
  grep -v -x -F -f "$WORK/bad.txt" "$WORK/current.txt" > "$WORK/next.txt" || true
  mv "$WORK/next.txt" "$WORK/current.txt"
done
echo "decompiled $total files; $(wc -l < "$WORK/current.txt") recompile cleanly and are in the overlay"
echo "overlay classes: $(find "$WORK/overlay" -name '*.class' | wc -l)"

cd "$WORK"
OPENS="--add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED
 --add-opens java.base/java.text=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED
 --add-opens java.base/java.net=ALL-UNNAMED --add-opens java.base/java.lang.reflect=ALL-UNNAMED
 --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.base/java.time=ALL-UNNAMED
 --add-opens java.base/sun.util.calendar=ALL-UNNAMED --add-opens java.base/java.nio=ALL-UNNAMED
 -Duser.language=en -Duser.country=US"
LIBS=$(ls lib/*.jar | tr '\n' "$SEP")
for variant in base overlay; do
  prefix=""; [ "$variant" = overlay ] && prefix="overlay$SEP"
  rm -rf "reports_$variant"
  java $OPENS -cp "${prefix}cache/commons-lang3-$VERSION.jar${SEP}cache/commons-lang3-$VERSION-tests.jar${SEP}$LIBS" \
    org.junit.platform.console.ConsoleLauncher execute \
    --scan-classpath "cache/commons-lang3-$VERSION-tests.jar" --disable-banner --details=none \
    --reports-dir="reports_$variant" > "run_$variant.log" 2>&1 || true
  echo "== $variant"; grep -E 'tests (found|successful|failed)' "run_$variant.log"
done
java "$ROOT/scripts/commons-lang/Triage.java"

#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
mkdir -p build/park
: "${JAVA_HOME:=$HOME/.pico/primer-cli/jdk/jdk-21.0.13.1+2/Contents/Home}"
m="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
cp=''
for jar in "$m"/org.jetbrains.kotlin/{kotlin-compiler-embeddable,kotlin-stdlib,kotlin-script-runtime}/2.1.20/*/*.jar "$m"/org.jetbrains.kotlin/kotlin-reflect/1.6.10/*/*.jar "$m"/org.jetbrains.intellij.deps/trove4j/*/*/*.jar "$m"/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.9.0/*/*.jar "$m"/org.jetbrains/annotations/*/*/*.jar; do
  cp="$cp:$jar"
done
src=app/src/main/java/com/example/virtualdogwalk/p4e7a91c2
"$JAVA_HOME/bin/java" -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$cp" -d build/park/check.jar "$src"/park/*.kt "$src"/park/autonomy/*.kt "$src"/room/{RoomFloor,RoomSession,PatDetector,HandBall,Furniture}.kt tools/park/{SimulationChecks,AutonomyChecks,RoomChecks,SocialChecks}.kt
"$JAVA_HOME/bin/java" -cp "build/park/check.jar$cp" SimulationChecksKt

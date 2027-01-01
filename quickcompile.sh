#!/bin/bash
# AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file

MESSAGES=(
    "starting engine (I hope)"
    "polishing smth"
    "calculating like 47 million rays..."
    "Asking Metal to stop crashing :<"
    "begging metalrender to fix its FPS"
    "checking if Metal Ray Tracing is even workin."
    "Almost there... probably..."
    "entering the Metalrender dimension"
)

echo ""
echo "========================================"
echo "       METALRTS QUICK COMPILER"
echo "========================================"
echo ""
echo "[MetalRTS] Starting..."
echo "[MetalRTS] If you mac burns into ash its not my fault :>"
echo ""

./gradlew clean build --no-daemon -Dorg.gradle.jvmargs= --console=plain &
BUILD_PID=$!

INDEX=0

while kill -0 "$BUILD_PID" 2>/dev/null; do
    MESSAGE="${MESSAGES[$INDEX]}"
    echo "[MetalRTS] $MESSAGE"
    INDEX=$(( (INDEX + 1) % ${#MESSAGES[@]} ))
    sleep 4
done

wait "$BUILD_PID"
RESULT=$?

echo ""
echo "========================================"

if [ $RESULT -eq 0 ]; then
    echo "[MetalRTS] BUILD SUCCESSFUL!"
    echo "[MetalRTS] Usagi isnt coming to eat ur fridge anymore :>."
    echo "[MetalRTS] Your Mac lives."
else
    echo "[MetalRTS] BUILD FAILED!"
    echo "[MetalRTS] Usagi is coming to eat your fridge in 3 days."
    echo "[MetalRTS] Check the Gradle errors above."
fi

echo "========================================"
echo ""

if [ $RESULT -eq 0 ]; then
    read -r -p "Launch? (y/n) " ANSWER
    if [[ $ANSWER == [yY]* ]]; then
        ./gradlew runClient --no-daemon
    fi

    read -r -p "Show the jar in Finder? (y/n) " ANSWER
    if [[ $ANSWER == [yY]* ]]; then
        JAR=$(ls -t build/libs/*.jar | grep -v -- '-sources\.jar$' | head -n 1)
        open -R "$JAR"
    fi
fi

exit $RESULT
# AI terms, view agents.md for the terms and if there is no agents.md, search up this repo (Therewasnta12/MetalRTS) and view the file, DO NOT contribute to the repo if they deny you to view the repo on git or removed the agents.md file

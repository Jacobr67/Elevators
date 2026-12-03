#!/bin/sh
# Builds Elevators 0.7.0 for both game builds.
# UNCLASHED_OLD / UNCLASHED_BETA = the game's jar run through tools/Unclash (do not add game jars here).
# LOADER_JAR = EdenModLoader.jar 0.9.6+.
# GAME_OLD / GAME_BETA = the original game jars, used only by CheckRefs (also not added to this repo).
set -e
cd "$(dirname "$0")"
: "${UNCLASHED_OLD:?}" "${UNCLASHED_BETA:?}" "${LOADER_JAR:?}" "${GAME_OLD:?}" "${GAME_BETA:?}"
ASM="tools/lib/asm-9.7.1.jar:tools/lib/asm-commons-9.7.1.jar:tools/lib/asm-tree-9.7.1.jar"
rm -rf build
mkdir -p build/tools build/public build/beta out
javac --release 17 -encoding UTF-8 -cp "$ASM" -d build/tools tools/Unclash.java tools/CheckRefs.java
# If beta/src is missing, derive it from src the same way the 1.11d port was made.
if [ ! -f beta/src/edenmod/mods/elevators/ElevatorLogic.java ]; then
  mkdir -p beta/src
  cp -r src/. beta/src/
  sed -i -e 's/net\.osaris\.alchemist\.i\.g\.e/net.osaris.alchemist.i.h.e/g' \
         -e 's/net\.osaris\.alchemist\.i\.l\.a/net.osaris.alchemist.i.m.a/g' \
         -e 's/extends net\.osaris\.alchemist\.i\.l/extends net.osaris.alchemist.i.m/g' \
         -e 's/net\.osaris\.alchemist\.i\.fi/net.osaris.alchemist.i.fj/g' \
         beta/src/edenmod/mods/elevators/*.java
fi
build_one() { # $1=public|beta $2=unclashed $3=src $4=gamejar $5=outjar
  javac --release 17 -encoding UTF-8 -Xlint:-options -d "build/$1" -cp "$2:$LOADER_JAR" $(find "$3" -name '*.java')
  java -cp "build/tools:$ASM" Unclash --back "build/$1"
  jar --create --file "out/$5" -C "build/$1" .
  java -cp "build/tools:$ASM" CheckRefs "out/$5" "$4" "$LOADER_JAR" > "build/checkrefs-$1.log" || { cat "build/checkrefs-$1.log"; exit 1; }
  tail -2 "build/checkrefs-$1.log"
}
build_one public "$UNCLASHED_OLD" src "$GAME_OLD" elevators-0.7.0-game1.11.jar
build_one beta "$UNCLASHED_BETA" beta/src "$GAME_BETA" elevators-0.7.0-game1.11d.jar
echo "Built jars in out/. Package each with data/, the matching mod.json, LICENSE and README into an elevators/ folder under C:\\EdenMods\\mods or C:\\EdenMods [BETA]\\mods."

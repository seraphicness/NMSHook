#!/usr/bin/env bash
# Starts a real Paper server with NMSHook and the example plugin in self-test mode, and fails unless every
# check passes. Used by .github/workflows/integration.yml; also runs locally:
#
#   ./gradlew :nmshook-plugin:shadowJar && (cd examples/example-plugin && ../../gradlew build)
#   examples/integration-test.sh 26.1.2 [work-dir]
#
# Needs Java 25 (JAVA_HOME or java on PATH), curl and python3.
set -euo pipefail

VERSION="${1:?usage: integration-test.sh <paper-version> [work-dir]}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${2:-$ROOT/build/integration/$VERSION}"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"

NMSHOOK_JAR="$(ls "$ROOT"/nmshook-plugin/build/libs/NMSHook-*.jar | head -n1)"
EXAMPLE_JAR="$(ls "$ROOT"/examples/example-plugin/build/libs/nmshook-example-*.jar | head -n1)"

rm -rf "$WORK"
mkdir -p "$WORK/plugins"
cd "$WORK"

# Latest build of the version from PaperMC's Fill API, checked against its sha256
read -r URL SHA < <(curl -fsSL "https://fill.papermc.io/v3/projects/paper/versions/$VERSION/builds/latest" \
  | python3 -c 'import json,sys; d=json.load(sys.stdin)["downloads"]["server:default"]; print(d["url"], d["checksums"]["sha256"])')
echo "Paper $VERSION: $URL"
curl -fsSL -o paper.jar "$URL"
echo "$SHA  paper.jar" | sha256sum -c -

cp "$NMSHOOK_JAR" plugins/NMSHook.jar
cp "$EXAMPLE_JAR" plugins/
echo "eula=true" > eula.txt
cat > server.properties <<'PROPS'
online-mode=false
server-port=25599
level-type=minecraft\:flat
generate-structures=false
PROPS

# The plugin stops the server after the checks; the timeout only guards against a hang
set +e
timeout 600 "$JAVA" -Xmx2G -Dnmshook.selftest=true -javaagent:plugins/NMSHook.jar -jar paper.jar --nogui \
  < /dev/null > server.log 2>&1
STATUS=$?
set -e

RESULT=plugins/NMSHookExample/selftest.txt
if [[ ! -f "$RESULT" ]]; then
  echo "No self-test result (server exit status $STATUS). Last lines of server.log:"
  tail -n 80 server.log
  exit 1
fi
cat "$RESULT"
grep -q '^RESULT PASS$' "$RESULT"

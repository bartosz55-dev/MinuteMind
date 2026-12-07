#!/bin/bash
set -euo pipefail

cd "$(dirname "$0")"
if [[ -z "${JAVA_HOME:-}" && -x /opt/homebrew/opt/openjdk/bin/javac ]]; then
    export JAVA_HOME=/opt/homebrew/opt/openjdk
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
    export PATH="$JAVA_HOME/bin:$PATH"
fi

CACHE_DIR="build/test-cache"
JSON_JAR="$CACHE_DIR/json-20250107.jar"
mkdir -p "$CACHE_DIR"
if [[ ! -s "$JSON_JAR" ]]; then
    curl -fsSL "https://repo.maven.apache.org/maven2/org/json/json/20250107/json-20250107.jar" -o "$JSON_JAR.tmp"
    mv "$JSON_JAR.tmp" "$JSON_JAR"
fi
SOURCE="src/main/java/com/antigravity/geminiwear"
javac --release 17 -Xlint:all -cp "$JSON_JAR" -d "$CACHE_DIR" \
    "$SOURCE"/{AiProvider,ApiHttp,ChatMessage,InstructionProfile,OpenRouterRouting,ProviderApiClient,ThinkingEffort}.java \
    src/test/java/com/antigravity/geminiwear/ProviderApiTest.java
java -cp "$JSON_JAR:$CACHE_DIR" com.antigravity.geminiwear.ProviderApiTest

TEST_KEYSTORE="$CACHE_DIR/key-setup-test.p12"
if [[ ! -s "$TEST_KEYSTORE" ]]; then
    keytool -genkeypair -storetype PKCS12 -keystore "$TEST_KEYSTORE" -storepass test-password \
        -alias localhost -keyalg EC -groupname secp256r1 -validity 3650 -dname "CN=localhost" \
        -ext san=ip:127.0.0.1
fi
javac --release 17 -Xlint:all -d "$CACHE_DIR" "$SOURCE/KeySetupServer.java" \
    src/test/java/com/antigravity/geminiwear/KeySetupServerTest.java
java -cp "$CACHE_DIR" com.antigravity.geminiwear.KeySetupServerTest "$TEST_KEYSTORE"

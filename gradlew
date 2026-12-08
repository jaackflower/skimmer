#!/bin/sh
# Gradle launcher: fetches the Gradle version in gradle/wrapper/gradle-wrapper.properties on first use.
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
STUDIO_JDK="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
# Gradle 9 needs Java 17 or newer; use Android Studio's when the default Java is older.
java_ok() {
  v=$("$1" -version 2>&1 | head -1 | sed -E 's/.*version "([0-9]+).*/\1/')
  [ -n "$v" ] && [ "$v" -ge 17 ] 2>/dev/null
}
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/java}"
[ -n "$JAVA" ] && [ -x "$JAVA" ] && java_ok "$JAVA" || JAVA=""
if [ -z "$JAVA" ] && [ -x "$STUDIO_JDK/bin/java" ]; then JAVA="$STUDIO_JDK/bin/java"; export JAVA_HOME="$STUDIO_JDK"; fi
[ -z "$JAVA" ] && JAVA=java
exec "$JAVA" -Xmx64m -Dorg.gradle.appname=gradlew -classpath "$HERE/gradle/wrapper/gradle-wrapper.jar" \
  org.gradle.wrapper.GradleWrapperMain "$@"

# Shared by the POSIX launchers after changing to the project root.
# This project uses the Nashorn API shipped with JDK 8.
MSCW_RUNTIME_HOME=${JAVA_HOME:-}
MSCW_JAVA_SUFFIX=
case "$(uname -s)" in MINGW*|MSYS*) MSCW_JAVA_SUFFIX=.exe ;; esac
if [ -n "$MSCW_RUNTIME_HOME" ]; then
    MSCW_JAVA="$MSCW_RUNTIME_HOME/bin/java$MSCW_JAVA_SUFFIX"
    MSCW_JAVAC="$MSCW_RUNTIME_HOME/bin/javac$MSCW_JAVA_SUFFIX"
    MSCW_JAR="$MSCW_RUNTIME_HOME/bin/jar$MSCW_JAVA_SUFFIX"
else
    MSCW_JAVA=$(command -v java || true)
    MSCW_JAVAC=$(command -v javac || true)
    MSCW_JAR=$(command -v jar || true)
fi
if [ -z "$MSCW_JAVA" ] || [ ! -x "$MSCW_JAVA" ]; then
    echo "Java 8 is required. Set JAVA_HOME to a JDK 8 installation." >&2
    exit 1
fi
MSCW_JAVA_SETTINGS=$("$MSCW_JAVA" -XshowSettings:properties -version 2>&1) || exit 1
if ! printf '%s\n' "$MSCW_JAVA_SETTINGS" | grep -Eq 'java.specification.version = 1\.8[[:space:]]*$'; then
    echo "This server requires JDK 8 with Nashorn; set JAVA_HOME to JDK 8." >&2
    exit 1
fi
# Local credentials stay outside the distribution. Honor the existing pointer convention.
if [ -z "${MSCWP_SECRET_CONFIG_DIR:-}" ] && [ -f config/secret-directory.local.txt ]; then
    MSCWP_SECRET_CONFIG_DIR=$(tr -d '\r\n' < config/secret-directory.local.txt)
fi
MSCWP_SECRET_CONFIG_DIR=${MSCWP_SECRET_CONFIG_DIR:-"$(pwd)/config"}
MSCW_CLASSPATH='dist/nagaclassic.jar:dist/lib/*'
case "$(uname -s)" in
    MINGW*|MSYS*)
        # Windows Java uses a semicolon as the classpath separator.
        MSCW_CLASSPATH='dist/nagaclassic.jar;dist/lib/*'
        case "$MSCWP_SECRET_CONFIG_DIR" in /*|[A-Za-z]:[/\\]*) ;; *) echo 'Secret configuration directory must be absolute.' >&2; exit 1 ;; esac
        MSCWP_SECRET_CONFIG_DIR=$(cygpath -am "$MSCWP_SECRET_CONFIG_DIR") ;;
    *) case "$MSCWP_SECRET_CONFIG_DIR" in /*) ;; *) echo 'Secret configuration directory must be absolute.' >&2; exit 1 ;; esac ;;
esac
export MSCWP_SECRET_CONFIG_DIR

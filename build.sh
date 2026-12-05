#!/bin/sh
set -eu
cd "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
. ./tools/java-env.sh
if [ -n "$MSCW_RUNTIME_HOME" ]; then JAVA_HOME="$MSCW_RUNTIME_HOME"; export JAVA_HOME; fi
command -v ant >/dev/null 2>&1 || { echo 'Install Apache Ant and add its bin directory to PATH.' >&2; exit 1; }
exec ant -f build.xml "$@"

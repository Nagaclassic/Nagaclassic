#!/bin/sh
set -eu
cd "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
. ./tools/java-env.sh
exec "$MSCW_JAVA" -cp "dist/*:lib/*" -Xmx1024m "-Dwzpath=data/classic-xml" net.server.Server "$@"

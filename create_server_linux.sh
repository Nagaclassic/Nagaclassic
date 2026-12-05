#!/bin/sh
cd "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
export CLASSPATH=".:dist/*:dist/lib/*:lib/*"
exec java -Xmx1g net.server.CreateSettings "$@"
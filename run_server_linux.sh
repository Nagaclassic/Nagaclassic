#!/bin/sh
# MoopleDEV-style platform name; implementation stays in one shared launcher.
set -eu
exec sh "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)/run_server.sh" "$@"

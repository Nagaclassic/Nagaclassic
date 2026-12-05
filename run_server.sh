#!/bin/sh
set -eu
cd "$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
MSCW_MODE=${1:-login}
case "$MSCW_MODE" in
    --help|-h)
        echo 'Usage: sh run_server.sh [login|channel|db-check|create-account NAME|create-gm-account NAME]'
        exit 0 ;;
    login|channel|db-check)
        if [ "$#" -gt 1 ]; then echo 'This mode takes no extra arguments.' >&2; exit 2; fi ;;
    create-account|create-gm-account)
        if [ "$#" -ne 2 ]; then echo 'Specify exactly one account name.' >&2; exit 2; fi ;;
    *) echo "Unknown server mode: $MSCW_MODE" >&2; exit 2 ;;
esac
. ./tools/java-env.sh
if [ ! -f dist/nagaclassic.jar ]; then sh ./build.sh; fi
if [ "$#" -gt 0 ]; then shift; fi
case "$MSCW_MODE" in
    login) exec "$MSCW_JAVA" -cp "$MSCW_CLASSPATH" net.server.Server login ;;
    channel) exec "$MSCW_JAVA" -cp "$MSCW_CLASSPATH" net.server.Server channel ;;
    *) exec "$MSCW_JAVA" -cp "$MSCW_CLASSPATH" net.server.Server "$MSCW_MODE" "$@" ;;
esac

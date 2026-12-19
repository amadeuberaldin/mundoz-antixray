#!/usr/bin/env bash

set -euo pipefail

cd "$(dirname "$(readlink -f "$0")")"

exec java \
    -Xms2G \
    -Xmx4G \
    -Djoml.nounsafe=true \
    -jar fabric-server-launch.jar \
    nogui

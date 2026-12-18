#!/usr/bin/env bash

set -euo pipefail
export LC_ALL=C

BASE="$HOME/experiments/antixray-v2-validation"
SCENARIO="${1:-}"

case "$SCENARIO" in
    vanilla|v1|v2|v2-all)
        ;;
    *)
        echo "Uso: $0 {vanilla|v1|v2|v2-all}"
        exit 1
        ;;
esac

SERVER="$BASE/$SCENARIO"
TIMESTAMP="$(date +'%Y%m%d-%H%M%S')"
REPORT="$BASE/reports/${SCENARIO}-${TIMESTAMP}"

# Impedir execuções simultâneas.
exec 9>"$BASE/benchmark.lock"

if ! flock -n 9; then
    echo "ERRO: outro benchmark está em execução."
    exit 1
fi

# Verificar se existe outro servidor Minecraft ativo.
if pgrep -f '^java .*fabric-server-launch\.jar' >/dev/null; then
    echo "ERRO: outro servidor Fabric está ativo."
    exit 1
fi

test -f "$SERVER/fabric-server-launch.jar"

mkdir -p "$REPORT"

MONITORS=()

cleanup() {
    for pid in "${MONITORS[@]}"; do
        kill "$pid" 2>/dev/null || true
    done

    for pid in "${MONITORS[@]}"; do
        wait "$pid" 2>/dev/null || true
    done
}

trap cleanup EXIT

START_TIME="$(date +%s)"

{
    echo "===== MUNDOZ ANTIXRAY BENCHMARK ====="
    echo "Scenario: $SCENARIO"
    echo "Started: $(date --iso-8601=seconds)"

    echo
    echo "===== HARDWARE ====="
    lscpu
    free -h
    df -h "$SERVER"

    echo
    echo "===== JAVA ====="
    java -version 2>&1

    echo
    echo "===== JVM ARGUMENTS ====="
    echo "-Xms4G -Xmx6G"

    echo
    echo "===== SERVER SETTINGS ====="
    grep -E \
        '^(server-ip|server-port|online-mode|view-distance|simulation-distance|level-name)=' \
        "$SERVER/server.properties"

    echo
    echo "===== MOD CHECKSUMS ====="
    (
        cd "$SERVER"
        sha256sum mods/*.jar
    )

    echo
    echo "===== INITIAL WORLD CHECKSUM ====="
    sha256sum "$SERVER/world/level.dat"

} > "$REPORT/environment.txt"

cd "$SERVER"

echo "========================================"
echo "Scenario: $SCENARIO"
echo "Report: $REPORT"
echo "Address: 127.0.0.1:25568"
echo "========================================"

# Iniciar Java preservando o console interativo.
java \
    -Xms4G \
    -Xmx6G \
    -jar fabric-server-launch.jar nogui \
    < /dev/tty &

JAVA_PID=$!

echo "Java PID: $JAVA_PID" \
    >> "$REPORT/environment.txt"

# CPU e memoria do processo.
pidstat -h -u -r -p "$JAVA_PID" 1 \
    > "$REPORT/process.txt" 2>&1 &
MONITORS+=("$!")

# CPU individual das threads Java.
pidstat -h -t -u -p "$JAVA_PID" 1 \
    > "$REPORT/threads.txt" 2>&1 &
MONITORS+=("$!")

# Heap e garbage collection.
jstat -gc -t "$JAVA_PID" 1000 \
    > "$REPORT/gc.txt" 2>&1 &
MONITORS+=("$!")

# Estado geral do sistema.
vmstat -t 1 \
    > "$REPORT/system.txt" 2>&1 &
MONITORS+=("$!")

# Operacoes de disco.
iostat -xz -t -y 1 \
    > "$REPORT/disk.txt" 2>&1 &
MONITORS+=("$!")

# Aguardar encerramento normal do Minecraft.
EXIT_CODE=0
wait "$JAVA_PID" || EXIT_CODE=$?

cleanup
MONITORS=()

END_TIME="$(date +%s)"

if [[ -f logs/latest.log ]]; then
    cp logs/latest.log "$REPORT/server.log"
fi

{
    echo
    echo "===== EXECUTION SUMMARY ====="
    echo "Finished: $(date --iso-8601=seconds)"
    echo "Duration: $((END_TIME - START_TIME)) seconds"
    echo "Java exit code: $EXIT_CODE"
} >> "$REPORT/environment.txt"

# Consolidar todos os dados em um unico TXT.
{
    for file in environment.txt server.log process.txt \
                threads.txt gc.txt system.txt disk.txt; do

        echo
        echo "========================================"
        echo "FILE: $file"
        echo "========================================"

        if [[ -f "$REPORT/$file" ]]; then
            cat "$REPORT/$file"
        else
            echo "File unavailable."
        fi
    done

} > "$REPORT/report.txt"

echo
echo "========================================"
echo "Benchmark finished."
echo "Report: $REPORT/report.txt"
echo "========================================"

exit "$EXIT_CODE"

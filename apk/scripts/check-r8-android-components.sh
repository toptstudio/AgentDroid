#!/usr/bin/env bash
set -Eeuo pipefail

MAPPING_FILE="${1:-.build/reports/mapping.txt}"
PACKAGE="studio.topt.agentdroid"

[[ -s "$MAPPING_FILE" ]] || {
    echo "R8 mapping file is missing: $MAPPING_FILE" >&2
    exit 1
}

for component in MainActivity SignalSettingsActivity SignalAccessActivity AgentStatusService; do
    expected="$PACKAGE.$component -> $PACKAGE.$component:"
    if ! grep -Fqx "$expected" "$MAPPING_FILE"; then
        echo "R8 changed or removed Android manifest component: $PACKAGE.$component" >&2
        echo "Expected identity mapping: $expected" >&2
        exit 1
    fi
done

echo "Android manifest component names are preserved by R8."

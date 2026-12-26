#!/bin/sh
# SPDX-License-Identifier: Apache-2.0
# Compares installed apt packages and Android SDK package revisions with versions.lock.
# Usage: check-versions.sh LOCKFILE SDK_DIR
# Exit 0: all locked entries match (unlocked entries are only printed); 1: mismatch; 2: usage.
set -eu
[ $# -eq 2 ] || { echo "usage: check-versions.sh LOCKFILE SDK_DIR" >&2; exit 2; }
lock=$1
sdk=$2
[ -f "$lock" ] || { echo "lock file not found: $lock" >&2; exit 2; }

fail=0
unlocked=0
while IFS= read -r line || [ -n "$line" ]; do
    line=$(printf '%s' "$line" | tr -d '\r')
    case "$line" in ''|'#'*) continue ;; esac
    set -- $line
    [ $# -eq 3 ] || { echo "bad lock line: $line" >&2; exit 2; }
    kind=$1 name=$2 want=$3
    case "$kind" in
        apt)
            have=$(dpkg-query -W -f='${Version}' "$name" 2> /dev/null || true)
            ;;
        sdk)
            props="$sdk/$name/source.properties"
            # NDK writes "Pkg.Revision = x", other packages "Pkg.Revision=x".
            have=$(sed -n 's/^Pkg\.Revision[[:space:]]*=[[:space:]]*//p' "$props" 2> /dev/null | tr -d '\r' | head -n 1 || true)
            ;;
        *)
            echo "unknown kind in lock line: $line" >&2
            exit 2
            ;;
    esac
    [ -n "$have" ] || have=MISSING
    if [ "$want" = "-" ]; then
        echo "versions: $kind $name $have (not locked)"
        unlocked=$((unlocked + 1))
    elif [ "$have" = "$want" ]; then
        echo "versions: $kind $name $have ok"
    else
        echo "versions: $kind $name MISMATCH installed=$have locked=$want" >&2
        fail=1
    fi
done < "$lock"

echo "versions: unlocked entries: $unlocked"
exit "$fail"

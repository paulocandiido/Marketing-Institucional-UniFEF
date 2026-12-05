#!/usr/bin/env bash
# Exercise the actual cleanup function only; no PostgreSQL, crypto or network.
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
fixture=$(mktemp -d)
function_file=$fixture/cleanup.sh
sed -n '/^cleanup() {/,/^}/p' "$root/deployment/linux/export-preview-backup.sh" > "$function_file"
for scenario in success original-error unknown-file; do
    directory=$fixture/$scenario
    mkdir "$directory"
    touch "$directory/roundtrip.zip.partial-12345678-1234-1234-1234-123456789abc"
    touch "$directory/encrypted.ufbackup.partial-abcdef12-1234-1234-1234-123456789abc"
    touch "$directory/database.dump"
    [[ $scenario != unknown-file ]] || touch "$directory/unrelated-file"
    result=0
    (
        source "$function_file"
        restore_created=false
        work=$directory
        trap cleanup EXIT
        [[ $scenario != original-error ]] || exit 7
        exit 0
    ) > "$fixture/stdout" 2> "$fixture/stderr" || result=$?
    if [[ $scenario == unknown-file ]]; then
        [[ $result != 0 && -f $directory/unrelated-file && ! -e $directory/database.dump ]]
        rm -- "$directory/unrelated-file"
        rmdir -- "$directory"
    elif [[ $scenario == original-error ]]; then
        [[ $result == 7 && ! -e $directory ]]
    else
        [[ $result == 0 && ! -e $directory ]]
    fi
done
rm -- "$function_file" "$fixture/stdout" "$fixture/stderr"
rmdir -- "$fixture"
printf '3 verificacoes de cleanup aprovadas: parciais removidos, codigo preservado e arquivo inesperado preservado.\n'

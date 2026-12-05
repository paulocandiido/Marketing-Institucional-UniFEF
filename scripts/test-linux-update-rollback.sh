#!/usr/bin/env bash
# Execute the real rollback function against disposable paths and fake services.
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
fixture=$(mktemp -d "$root/.local/update-rollback-XXXXXXXX")
sed -n '/^rollback_update(){/,/^}/p' "$root/deployment/linux/update-application.sh" | tr -d '\r' > "$fixture/rollback.sh"
for scenario in success before-stop stopped failure health-failure interrupted; do
    directory=$fixture/$scenario
    mkdir -p "$directory/state" "$directory/app"
    printf 'old-jar' > "$directory/state/previous.jar"
    printf 'new-jar' > "$directory/app/mkoperation.jar"
    printf 'preserve-config' > "$directory/runtime.env"
    result=0
    (
        source "$fixture/rollback.sh"
        state=$directory/state;app=$directory/app
        request=12345678123412341234123456789abc
        systemctl(){ printf '%s\n' "$*" >> "$directory/services"; }
        wait_for_application(){ [[ $scenario != health-failure ]]; }
        changed=true;service_stopped=true
        [[ $scenario != before-stop && $scenario != stopped ]] || changed=false
        [[ $scenario != before-stop ]] || service_stopped=false
        trap rollback_update EXIT
        [[ $scenario != interrupted ]] || exit 130
        [[ $scenario == success ]] || exit 7
        exit 0
    ) > "$directory/stdout" 2> "$directory/stderr" || result=$?
    if [[ $scenario == success || $scenario == before-stop ]]; then
        [[ $(cat "$directory/app/mkoperation.jar") == new-jar && ! -e $directory/services ]]
        if [[ $scenario == success ]]; then [[ $result == 0 ]]; else [[ $result == 7 ]]; fi
    else
        if [[ $scenario == stopped ]]; then [[ $(cat "$directory/app/mkoperation.jar") == new-jar ]]
        else [[ $(cat "$directory/app/mkoperation.jar") == old-jar ]]; fi
        [[ $(cat "$directory/services") == 'restart unifef-comunica' ]]
        if [[ $scenario == interrupted ]]; then [[ $result == 130 ]]; else [[ $result == 7 ]]; fi
        if [[ $scenario == health-failure ]]; then grep -q 'precisa de diagnostico' "$directory/stderr"
        else grep -q 'Versao anterior restaurada' "$directory/stderr"; fi
    fi
    [[ $(cat "$directory/runtime.env") == preserve-config ]]
done
printf '6 verificacoes de retorno da atualizacao aprovadas. Sem rede ou banco.\n'

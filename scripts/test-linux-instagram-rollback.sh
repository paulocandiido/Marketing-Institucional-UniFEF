#!/usr/bin/env bash
# Actual rollback function, isolated paths and mocked services. No VPS/database.
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
fixture=$(mktemp -d "$root/.local/instagram-rollback-XXXXXXXX")
sed -n '/^rollback() {/,/^}/p' "$root/deployment/linux/configure-instagram-test.sh" | tr -d '\r' > "$fixture/rollback.sh"
for scenario in success before-change failure health-failure interrupted; do
    directory=$fixture/$scenario
    mkdir -p "$directory/state" "$directory/app" "$directory/config" "$directory/unit"
    printf 'old-jar' > "$directory/state/previous.jar"
    printf 'old-env' > "$directory/state/previous.env"
    printf 'new-jar' > "$directory/app/mkoperation.jar"
    printf 'new-env' > "$directory/config/runtime.env"
    printf 'test-dropin' > "$directory/unit/instagram-test.conf"
    printf 'preserve' > "$directory/config/unrelated"
    result=0
    (
        source "$fixture/rollback.sh"
        state=$directory/state
        app=$directory/app
        config=$directory/config
        dropin=$directory/unit/instagram-test.conf
        request=12345678123412341234123456789abc
        systemctl() { printf '%s\n' "$*" >> "$directory/services"; }
        wait_for_mode() { [[ $1 == preview && $scenario != health-failure ]]; }
        changed=true
        [[ $scenario != before-change ]] || changed=false
        trap rollback EXIT
        [[ $scenario != interrupted ]] || exit 130
        [[ $scenario == success ]] || exit 7
        exit 0
    ) > "$directory/stdout" 2> "$directory/stderr" || result=$?
    if [[ $scenario == success || $scenario == before-change ]]; then
        [[ $(cat "$directory/app/mkoperation.jar") == new-jar && $(cat "$directory/config/runtime.env") == new-env && -f $directory/unit/instagram-test.conf && ! -e $directory/services ]]
        [[ $scenario != success || $result == 0 ]]
        [[ $scenario != before-change || $result == 7 ]]
    else
        [[ $(cat "$directory/app/mkoperation.jar") == old-jar && $(cat "$directory/config/runtime.env") == old-env && ! -e $directory/unit/instagram-test.conf ]]
        [[ $(cat "$directory/services") == $'daemon-reload\nrestart unifef-comunica' ]]
        if [[ $scenario == interrupted ]]; then [[ $result == 130 ]]; else [[ $result == 7 ]]; fi
        if [[ $scenario == health-failure ]]; then grep -q 'precisa de diagnostico' "$directory/stderr"
        else grep -q 'Modo anterior restaurado' "$directory/stderr"; fi
    fi
    [[ $(cat "$directory/config/unrelated") == preserve ]]
done
printf '5 verificacoes de rollback aprovadas: codigos preservados, arquivos anteriores restaurados e servicos isolados. Nenhum banco ou rede acessado.\n'

#!/usr/bin/env bash
# Isolated control-flow checks; the ufw command is always a local shell mock.
set -euo pipefail
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
fixture=$(mktemp -d)
cleanup() {
    rm -f -- "$fixture/trace" "$fixture/out" "$fixture/err"
    rmdir -- "$fixture"
}
trap cleanup EXIT
fail() { printf '%s\n' "$*" >&2; exit 1; }
source <(sed -n '/^configure_firewall() {/,/^}/p' "$root/deployment/linux/prepare-vps.sh")
declare -F configure_firewall >/dev/null || fail 'Firewall function not found.'
ufw() {
    printf '%s\n' "$*" >> "$fixture/trace"
    case "$*" in
        'show added')
            printf 'Added user rules:\n'
            [[ $scenario != existing ]] || printf 'ufw deny 22/tcp\n'
            ;;
        '--dry-run default deny incoming')
            [[ $scenario != dry-failure ]] || return 9
            ;;
        '--dry-run allow 22/tcp comment UniFEF SSH'|'--dry-run prepend allow 22/tcp comment UniFEF SSH'|'--dry-run default allow outgoing') ;;
        'allow 22/tcp comment UniFEF SSH'|'prepend allow 22/tcp comment UniFEF SSH')
            [[ $scenario != rule-failure ]] || return 8
            ;;
        'default deny incoming'|'default allow outgoing'|'--force enable') ;;
        'status verbose')
            if [[ $scenario == inactive ]]; then printf 'Status: inactive\n'; else printf 'Status: active\n'; fi
            printf 'Default: deny (incoming), allow (outgoing), disabled (routed)\n'
            [[ $scenario == missing-ssh ]] || printf '22/tcp                     ALLOW IN    Anywhere\n'
            ;;
        *) printf 'Unexpected UFW command: %s\n' "$*" >&2; return 7 ;;
    esac
}
[[ $(type -t ufw) == function ]] || fail 'Refusing to invoke a real firewall.'

for scenario in empty existing dry-failure rule-failure inactive missing-ssh; do
    : > "$fixture/trace"
    set +e
    (
        set -euo pipefail
        configure_firewall
        printf 'FIREWALL_STEP_SUCCESS\n'
    ) > "$fixture/out" 2> "$fixture/err"
    result=$?
    set -e
    if grep -Eq '^(reset|disable|delete|insert )' "$fixture/trace"; then fail 'Firewall rules were reset/deleted or inserted by numeric position.'; fi
    case "$scenario" in
        empty|existing)
            [[ $result == 0 ]] || { cat "$fixture/err" >&2; fail "Unexpected failure: $scenario"; }
            grep -qx 'FIREWALL_STEP_SUCCESS' "$fixture/out" || fail 'Success marker missing.'
            if [[ $scenario == empty ]]; then
                grep -qx 'allow 22/tcp comment UniFEF SSH' "$fixture/trace" || fail 'No initial SSH rule for empty ruleset.'
            else
                grep -qx 'prepend allow 22/tcp comment UniFEF SSH' "$fixture/trace" || fail 'SSH rule was not prepended before existing rules.'
            fi
            awk '
                /^--dry-run/ { dry++ }
                /^(allow|prepend) / { if (dry != 3 || enabled) exit 1; allowed=1 }
                /^--force enable$/ { if (!allowed) exit 1; enabled=1 }
                END { if (!allowed || !enabled) exit 1 }
            ' "$fixture/trace" || fail 'Firewall changed/enabled before plan validation or SSH permission.'
            ;;
        *)
            [[ $result != 0 ]] || fail "False success: $scenario"
            if grep -qx 'FIREWALL_STEP_SUCCESS' "$fixture/out"; then fail 'Success emitted after failure.'; fi
            if [[ $scenario == dry-failure ]]; then
                if grep -Eq '^(allow|prepend|default|--force enable)' "$fixture/trace"; then fail 'Firewall mutated after failed dry-run.'; fi
            elif [[ $scenario == rule-failure ]]; then
                if grep -qx -- '--force enable' "$fixture/trace"; then fail 'Firewall enabled without successful SSH rule.'; fi
            fi
            ;;
    esac
    printf 'PASS: %s\n' "$scenario"
done
printf 'Six firewall control-flow checks passed; no real firewall or network accessed.\n'

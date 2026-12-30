#!/bin/bash
# Only the local demo uses these Docker volumes. The host .env is never read.
set -euo pipefail

create_key() {
    local file="$1"
    if [[ -s "$file" ]]; then
        return
    fi
    if [[ -d /var/lib/mysql/mysql ]]; then
        echo "DevArena demo: existing database is missing a credential volume. Restore the matching volumes." >&2
        exit 1
    fi
    (umask 077; openssl rand -hex 32 > "$file.tmp")
    mv "$file.tmp" "$file"
}

create_key "$MYSQL_ROOT_PASSWORD_FILE"
create_key "$MYSQL_PASSWORD_FILE"
# Only this volume is shared (read-only) with the non-root Spring service.
chmod 0444 "$MYSQL_PASSWORD_FILE"
exec docker-entrypoint.sh "$@"

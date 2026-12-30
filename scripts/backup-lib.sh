# Sourced by the backup scripts. Never print credentials or key material.
fail() { echo "BACKUP_FAILED $1" >&2; exit 1; }
need() { [[ -n ${!1:-} ]] || fail "missing setting $1"; }
# CMS with AES-256-GCM: anyone holding the certificate can write, only the offline private key can read.
seal() { openssl cms -encrypt -binary -stream -aes-256-gcm -outform DER -recip "$BACKUP_CERT"; }
unseal() { openssl cms -decrypt -binary -inform DER -inkey "$BACKUP_KEY" -recip "$BACKUP_CERT"; }
digest() { sha256sum | cut -d' ' -f1; }
# Flush files before publishing them. Git Bash cannot sync single files, so drills there flush everything.
flush() { if [[ $OSTYPE == msys* || $OSTYPE == cygwin* ]]; then sync; else sync "$@"; fi; }
# pg_basebackup on Windows writes standard output in text mode and adds a CR before every LF. Reverse that exactly.
untranslated() { if [[ $OSTYPE == msys* || $OSTYPE == cygwin* ]]; then LC_ALL=C sed -b 's/\r$//'; else cat; fi; }

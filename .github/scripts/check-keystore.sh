#!/usr/bin/env bash
# Decodes the release keystore from VOIMAKIIKARI_KEYSTORE_BASE64 into $1 and checks that it opens.
# Prints only non-secret facts (sizes, a file hash, whitespace flags) so a bad secret can be
# found without revealing it. Passwords and alias are trimmed of surrounding whitespace and CR/LF,
# which Windows terminals tend to add, and exported trimmed for later steps via GITHUB_ENV.
set -uo pipefail
out="${1:?usage: check-keystore.sh <output.jks>}"
: "${VOIMAKIIKARI_KEYSTORE_BASE64:=}" "${VOIMAKIIKARI_KEYSTORE_PASSWORD:=}" "${VOIMAKIIKARI_KEY_PASSWORD:=}" "${VOIMAKIIKARI_KEY_ALIAS:=}"

trim() { local s="$1"; s="${s//$'\r'/}"; s="${s#"${s%%[![:space:]]*}"}"; s="${s%"${s##*[![:space:]]}"}"; printf '%s' "$s"; }
flags() { [[ "$1" =~ ^[[:space:]] || "$1" =~ [[:space:]]$ ]] && echo yes || echo no; }

for name in VOIMAKIIKARI_KEYSTORE_BASE64 VOIMAKIIKARI_KEYSTORE_PASSWORD VOIMAKIIKARI_KEY_PASSWORD VOIMAKIIKARI_KEY_ALIAS; do
  [ -n "${!name}" ] || { echo "::error::Secret $name is not set. See android/RELEASING.md."; exit 1; }
done

b64="${VOIMAKIIKARI_KEYSTORE_BASE64//[$'\r\n\t ']/}"
if ! printf '%s' "$b64" | base64 --decode > "$out" 2>/dev/null; then
  echo "::error::VOIMAKIIKARI_KEYSTORE_BASE64 is not valid base64."; exit 1
fi
store_pw="$(trim "$VOIMAKIIKARI_KEYSTORE_PASSWORD")"
key_pw="$(trim "$VOIMAKIIKARI_KEY_PASSWORD")"
alias="$(trim "$VOIMAKIIKARI_KEY_ALIAS")"

magic="$(head -c 4 "$out" | od -An -tx1 | tr -d ' \n')"
case "$magic" in feedfeed) kind=JKS ;; 3082*) kind=PKCS12 ;; *) kind="unknown ($magic)" ;; esac
echo "Keystore: $(stat -c %s "$out") bytes, type $kind, SHA-256 $(sha256sum "$out" | cut -d' ' -f1)"
echo "Store password: ${#store_pw} characters after trimming; had surrounding whitespace or CR: $(flags "$VOIMAKIIKARI_KEYSTORE_PASSWORD")"
echo "Key password: same as store password: $([ "$store_pw" = "$key_pw" ] && echo yes || echo no); had surrounding whitespace or CR: $(flags "$VOIMAKIIKARI_KEY_PASSWORD")"
echo "Alias: ${#alias} characters; had surrounding whitespace or CR: $(flags "$VOIMAKIIKARI_KEY_ALIAS")"

export KS_PW="$store_pw"
if ! keytool -list -keystore "$out" -storepass:env KS_PW > /dev/null 2>&1; then
  echo "::error::The keystore does not open with VOIMAKIIKARI_KEYSTORE_PASSWORD. Compare the size and SHA-256 above with your local .jks (PowerShell: Get-FileHash voimakiikari-release.jks). If they match, the password secret is wrong; if not, re-upload the keystore secret. See android/RELEASING.md."
  exit 1
fi
if ! keytool -list -keystore "$out" -storepass:env KS_PW -alias "$alias" > /dev/null 2>&1; then
  echo "::error::The keystore opens, but has no key named by VOIMAKIIKARI_KEY_ALIAS. Entries: $(keytool -list -keystore "$out" -storepass:env KS_PW 2>/dev/null | grep -i 'entry' | cut -d, -f1 | tr '\n' ' ')"
  exit 1
fi
echo "Keystore opens and contains the key."

if [ -n "${GITHUB_ENV:-}" ]; then
  for v in "$store_pw" "$key_pw"; do echo "::add-mask::$v"; done
  {
    echo "VOIMAKIIKARI_KEYSTORE=$out"
    echo "VOIMAKIIKARI_KEYSTORE_PASSWORD=$store_pw"
    echo "VOIMAKIIKARI_KEY_PASSWORD=$key_pw"
    echo "VOIMAKIIKARI_KEY_ALIAS=$alias"
  } >> "$GITHUB_ENV"
fi

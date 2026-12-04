#!/usr/bin/env bash
# Safe, rollback-capable installer for the integrated Protégé copilot.
# Quit Protégé before installing. Existing plugin JARs are backed up and
# retained next to the plugins directory in protege-ontology-copilot-backups/.
set -euo pipefail
cd "$(dirname "$0")"

PROTEGE_APP="${PROTEGE_APP:-/Applications/Protégé.app}"
VERSION="0.9.39"
JAR="target/protege-ontology-copilot-$VERSION.jar"

if [[ -d "$PROTEGE_APP/Contents/plugins" ]]; then
  PLUGINS="$PROTEGE_APP/Contents/plugins"
elif [[ -d "$PROTEGE_APP/Contents/Java/plugins" ]]; then
  PLUGINS="$PROTEGE_APP/Contents/Java/plugins"
else
  echo "ERROR: cannot find plugins directory under $PROTEGE_APP/Contents" >&2
  exit 1
fi

if [[ ! -f "$JAR" || -L "$JAR" ]]; then
  echo "ERROR: $JAR missing or a symlink. Build and verify the plugin first." >&2
  exit 1
fi

# Validate BEFORE touching the installed versions. A syntactically valid archive
# is still not proof of Protégé binary/runtime compatibility.
if ! unzip -tqq "$JAR" >/dev/null 2>&1; then
  echo "ERROR: plugin archive is damaged: $JAR" >&2
  exit 1
fi
jar_entries="$(jar tf "$JAR")"
for required in \
  META-INF/MANIFEST.MF \
  plugin.xml \
  com/example/protege/copilot/OntologyCopilotView.class \
  com/example/protege/copilot/analysis/NeonGptGenerator.class \
  com/example/protege/copilot/analysis/OntogeniaGenerator.class; do
  if ! printf '%s\n' "$jar_entries" | grep -Fxq "$required"; then
    echo "ERROR: plugin archive missing $required" >&2
    exit 1
  fi
done
if ! unzip -p "$JAR" META-INF/MANIFEST.MF \
    | grep -Fq 'Bundle-SymbolicName: protege-ontology-copilot-integrated-090'; then
  echo "ERROR: unexpected OSGi bundle identity; refusing to install." >&2
  exit 1
fi

# Prevent two installs from mutating the same plugin directory concurrently.
lock_dir="$PLUGINS/.protege-ontology-copilot-install.lock"
if ! mkdir -- "$lock_dir" 2>/dev/null; then
  echo "ERROR: another copilot install may be active (lock: $lock_dir)." >&2
  exit 1
fi

shopt -s nullglob
previous=("$PLUGINS"/protege-ontology-copilot-*.jar)
# macOS ships Bash 3.2: with `set -u`, expanding an empty array as
# "${previous[@]}" raises "unbound variable". Guard each array loop using
# a defaulted lookup of its first element (which also works on newer Bash).
destination="$PLUGINS/$(basename "$JAR")"
backups_root="$(dirname "$PLUGINS")/protege-ontology-copilot-backups"
backup_dir=""
staged=""
modified=0
committed=0

rollback_or_cleanup() {
  local code=$?
  trap - EXIT INT TERM HUP
  if (( modified && ! committed )); then
    echo 'WARNING: install failed. Restoring previously installed plugin JARs.' >&2
    # Avoid deleting or changing unrelated plugin files.
    rm -f -- "$destination" || true
    local old
    if [[ -n "${previous[0]-}" ]]; then
      for old in "${previous[@]}"; do
        if [[ -f "$backup_dir/$(basename "$old")" ]]; then
          cp -p -- "$backup_dir/$(basename "$old")" "$old" || \
            echo "ERROR: restore failed; recover manually from $backup_dir" >&2
        fi
      done
    fi
  fi
  if [[ -n "$staged" && -e "$staged" ]]; then
    rm -f -- "$staged" || true
  fi
  if ! rmdir -- "$lock_dir"; then
    echo "WARNING: could not remove install lock: $lock_dir" >&2
  fi
  if (( code != 0 )); then
    if [[ -n "$backup_dir" ]]; then
      echo "Backup directory: $backup_dir" >&2
    fi
    echo 'Installation did not complete. Do not launch Protégé until rollback is verified.' >&2
  fi
  exit "$code"
}
trap rollback_or_cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

# Stage the new artifact on the same filesystem for atomic rename.
staged="$(mktemp "$PLUGINS/.protege-ontology-copilot-stage.XXXXXX")"
cp -- "$JAR" "$staged"
chmod 644 "$staged"
if ! cmp -s -- "$JAR" "$staged"; then
  echo 'ERROR: staged JAR differs from built JAR.' >&2
  exit 1
fi

# Keep a dated, unique, permanent backup. No installed JAR is touched until
# every existing version has been copied and byte-for-byte verified.
if [[ -n "${previous[0]-}" ]]; then
  mkdir -p "$backups_root"
  backup_dir="$backups_root/$(date '+%Y%m%d-%H%M%S')-$$"
  mkdir -- "$backup_dir"
  for old in "${previous[@]}"; do
    if [[ ! -f "$old" || -L "$old" ]]; then
      echo "ERROR: refusing to replace non-regular plugin file: $old" >&2
      exit 1
    fi
    cp -p -- "$old" "$backup_dir/$(basename "$old")"
    if ! cmp -s -- "$old" "$backup_dir/$(basename "$old")"; then
      echo "ERROR: backup verification failed: $old" >&2
      exit 1
    fi
  done
fi

# Begin a reversible change. A failure partway through removal or installation
# triggers the EXIT trap and restores everything from the verified backups.
modified=1
if [[ -n "${previous[0]-}" ]]; then
  for old in "${previous[@]}"; do
    rm -f -- "$old"
  done
fi
mv -- "$staged" "$destination"
staged=""
if ! cmp -s -- "$JAR" "$destination"; then
  echo 'ERROR: installed JAR does not match the verified build.' >&2
  exit 1
fi
committed=1

echo "Installed: $destination"
if [[ -n "$backup_dir" ]]; then
  echo "Previous plugin JARs retained at: $backup_dir"
fi
# Optional (since 0.9.23): RDFLib for NeOn-GPT's syntax check, the Verification tab and the saved-draft check.
# The plugin works without it and then says so. This step never fails the install, asks before installing,
# and only writes to its own folder, ~/.ontology-copilot/python. COPILOT_SKIP_RDFLIB=1 skips it.
setup_rdflib() {
  local env_dir="$HOME/.ontology-copilot/python" py="" base="" c answer
  local manual="python3 -m venv ~/.ontology-copilot/python && ~/.ontology-copilot/python/bin/python3 -m pip install rdflib"
  if [[ "${COPILOT_SKIP_RDFLIB:-0}" == 1 ]]; then return 0; fi
  # The Python the plugin uses (unless one was chosen in its Settings), in the plugin's order.
  if [[ -n "${COPILOT_PYTHON:-}" ]]; then
    py="$COPILOT_PYTHON"
  else
    for c in "$env_dir/bin/python3" /opt/homebrew/bin/python3 /usr/local/bin/python3 \
             /Library/Frameworks/Python.framework/Versions/Current/bin/python3; do
      if [[ -x "$c" ]]; then py="$c"; break; fi
    done
  fi
  if [[ -n "$py" ]] && "$py" -I -c 'import rdflib' >/dev/null 2>&1; then
    echo "RDFLib: found for $py."
    return 0
  fi
  if [[ -n "${COPILOT_PYTHON:-}" ]]; then
    echo "RDFLib: not found for COPILOT_PYTHON ($COPILOT_PYTHON). Install it there: \"$COPILOT_PYTHON\" -m pip install rdflib"
    return 0
  fi
  # A Python 3 to create the plugin's environment from. Apple's /usr/bin/python3 only when the
  # command line tools are installed (otherwise it opens an installer dialog).
  for c in /opt/homebrew/bin/python3 /usr/local/bin/python3 \
           /Library/Frameworks/Python.framework/Versions/Current/bin/python3 "$(command -v python3 2>/dev/null || true)"; do
    if [[ -z "$c" || ! -x "$c" ]]; then continue; fi
    if [[ "$c" == /usr/bin/python3 ]] && ! xcode-select -p >/dev/null 2>&1; then continue; fi
    if "$c" -c 'import sys, venv; sys.exit(0 if sys.version_info >= (3, 8) else 1)' >/dev/null 2>&1; then base="$c"; break; fi
  done
  echo "RDFLib: not found. NeOn-GPT's syntax check and repair, the Verification tab and the saved-draft"
  echo "        check use it; without it the plugin works and tells you these checks could not run."
  if [[ -z "$base" ]]; then
    echo "        No Python 3 (3.8 or newer) found. Install Python 3, then run this installer again."
    return 0
  fi
  if [[ ! -t 0 ]]; then
    echo "        To add it later: $manual"
    return 0
  fi
  read -r -p "        Install RDFLib for the plugin into ~/.ontology-copilot/python (needs internet)? [Y/n] " answer || answer=n
  if [[ "$answer" =~ ^[Nn] ]]; then
    echo "        Skipped. To add it later: $manual"
    return 0
  fi
  if [[ -e "$env_dir" && ! -f "$env_dir/pyvenv.cfg" ]]; then
    echo "        $env_dir exists and is not a Python environment; left untouched. To add RDFLib: $manual"
    return 0
  fi
  if "$base" -m venv --clear "$env_dir" >/dev/null 2>&1 \
     && "$env_dir/bin/python3" -m pip install --disable-pip-version-check -q rdflib >/dev/null 2>&1 \
     && "$env_dir/bin/python3" -I -c 'import rdflib' >/dev/null 2>&1; then
    echo "RDFLib: installed for the plugin in $env_dir."
  else
    echo "        Could not install RDFLib (no internet or a blocked install?). The plugin works without it."
    echo "        To try again later: $manual"
  fi
  return 0
}
# The plugin is installed: release the lock first, so that an interrupt during this optional step
# cannot report a failed install.
trap - EXIT INT TERM HUP
if ! rmdir -- "$lock_dir"; then
  echo "WARNING: could not remove install lock: $lock_dir" >&2
fi
setup_rdflib || true
echo 'Restart Protégé and find: Window > Tabs > Ontology Copilot (or Window > Views > Ontology views > Ontology Copilot (0.9.39))'

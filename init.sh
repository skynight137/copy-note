#!/usr/bin/env bash

set -euo pipefail

# skills
#npx -y skills
#for skill in \
#  affaan-m/everything-claude-code \
#  obra/superpowers \
#  addyosmani/agent-skills
#do
#  npx skills add "$skill" --y
#done

# GH Config
git config --global user.name "skynight137"
git config --global user.email "103868701+skynight137@users.noreply.github.com"

# ── Version config ────────────────────────────────────────────────────────────
JAVA_MAJOR="24"
CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"

# ── Paths ─────────────────────────────────────────────────────────────────────
WORKSPACE="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
BIN="$WORKSPACE/.bin"
SDK="$BIN/android-sdk"
JAVA_HOME_DIR="$BIN/java"
GRADLE_USER_HOME="$WORKSPACE/.gradle"   # Gradle cache dir — binary comes from gradlew
ENV_FILE="$BIN/env.sh"

# ── Helpers ───────────────────────────────────────────────────────────────────
COL_GREEN="\033[0;32m"
COL_YELLOW="\033[1;33m"
COL_RED="\033[0;31m"
COL_RESET="\033[0m"
COL_BOLD="\033[1m"

step() { echo -e "\n${COL_BOLD}▶ $*${COL_RESET}"; }
ok()   { echo -e "  ${COL_GREEN}✓${COL_RESET} $*"; }
skip() { echo -e "  ${COL_YELLOW}→ skip:${COL_RESET} $* (already installed)"; }
warn() { echo -e "  ${COL_YELLOW}⚠${COL_RESET}  $*"; }
die()  { echo -e "\n  ${COL_RED}✗ ERROR:${COL_RESET} $*\n"; exit 1; }

need_cmd() { command -v "$1" &>/dev/null || die "'$1' not found — required to continue"; }

# Update .agents after the output helpers are available.
#UPDATER=".agents/scripts/update.sh"
#if [[ -f "$UPDATER" ]]; then
#  echo "Updating .agents..."
#  chmod +x "$UPDATER"
#  "$UPDATER"
#  ok "Updated .agents"
#else
#  warn "Skipping .agents update — $UPDATER not found"
#fi

sdkmgr() {
  ANDROID_HOME="$SDK" \
  JAVA_HOME="$JAVA_HOME_DIR" \
  JAVA_TOOL_OPTIONS="-XX:-UsePerfData" \
  "$SDK/cmdline-tools/bin/sdkmanager" \
    --sdk_root="$SDK" "$@"
}

accept_licenses() {
  # Pre-write known Android SDK license hashes
  mkdir -p "$SDK/licenses"
  printf "\n8933bad161af4178b1185d1a37fbf41ea5269c55\n"          > "$SDK/licenses/android-sdk-license"
  printf "\n84831b9409646a918e30573bab4c9c91346d8abd\n"          >> "$SDK/licenses/android-sdk-license"
  printf "\nd56f5187479451eabf01fb78af6dfcb131a6481e\n"          >> "$SDK/licenses/android-sdk-license"
  printf "\n601085b94cd77f0b54ff86406957099ebe79c4d7\n"          >> "$SDK/licenses/android-sdk-license"
  printf "\n33b6a2b64607f11b759f320ef9dff4ae5c47d97a\n"           > "$SDK/licenses/google-gdk-license"
  printf "\nd56f5187479451eabf01fb78af6dfcb131a6481e\n"           > "$SDK/licenses/android-googletv-license"
  printf "\n601085b94cd77f0b54ff86406957099ebe79c4d7\n"           > "$SDK/licenses/android-sdk-preview-license"
  ok "SDK license files written"

  # Also formally accept via sdkmanager in case hashes differ for this SDK version
  echo "  Running sdkmanager --licenses (auto-accepting all)..."
  yes | ANDROID_HOME="$SDK" \
        JAVA_HOME="$JAVA_HOME_DIR" \
        JAVA_TOOL_OPTIONS="-XX:-UsePerfData" \
        "$SDK/cmdline-tools/bin/sdkmanager" \
          --sdk_root="$SDK" --licenses 2>&1 \
        | grep -v "^$" | grep -v "^-" | grep -v "^Terms" | tail -5 || true
  ok "Licenses accepted"
}

# ── 0. Preflight ──────────────────────────────────────────────────────────────
step "Preflight"

need_cmd node
need_cmd npm
need_cmd wget
need_cmd unzip
need_cmd tar
need_cmd curl

AVAIL_GB=$(df --output=avail -BG "$WORKSPACE" | tail -1 | tr -d 'G' | xargs)
echo "  Workspace disk: ${AVAIL_GB} GB available  (need ~5 GB)"
[[ "$AVAIL_GB" -ge 5 ]] || die "Need at least 5 GB free on $WORKSPACE. Currently ${AVAIL_GB} GB."

ok "Preflight passed"

# ── 2. Directories ────────────────────────────────────────────────────────────
step "Creating .bin directory tree"
mkdir -p "$SDK" "$JAVA_HOME_DIR" "$GRADLE_USER_HOME"
ok "Created: $BIN/{android-sdk, java, gradle-home}"

# ── 3. Android cmdline-tools (sdkmanager) ────────────────────────────────────
step "Android cmdline-tools"

if [[ -x "$SDK/cmdline-tools/bin/sdkmanager" ]]; then
  skip "cmdline-tools"
else
  TMP_ZIP="$BIN/_cmdline-tools.zip"
  TMP_DIR="$BIN/_cmdline-tools-extract"
  echo "  Downloading cmdline-tools..."
  wget -q --show-progress -O "$TMP_ZIP" "$CMDLINE_TOOLS_URL" \
    || die "cmdline-tools download failed"
  echo "  Extracting..."
  mkdir -p "$TMP_DIR"
  unzip -q "$TMP_ZIP" -d "$TMP_DIR"
  # zip unpacks to cmdline-tools/ — move into SDK root
  mv "$TMP_DIR/cmdline-tools" "$SDK/cmdline-tools"
  rm -rf "$TMP_DIR" "$TMP_ZIP"
  chmod +x "$SDK/cmdline-tools/bin/sdkmanager"
  ok "cmdline-tools installed → $SDK/cmdline-tools"
fi

# ── 4. Java 24 (Eclipse Temurin) — must be installed BEFORE sdkmanager calls ──
step "Java $JAVA_MAJOR (Eclipse Temurin LTS)"

if [[ -x "$JAVA_HOME_DIR/bin/java" ]]; then
  INSTALLED_JAVA=$("$JAVA_HOME_DIR/bin/java" -version 2>&1 | head -1)
  skip "Java — $INSTALLED_JAVA"
else
  TMP_TGZ="$BIN/_jdk24.tar.gz"
  TMP_DIR="$BIN/_jdk24-extract"

  echo "  Downloading Eclipse Temurin JDK $JAVA_MAJOR (latest GA)..."

  # Follow redirects — Adoptium API returns the actual latest GA release
  wget -q --show-progress -L \
    --header="Accept: application/octet-stream" \
    "https://api.adoptium.net/v3/binary/latest/${JAVA_MAJOR}/ga/linux/x64/jdk/hotspot/normal/eclipse" \
    -O "$TMP_TGZ" \
    || die "JDK $JAVA_MAJOR download failed. Check https://adoptium.net for manual download."

  echo "  Extracting..."
  mkdir -p "$TMP_DIR"
  tar -xzf "$TMP_TGZ" -C "$TMP_DIR"

  # Temurin extracts to jdk-24.x.x+y/ — move contents into .bin/java/
  EXTRACTED=$(ls "$TMP_DIR")
  [[ -n "$EXTRACTED" ]] || die "JDK extraction produced empty directory"
  mv "$TMP_DIR/$EXTRACTED"/* "$JAVA_HOME_DIR/"
  rm -rf "$TMP_DIR" "$TMP_TGZ"

  JAVA_VER=$("$JAVA_HOME_DIR/bin/java" -version 2>&1 | head -1)
  ok "Java installed → $JAVA_HOME_DIR  ($JAVA_VER)"
fi

# ── 5. SDK licenses ───────────────────────────────────────────────────────────
step "SDK licenses"
accept_licenses
ok "Licenses accepted"

# ── 6. SDK packages via sdkmanager ────────────────────────────────────────────
step "Android SDK packages"

install_sdk_pkg() {
  local pkg="$1"
  local check_path="$2"   # relative to SDK root — used to detect existing install
  local label="$3"

  if [[ -e "$SDK/$check_path" ]]; then
    skip "$label"
    return
  fi
  echo "  Installing $label..."
  # sdkmanager reads licenses from $SDK/licenses which we already wrote
  ANDROID_HOME="$SDK" \
  JAVA_HOME="$JAVA_HOME_DIR" \
  JAVA_TOOL_OPTIONS="-XX:-UsePerfData" \
    "$SDK/cmdline-tools/bin/sdkmanager" \
    --sdk_root="$SDK" \
    "$pkg" 2>&1 \
    | grep -Ev "^$|^\[=|Preparing|Unzipping|Warning: File|^Done" \
    | tail -5 || true
  ok "$label installed"
}

install_sdk_pkg "platform-tools"      "platform-tools/adb"              "platform-tools"



# ── 7. Write env.sh ────────────────────────────────────────────────────────────
step "Writing env file"

cat > "$ENV_FILE" <<EOF
export JAVA_HOME="$JAVA_HOME_DIR"
export ANDROID_HOME="$SDK"

# Keep Gradle caches on the workspace disk
export GRADLE_USER_HOME="$GRADLE_USER_HOME"

export JAVA_TOOL_OPTIONS="-XX:-UsePerfData --enable-native-access=ALL-UNNAMED"

export PATH="\$JAVA_HOME/bin:\$ANDROID_HOME/platform-tools:\$ANDROID_HOME/cmdline-tools/bin:\$PATH"
EOF

ok "env.sh written → $ENV_FILE"

# ── 8. Write local.properties ─────────────────────────────────────────────────
step "Writing local.properties"

cat > "local.properties" <<EOF
sdk.dir=$SDK
EOF

ok "local.properties written → local.properties"

# ── 9. Verify everything ───────────────────────────────────────────────────────
step "Verification"

source "$ENV_FILE"

java_ok=false; sdk_ok=false

"java" -version &>/dev/null    && java_ok=true
"adb" --version &>/dev/null    && sdk_ok=true

$java_ok && ok "Java $JAVA_MAJOR:  $(java -version 2>&1 | head -1)" \
         || warn "Java $JAVA_MAJOR — verification failed"
$sdk_ok  && ok "Android SDK: $ANDROID_HOME" \
         || warn "Android SDK — adb not found"

USED=$(du -sh "$BIN" | cut -f1)
echo ""
echo "  Total size: $USED"

# ── 10. Summary ────────────────────────────────────────────────────────────────
cat <<SUMMARY


━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
  Setup complete!  All tools are in $BIN
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

  What this script installs
  ─────────────────────────
  Java:          Eclipse Temurin JDK $JAVA_MAJOR
  cmdline-tools: sdkmanager + SDK license acceptance
  platform-tools: adb, fastboot, etc.

  Directory layout
  ────────────────
  .bin/
  ├── android-sdk/          ANDROID_HOME
  │   ├── cmdline-tools/    sdkmanager + license acceptance
  │   ├── platform-tools/
  │   (ndk/, cmake/, build-tools/, platforms/ auto-populated by AGP on first build)
  ├── java/                 JAVA_HOME  (JDK $JAVA_MAJOR)
  └── .gradle/              GRADLE_USER_HOME (Gradle cache)

  To use in any shell or script
  ─────────────────────────────
  source $ENV_FILE

  To generate or replace the release keystore (app/keystore.jks)
  ─────────────────────────────
  Requires the KEYSTORE_PASSWORD, KEYSTORE_ENTRY_ALIAS, and
  KEYSTORE_ENTRY_PASSWORD secrets to already be set (see environment
  secrets). The script deletes any existing keystore before creating a new one:

  ./scripts/generate-keystore.sh

  For CI (.github/workflows/release.yml), also add a GitHub Actions repository
  secret named KEYSTORE containing \`base64 -w0 app/keystore.jks\` — see
  docs/releasing.md.


━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
SUMMARY

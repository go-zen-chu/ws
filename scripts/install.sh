#!/usr/bin/env bash
# Install ws on this device from Termux.
#
#   scripts/install.sh preview        preview app (xyz.amasuda.ws.preview) from the newest preview-release build
#   scripts/install.sh preview PR     preview app from a PR's CI build
#   scripts/install.sh release        app (xyz.amasuda.ws) from the latest GitHub Release
#
# By default the APK is handed to Android's installer (tap "Install" to confirm).
# WS_INSTALLER=adb installs silently with adb over Wireless debugging instead.
# Setup: docs/SETUP-GALAXY.md
set -euo pipefail

REPO="${WS_REPO:-go-zen-chu/ws}"
INSTALLER="${WS_INSTALLER:-android}"
WORK_DIR=""
trap '[[ -n "$WORK_DIR" ]] && rm -rf "$WORK_DIR"' EXIT

usage() {
	sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'
	exit 1
}

require_tools() {
	command -v gh >/dev/null || { echo "gh not found: pkg install gh && gh auth login" >&2; exit 1; }
	if [[ "$INSTALLER" == "adb" ]]; then
		require_adb
	else
		command -v termux-open >/dev/null || { echo "termux-open not found: pkg install termux-tools" >&2; exit 1; }
	fi
}

require_adb() {
	command -v adb >/dev/null || { echo "adb not found: pkg install android-tools" >&2; exit 1; }
	if ! adb get-state >/dev/null 2>&1; then
		echo "adb is not connected to this device. Open Developer options → Wireless debugging, then:" >&2
		echo "  adb pair localhost:<pairing port> <pairing code>   # first time only" >&2
		echo "  adb connect localhost:<connection port>" >&2
		exit 1
	fi
}

install_preview_release() {
	local tag
	tag=$(gh release list -R "$REPO" --limit 50 --json tagName,isPrerelease \
		-q '[.[] | select(.isPrerelease and (.tagName | endswith("-preview")))][0].tagName // empty')
	[[ -n "$tag" ]] || { echo "No preview pre-release yet (they are published on every merge to preview-release)" >&2; exit 1; }
	WORK_DIR=$(mktemp -d)
	gh release download "$tag" -R "$REPO" --pattern 'ws-preview-*.apk' -D "$WORK_DIR"
	echo "Installing $tag as ws preview"
	# -d: a PR build installed earlier can have a higher versionCode
	install_apk "$WORK_DIR"/*.apk -d
}

install_preview_pr() {
	local pr="$1"
	local head
	head=$(gh pr view "$pr" -R "$REPO" --json headRefOid -q .headRefOid)
	# The build of the PR's current head, so a stale build is never installed by mistake.
	local run status
	read -r run status < <(gh run list -R "$REPO" --workflow ci.yml --commit "$head" --event pull_request \
		--limit 1 --json databaseId,conclusion -q '.[0] | "\(.databaseId) \(.conclusion)"')
	if [[ -z "${run:-}" || "$run" == "null" ]]; then
		echo "CI has not started yet for the latest commit (${head:0:7}) of PR #$pr" >&2
		exit 1
	fi
	if [[ "$status" != "success" ]]; then
		echo "CI for the latest commit (${head:0:7}) of PR #$pr is ${status:-running}: https://github.com/$REPO/actions/runs/$run" >&2
		exit 1
	fi
	WORK_DIR=$(mktemp -d)
	gh run download "$run" -R "$REPO" -n ws-preview -D "$WORK_DIR"
	echo "Installing PR #$pr (${head:0:7}) as ws preview"
	# -d: switching between PRs can lower versionCode, so allow downgrades (preview is debuggable)
	install_apk "$WORK_DIR"/*.apk -d
}

install_release() {
	WORK_DIR=$(mktemp -d)
	gh release download -R "$REPO" --pattern 'ws-*.apk' -D "$WORK_DIR"
	echo "Installing $(basename "$WORK_DIR"/*.apk) as ws"
	install_apk "$WORK_DIR"/*.apk
}

install_apk() {
	local apk="$1"
	shift
	if [[ "$INSTALLER" == "adb" ]]; then
		adb install -r "$@" "$apk"
		return
	fi
	# Android's own installer. It cannot downgrade: if it says the app can't be installed, an
	# older build than the installed one was picked; uninstall ws preview and run again.
	termux-open --content-type application/vnd.android.package-archive "$apk"
	echo "Tap \"Install\" (or \"Update\") on the install screen"
	# termux-open returns immediately; keep the APK until the installer has read it.
	sleep 15
}

case "${1:-}" in
preview)
	require_tools
	if [[ -n "${2:-}" ]]; then
		install_preview_pr "$2"
	else
		install_preview_release
	fi
	;;
release)
	require_tools
	install_release
	;;
*) usage ;;
esac

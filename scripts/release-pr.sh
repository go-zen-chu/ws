#!/usr/bin/env bash
# Opens or updates the standing "Release: preview-release → main" PR (run by CI on pushes to preview-release).
# The body lists the PRs merged into preview-release since the last release (scripts/release_pr_body.py)
# and keeps the summary an agent wrote at the top.
#
# Needs: GH_TOKEN, GH_REPO, a full clone; optional PREVIEW_URL (the preview pre-release of this commit).
set -euo pipefail

BASE=main
HEAD=preview-release
TITLE="Release: $HEAD → $BASE"

git fetch --quiet origin "$BASE" "$HEAD"
range="origin/$BASE..origin/$HEAD"
if [[ -z "$(git rev-list -n1 "$range")" ]]; then
	echo "$HEAD has nothing that $BASE lacks"
	exit 0
fi

# Merged PRs show up as "Merge pull request #N" commits on preview-release's first-parent line.
# Sync PRs (main → preview-release) are skipped: their changes are already on main.
numbers=$(git log --first-parent --merges --format=%s "$range" | sed -n 's/^Merge pull request #\([0-9][0-9]*\) .*/\1/p')
prs=$(for n in $numbers; do
	gh pr view "$n" --json number,title,url,body,files,labels,headRefName
done | jq -s "[.[] | select(.headRefName != \"$BASE\")]")

existing=$(gh pr list --base "$BASE" --head "$HEAD" --state open --json number,body -q '.[0] // {}')
body_file=$(mktemp)
trap 'rm -f "$body_file"' EXIT
jq -n --argjson prs "$prs" --argjson existing "$existing" \
	--arg head "$(git rev-parse "origin/$HEAD")" --arg preview "${PREVIEW_URL:-}" \
	'{prs: $prs, body: ($existing.body // ""), head: $head, preview: $preview}' |
	python3 "$(dirname "$0")/release_pr_body.py" >"$body_file"

number=$(jq -r '.number // empty' <<<"$existing")
if [[ -n "$number" ]]; then
	gh pr edit "$number" --body-file "$body_file"
else
	gh pr create --base "$BASE" --head "$HEAD" --title "$TITLE" --body-file "$body_file"
fi

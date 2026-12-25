# ws

A development workspace Android app for Samsung Galaxy DeX (Kotlin, no dependencies).

## Language

- This repository is public, so everything written to it or to GitHub is in English: PR titles and bodies (including the release PR summary), commit messages, review and PR comments, issues, release notes, docs (README, `docs/`, PROJECT.md, design docs, CLAUDE.md) and code comments. Write English even when the owner talks to you in Japanese. The only exception is UI text that is deliberately localized (see the next line)
- The app UI is English by default and Japanese when the device language is Japanese. Put every user-facing string in `app/src/main/res/values/strings.xml` (English) and `values-ja/strings.xml` (Japanese); never hard-code UI text in Kotlin

## Project page

Design, architecture, TODOs and the decision log are in [docs/PROJECT.md](docs/PROJECT.md).

- Read it before starting work
- When you change features, screens, stored data or the file layout, update the matching parts of PROJECT.md in the same commit
- Move finished TODOs to "Done", and add newly found issues to TODO
- Add one line to the decision log when you decide on an approach

## Development

- Consider usability on both DeX (600dp wide or more) and phones (under 600dp)
- Keep logic that does not depend on Android outside `MainActivity`, and write JVM unit tests for it in `app/src/test`
- Check: `./gradlew testReleaseUnitTest lintRelease assembleRelease assembleDebug` (same as CI)
- Release train: open PRs against `preview-release` (never `main`) and turn on auto-merge with a merge commit: `gh pr create --base preview-release` then `gh pr merge --auto --merge`. Each merge publishes ws preview (`xyz.amasuda.ws.preview`) as a pre-release
- Never push to, approve or merge into `main`. The bot's standing PR "Release: preview-release → main" is merged only by the owner
- After your PR merges into `preview-release`, update that release PR's summary (`gh pr edit <N> --body-file …`): rewrite the text between `<!-- summary:start -->` and `<!-- summary:end -->` in English (like every PR body), 3–6 bullets covering the whole release so far (what users get, notable risks, what to check on a device). Leave the rest of the body alone; CI regenerates it
- Fill in the PR template's "Device check" so it ends up in the release PR
- If a "Sync main into preview-release" PR is left open, merge it with `gh pr merge <N> --merge`

## Running shell commands

Keep commands simple so they match the pre-approved patterns and do not stop for a permission prompt:

- One command per Bash call: no long `&&` chains of `git add` / `git commit` / `git push` / `gh pr create`
- No `cd` before git: run from the worktree root, or use `git -C <path>`
- No shell variables, `$(…)` substitutions or heredocs in commands
- Write commit messages and PR bodies to a file first (in the scratchpad), then pass them with `git commit -F <file>` and `gh pr create --body-file <file>` / `gh pr edit --body-file <file>`
- Never force-push or delete branches
- Plain `git add` / `git commit` / `git push` and `gh pr create` / `gh pr merge --auto` are pre-approved

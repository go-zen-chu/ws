#!/usr/bin/env python3
"""Builds the body of the standing "Release: preview-release → main" PR.

Reads a JSON object on stdin:
  {"prs": [gh pr view --json number,title,url,body,files,labels, ...],
   "body": "<the current release PR body, or empty>",
   "head": "<preview-release commit SHA>", "preview": "<preview pre-release URL, or empty>"}
and prints the new body. The summary between the summary markers is kept as is,
so an agent can write it once and later pushes only regenerate the rest.
"""
import json
import re
import sys

SUMMARY_START = "<!-- summary:start -->"
SUMMARY_END = "<!-- summary:end -->"
SUMMARY_PLACEHOLDER = (
    "_Not written yet. The agent whose PR merged writes it here "
    "(Japanese, 3-6 bullets: what users get, risks, what to check on a device)._"
)
INTERNAL_PREFIXES = (".github/", "docs/", "scripts/", "app/src/test/", "gradle/", "dotfiles/")
INTERNAL_FILES = ("build.gradle.kts", "app/build.gradle.kts", "settings.gradle.kts", "gradle.properties")
GROUPS = (("features", "Features"), ("fixes", "Fixes"), ("internal", "Internal"))
MAX_DESCRIPTION = 200
# Only list items count as device checks, so a trailing signature line in the last section is skipped.
LIST_ITEM = re.compile(r"^\s*(?:[-*+]|\d+\.)\s+(?:\[[ xX]\]\s*)?(\S.*)")
# Unchecked "CI: ..." items are covered by the required checks, so they are not device checks.
UNCHECKED = re.compile(r"^\s*[-*+]\s*\[ \]\s*(?!CI\b)(\S.*)")


def extract_summary(body):
    """Returns the summary section (between the markers) of an existing release PR body."""
    match = re.search(re.escape(SUMMARY_START) + r"(.*?)" + re.escape(SUMMARY_END), body or "", re.S)
    summary = re.sub(r"^\s*## Summary\s*", "", match.group(1)).strip() if match else ""
    return "" if summary == SUMMARY_PLACEHOLDER else summary


def sections(body):
    """Splits a PR body into {lowercased heading: text}, dropping HTML comments."""
    body = re.sub(r"<!--.*?-->", "", body or "", flags=re.S)
    result = {"": []}
    current = ""
    for line in body.splitlines():
        heading = re.match(r"#{1,6}\s+(.*)", line)
        if heading:
            current = heading.group(1).strip().lower()
            result.setdefault(current, [])
        else:
            result[current].append(line)
    return {name: "\n".join(lines).strip() for name, lines in result.items()}


def items(text):
    """Returns the non-empty lines of a section with list markers removed."""
    lines = (re.sub(r"^\s*(?:[-*+]|\d+\.)\s*(?:\[[ xX]\]\s*)?", "", line).strip() for line in text.splitlines())
    return [line for line in lines if line]


def section_items(parts, *keywords):
    """Returns the items of every section whose heading contains one of the keywords."""
    return [item for name, text in parts.items() if name and any(k in name for k in keywords) for item in items(text)]


def shorten(text):
    """Cuts text to one line of at most MAX_DESCRIPTION characters."""
    text = " ".join(text.split())
    return text if len(text) <= MAX_DESCRIPTION else text[: MAX_DESCRIPTION - 1].rstrip() + "…"


def describe(pr):
    """Returns a one-to-two sentence description of what a PR changed and why."""
    parts = sections(pr.get("body"))
    summary = section_items(parts, "summary")
    if summary:
        return shorten(summary[0])
    what = section_items(parts, "what")
    why = section_items(parts, "why")
    if what or why:
        text = what[0] if what else ""
        if why:
            text = f"{text} — why: {why[0]}" if text else why[0]
        return shorten(text)
    paragraphs = [p for p in re.split(r"\n\s*\n", "\n\n".join(parts.values())) if p.strip()]
    return shorten(" ".join(items(paragraphs[0]))) if paragraphs else ""


def group_of(pr):
    """Classifies a PR as a fix, an internal change or a feature."""
    labels = {label.get("name", "").lower() for label in pr.get("labels") or []}
    if "bug" in labels or re.match(r"(fix|fixes|fixed)\b", pr.get("title", ""), re.I):
        return "fixes"
    paths = [f.get("path", "") for f in pr.get("files") or []]
    if paths and all(p.startswith(INTERNAL_PREFIXES) or p in INTERNAL_FILES or p.endswith(".md") for p in paths):
        return "internal"
    return "features"


def device_checks(pr):
    """Returns what the PR asks to check on a device: its device sections and unchecked test items."""
    parts = sections(pr.get("body"))
    unchecked = [m.group(1).strip() for text in parts.values() for m in map(UNCHECKED.match, text.splitlines()) if m]
    listed = [m.group(1).strip() for name, text in parts.items() if "device" in name
              for m in map(LIST_ITEM.match, text.splitlines()) if m]
    checks = listed + unchecked
    return [shorten(check) for check in dict.fromkeys(checks)]


def render(data, summary):
    """Renders the full release PR body from the merged PRs and the kept summary."""
    prs = sorted(data.get("prs") or [], key=lambda pr: pr["number"])
    lines = [SUMMARY_START, "## Summary", "", summary or SUMMARY_PLACEHOLDER, SUMMARY_END, ""]
    lines.append("<!-- Everything below is regenerated on every push to preview-release. -->")
    if not prs:
        lines += ["", "No PRs merged into preview-release since the last release."]
    for key, title in GROUPS:
        members = [pr for pr in prs if group_of(pr) == key]
        if not members:
            continue
        lines += ["", f"## {title}", ""]
        for pr in members:
            description = describe(pr)
            entry = f"- [#{pr['number']}]({pr['url']}) **{pr['title']}**"
            lines.append(f"{entry}  \n  {description}" if description else entry)
    checks = [(pr, check) for pr in prs for check in device_checks(pr)]
    if checks:
        lines += ["", "## Check on a device", ""]
        lines += [f"- [ ] #{pr['number']}: {check}" for pr, check in checks]
    footer = f"Generated for `{(data.get('head') or '')[:7]}`."
    if data.get("preview"):
        footer += f" Preview build: {data['preview']}"
    lines += ["", "---", footer, ""]
    return "\n".join(lines)


def main():
    """Reads the input JSON from stdin and prints the release PR body."""
    data = json.load(sys.stdin)
    sys.stdout.write(render(data, extract_summary(data.get("body"))))


if __name__ == "__main__":
    main()

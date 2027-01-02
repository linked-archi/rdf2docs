#!/usr/bin/env python3
"""Prepare and publish an rdf2docs release; preview only unless --publish is given."""

import argparse
import datetime
import difflib
import json
from pathlib import Path
import re
import subprocess
import sys
import time


ROOT = Path(__file__).resolve().parents[1]
VERSION = r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)"
EXAMPLES = (
    "README.md",
    "docs/00-cli.md",
    "docs/03-devops.md",
    "ci/README.md",
    "ci/github/rdf2docs.yml",
    "ci/gitlab/rdf2docs.gitlab-ci.yml",
)
STATE = "docs/04-current-state.md"


def fail(message):
    raise ValueError(message)


def run(*args, capture=True):
    result = subprocess.run(args, cwd=ROOT, text=True, capture_output=capture, check=True)
    return result.stdout.strip() if capture else None


def version_tuple(value):
    if not re.fullmatch(VERSION, value):
        fail("Use a stable version MAJOR.MINOR.PATCH, such as 0.2.0 (no leading v).")
    return tuple(map(int, value.split(".")))


def current_version():
    matches = re.findall(r"^version=(.+)$", (ROOT / "gradle.properties").read_text(), re.M)
    if len(matches) != 1:
        fail("Expected one version= entry in gradle.properties.")
    version_tuple(matches[0])
    return matches[0]


def update_examples(text, version):
    """Update rdf2docs references, leaving dependency and modelling-language versions alone."""
    minor = ".".join(version.split(".")[:2])

    def pin(match):
        value = version if match[2].count(".") == 2 else minor
        return match[1] + value

    text = re.sub(r"rdf2docs-\d+\.\d+\.\d+-all\.jar", f"rdf2docs-{version}-all.jar", text)
    text = re.sub(r"(ghcr\.io/linked-archi/rdf2docs:)(\d+\.\d+(?:\.\d+)?)", pin, text)
    text = re.sub(r"(`:)(\d+\.\d+(?:\.\d+)?)(?=`)", pin, text)
    text = re.sub(r"(version \(`)(\d+\.\d+(?:\.\d+)?)(?=`)", pin, text)
    text = re.sub(r"(?<=the latest )\d+\.\d+\.x\b", f"{minor}.x", text)
    text = re.sub(r"^(\s*# )\d+\.\d+(?=: the latest )", rf"\g<1>{minor}", text, flags=re.M)
    # The GitLab template's comment uses a bare :VERSION to demonstrate an exact pin.
    text = re.sub(r":\d+\.\d+\.\d+(?= pins one release)", f":{version}", text)
    return text


def update_state(text, version):
    """Set the version and the date of its release on the page about the current state.

    Fails if the page does not say what the version brings, which the script cannot write.
    """
    for start, middle in (("**Application version:** `", "`, released on "),
                          ("The version is `", "`, in `gradle.properties`, released on ")):
        text, lines = re.subn(rf"^({re.escape(start)})[^`]+({re.escape(middle)})\d{{4}}-\d{{2}}-\d{{2}}",
                              rf"\g<1>{version}\g<2>{datetime.date.today()}", text, flags=re.M)
        if lines != 1:
            fail(f"Expected one line '{start}<version>{middle}<date>' in {STATE}.")
    status = re.search(r"^\*\*Implementation status:\*\*.*?(?=\n\n|\Z)", text, re.M | re.S)
    if not status or f"`{version}`" not in status[0]:
        fail(f"In {STATE}, the Implementation status does not name `{version}`. "
             "Say there which changes are released in that version.")
    if f"The last release is `{version}`" not in text:
        fail(f"{STATE} does not say that the last release is `{version}`. Say in its Summary what that release brings.")
    return text


def prepare(version):
    if version_tuple(version) <= version_tuple(current_version()):
        fail("The new version must be greater than gradle.properties' version.")
    changes = {}
    path = ROOT / "gradle.properties"
    before = path.read_text()
    changes[path] = (before, re.sub(r"^version=.+$", f"version={version}", before, flags=re.M))

    path = ROOT / "CHANGELOG.md"
    before = path.read_text()
    if len(re.findall(r"^## Unreleased$", before, re.M)) != 1:
        fail("Expected one '## Unreleased' section in CHANGELOG.md.")
    notes = re.split(r"^## ", before.split("## Unreleased\n", 1)[1], maxsplit=1, flags=re.M)[0]
    if not notes.strip():
        fail("Add release notes under '## Unreleased' before releasing.")
    if re.search(rf"^## {re.escape(version)}(?:\s|$)", before, re.M):
        fail(f"CHANGELOG.md already contains {version}.")
    after = before.replace("## Unreleased\n", f"## Unreleased\n\n## {version} — {datetime.date.today()}\n", 1)
    changes[path] = (before, after)

    path = ROOT / STATE
    before = path.read_text()
    changes[path] = (before, update_state(before, version))
    for name in EXAMPLES:
        path = ROOT / name
        before = path.read_text()
        after = update_examples(before, version)
        if before != after:
            changes[path] = (before, after)
    return changes


def github_repo(url):
    match = re.fullmatch(r"(?:git@github\.com:|https://github\.com/|ssh://git@github\.com/)([^/]+/[^/]+?)(?:\.git)?", url)
    if not match:
        fail("origin must use a GitHub SSH or HTTPS URL.")
    return match[1]


def release_text(version):
    """Return the text of a version's release on GitHub, made from the version's section of the changelog.

    Fails if the changelog has no section for the version, or if the section is empty.
    """
    sections = re.split(r"^## ", (ROOT / "CHANGELOG.md").read_text(), flags=re.M)[1:]
    versions = [section.split(maxsplit=1)[0] for section in sections]
    if version not in versions:
        fail(f"CHANGELOG.md has no section for {version}.")
    index = versions.index(version)
    text = sections[index].partition("\n")[2].strip()
    if not text:
        fail(f"CHANGELOG.md has no release notes for {version}.")
    # GitHub shows every line break in the text of a release, so the lines of a paragraph or of a list entry are joined.
    # Every second part is a code block, which keeps its lines.
    parts = re.split(r"(^ *```.*?^ *```$)", text, flags=re.M | re.S)
    parts[::2] = [re.sub(r"(?<=\S)\n *(?=\S)(?!- |#+ )", " ", part) for part in parts[::2]]
    text = "".join(parts)
    # A relative link does not work on the release's page, so it gets the file's address at the release's tag.
    address = "https://github.com/" + github_repo(run("git", "remote", "get-url", "origin"))
    text = re.sub(r"\]\((?!https?://)", f"]({address}/blob/v{version}/", text)
    # The section below a version's is the one of the release before it.
    if index + 1 < len(versions):
        text += f"\n\n**Full Changelog**: {address}/compare/v{versions[index + 1]}...v{version}"
    return text


def remote_tags():
    tags = {}
    for line in run("git", "ls-remote", "--tags", "origin").splitlines():
        sha, ref = line.split()
        name = ref.removeprefix("refs/tags/")
        # Prefer the peeled commit of an annotated tag over the tag object's SHA.
        if name.endswith("^{}"):
            tags[name[:-3]] = sha
        else:
            tags.setdefault(name, sha)
    return tags


def check_tags(version, tags, head=None):
    for tag, sha in tags.items():
        if re.fullmatch("v" + VERSION, tag):
            if version_tuple(tag[1:]) > version_tuple(version):
                fail(f"A newer release tag already exists: {tag}.")
            if tag == "v" + version and (head is None or sha != head):
                fail(f"Tag {tag} already exists; tags are never replaced.")


def local_tags():
    return {tag: run("git", "rev-parse", tag + "^{commit}")
            for tag in run("git", "tag", "--list", "v*.*.*").splitlines()
            if re.fullmatch("v" + VERSION, tag)}


def wait_for_workflow(repo, workflow, branch, sha):
    print(f"Waiting for {workflow} on {sha[:12]}…", flush=True)
    deadline = time.monotonic() + 180
    while True:
        runs = json.loads(run(
            "gh", "run", "list", "--repo", repo, "--workflow", workflow,
            "--branch", branch, "--commit", sha, "--event", "push", "--limit", "1",
            "--json", "databaseId,headSha,status,conclusion,url",
        ))
        if runs:
            workflow_run = runs[0]
            if workflow_run["headSha"] != sha:
                fail("GitHub returned a workflow run for another commit.")
            print(workflow_run["url"], flush=True)
            if workflow_run["status"] != "completed":
                run("gh", "run", "watch", str(workflow_run["databaseId"]),
                    "--repo", repo, "--exit-status", capture=False)
                workflow_run = json.loads(run("gh", "run", "view", str(workflow_run["databaseId"]),
                                              "--repo", repo, "--json", "conclusion"))
            if workflow_run["conclusion"] != "success":
                fail(f"{workflow} did not succeed ({workflow_run['conclusion']}).")
            return
        if time.monotonic() >= deadline:
            fail(f"No {workflow} run appeared within three minutes. Check GitHub Actions.")
        time.sleep(5)


def publish(version, resume):
    if run("git", "branch", "--show-current") != "main":
        fail("Publish from main.")
    if run("git", "status", "--porcelain"):
        fail("Commit or stash all changes, including untracked files, before publishing.")
    repo = github_repo(run("git", "remote", "get-url", "--push", "origin"))
    if github_repo(run("git", "remote", "get-url", "origin")) != repo:
        fail("origin's fetch and push URLs must refer to the same repository.")
    run("gh", "auth", "status", "--hostname", "github.com")
    run("git", "var", "GIT_AUTHOR_IDENT")
    run("git", "var", "GIT_COMMITTER_IDENT")
    run("git", "fetch", "--no-tags", "origin", "main", capture=False)
    run("git", "merge-base", "--is-ancestor", "FETCH_HEAD", "HEAD")
    head = run("git", "rev-parse", "HEAD")
    tags = remote_tags()
    check_tags(version, tags, head if resume else None)
    check_tags(version, local_tags(), head if resume else None)

    if resume:
        changelog = (ROOT / "CHANGELOG.md").read_text()
        if current_version() != version or not re.search(rf"^## {re.escape(version)} — \d{{4}}-\d{{2}}-\d{{2}}$", changelog, re.M):
            fail("--resume needs the prepared release version and dated changelog entry committed on main.")
    else:
        changes = prepare(version)
        for path, (_, after) in changes.items():
            path.write_text(after)
        run("git", "add", "--", *(str(path.relative_to(ROOT)) for path in changes))
        run("git", "commit", "-m", f"Release v{version}", capture=False)
        head = run("git", "rev-parse", "HEAD")

    # An explicit SHA/refspec prevents push.default or a changed branch from choosing another commit.
    run("git", "-c", "push.followTags=false", "push", "origin", f"{head}:refs/heads/main", capture=False)
    wait_for_workflow(repo, "ci.yml", "main", head)
    if run("git", "rev-parse", "HEAD") != head or run("git", "status", "--porcelain"):
        fail("The checkout changed while CI ran; refusing to tag. Restore it before resuming.")
    remote_main = run("git", "ls-remote", "origin", "refs/heads/main").split()[0]
    if remote_main != head:
        fail("origin/main changed while CI ran. Update main and prepare/resume the release there.")
    tags = remote_tags()
    check_tags(version, tags, head)
    check_tags(version, local_tags(), head)
    tag = "v" + version
    if tag not in tags:
        if tag not in local_tags():
            run("git", "tag", "-a", tag, head, "-m", f"rdf2docs {version}")
        run("git", "-c", "push.followTags=false", "push", "origin", f"refs/tags/{tag}:refs/tags/{tag}", capture=False)
    wait_for_workflow(repo, "release.yml", tag, head)
    print(f"Published https://github.com/{repo}/releases/tag/{tag}; the release workflow also deployed the demo.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("version", help="stable release version, e.g. 0.2.0")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--publish", action="store_true", help="commit, push main, wait for CI, push the tag, and watch the release")
    mode.add_argument("--dry-run", action="store_true", help="preview the diff without changes or network calls (default)")
    mode.add_argument("--notes", action="store_true", help="print the text of the version's release on GitHub, from its section of CHANGELOG.md")
    parser.add_argument("--resume", action="store_true", help="with --publish, resume an already committed release after an interruption")
    args = parser.parse_args()
    try:
        version_tuple(args.version)
        if args.resume and not args.publish:
            fail("--resume requires --publish.")
        if args.publish:
            publish(args.version, args.resume)
        elif args.notes:
            print(release_text(args.version))
        else:
            check_tags(args.version, local_tags())
            for path, (before, after) in prepare(args.version).items():
                name = str(path.relative_to(ROOT))
                sys.stdout.writelines(difflib.unified_diff(before.splitlines(True), after.splitlines(True),
                                                         fromfile="a/" + name, tofile="b/" + name))
            print(f"\nPreview only. To publish: scripts/release.py {args.version} --publish")
        return 0
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        print(f"Release stopped: {error}", file=sys.stderr)
        if isinstance(error, subprocess.CalledProcessError) and error.stderr:
            print(error.stderr.strip(), file=sys.stderr)
        if args.publish:
            print("No commits or tags were reset. Inspect git status and GitHub Actions. Once the release files\n"
                  f"are committed and any CI failure is fixed, resume with: scripts/release.py {args.version} --publish --resume\n"
                  "If the release workflow itself failed, rerun its failed jobs in GitHub Actions first.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

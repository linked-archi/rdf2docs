#!/usr/bin/env python3
"""Tag a version of the npm package @linked.archi/diagram-viewport; preview only unless --publish is given.

The tag, diagram-viewport-v<version>, starts the workflow diagram-viewport.yml, which stages the version on npm.
"""

import argparse
import difflib
import json
import re
import subprocess
import sys

import release


PACKAGE = "@linked.archi/diagram-viewport"
MANIFEST = "packages/diagram-viewport/package.json"
TAG_PREFIX = "diagram-viewport-v"
WORKFLOW = "diagram-viewport.yml"
# The GitHub environment of the workflow's job npm, which stages the package.
ENVIRONMENT = "npm"
# A version with a label, such as 0.3.0-rc.1, is a pre-release: the workflow stages it under npm's dist-tag next.
VERSION = release.VERSION + r"(-[0-9A-Za-z.-]+)?"


def numbers(version):
    """Return the three numbers of a version, without its label. Fails if the text is not a version."""
    match = re.fullmatch(VERSION, version)
    if not match:
        release.fail("Use a version MAJOR.MINOR.PATCH, such as 0.2.0, or a pre-release such as 0.3.0-rc.1 "
                     "(no leading v).")
    return tuple(map(int, match.groups()[:3]))


def with_version(manifest, version):
    """Return package.json's text with the version changed and every other character as it was."""
    after, count = re.subn(r'^(\s*"version":\s*")[^"]*(")', rf"\g<1>{version}\g<2>", manifest, flags=re.M)
    if count != 1:
        release.fail(f'Expected one "version" line in {MANIFEST}.')
    return after


def check_changelog(version):
    """Fail unless the changelog has an entry for the version. A pre-release needs the entry of its final version."""
    final = version.split("-")[0]
    changelog = (release.ROOT / "CHANGELOG.md").read_text()
    if not re.search(rf"`{re.escape(PACKAGE)}` {re.escape(final)}(?![0-9])(?!\.[0-9])", changelog):
        release.fail(f"CHANGELOG.md has no entry for `{PACKAGE}` {final}. Add one that names the package and the "
                     "version in this form.")


def plan(version):
    """Return package.json's text as it is and as the release needs it. Both are the same if it has the version."""
    numbers(version)
    before = (release.ROOT / MANIFEST).read_text()
    current = json.loads(before)["version"]
    if numbers(version) < numbers(current):
        release.fail(f"{MANIFEST} has the later version {current}.")
    check_changelog(version)
    return before, before if current == version else with_version(before, version)


def check_tags(version, tags, head):
    """Fail if a tag of a later version exists, or if the version's tag exists on another commit than head.

    tags gives each tag's commit. Only the package's tags count: rdf2docs's own, such as v0.5.0, are passed over.
    """
    for tag, sha in tags.items():
        if not tag.startswith(TAG_PREFIX) or not re.fullmatch(VERSION, tag[len(TAG_PREFIX):]):
            continue
        if numbers(tag[len(TAG_PREFIX):]) > numbers(version):
            release.fail(f"A tag of a later version already exists: {tag}.")
        if tag == TAG_PREFIX + version and sha != head:
            release.fail(f"Tag {tag} already exists on another commit; tags are never replaced.")


def local_tags():
    return {tag: release.run("git", "rev-parse", tag + "^{commit}")
            for tag in release.run("git", "tag", "--list", TAG_PREFIX + "*").splitlines()}


def check_environment(repo):
    """Fail unless the environment of the job that stages the package exists and has a required reviewer.

    GitHub creates an environment that a job names and the repository does not have, and gives it no rules. The job
    then stages the package as soon as the tag is pushed, without waiting for a review.
    """
    settings = f"https://github.com/{repo}/settings/environments"
    try:
        environment = json.loads(release.run("gh", "api", f"repos/{repo}/environments/{ENVIRONMENT}"))
    except subprocess.CalledProcessError as error:
        if "HTTP 404" not in (error.stderr or ""):
            raise
        release.fail(f"{repo} has no environment {ENVIRONMENT}. GitHub would create it without rules for the tag's "
                     "run, and the job npm would stage the package without a review. Create the environment with a "
                     f"required reviewer, then run the command again: {settings}")
    if not any(rule.get("type") == "required_reviewers" and rule.get("reviewers")
               for rule in environment.get("protection_rules", [])):
        release.fail(f"The environment {ENVIRONMENT} of {repo} has no required reviewer, so the job npm would stage "
                     f"the package without a review. Add a required reviewer, then run the command again: {settings}")


def publish(version):
    if release.run("git", "branch", "--show-current") != "main":
        release.fail("Release from main.")
    if release.run("git", "status", "--porcelain"):
        release.fail("Commit or stash all changes, including untracked files, before releasing.")
    repo = release.github_repo(release.run("git", "remote", "get-url", "--push", "origin"))
    if release.github_repo(release.run("git", "remote", "get-url", "origin")) != repo:
        release.fail("origin's fetch and push URLs must refer to the same repository.")
    release.run("gh", "auth", "status", "--hostname", "github.com")
    check_environment(repo)
    release.run("git", "var", "GIT_AUTHOR_IDENT")
    release.run("git", "var", "GIT_COMMITTER_IDENT")
    release.run("git", "fetch", "--no-tags", "origin", "main", capture=False)
    release.run("git", "merge-base", "--is-ancestor", "FETCH_HEAD", "HEAD")
    before, after = plan(version)
    tag = TAG_PREFIX + version
    head = release.run("git", "rev-parse", "HEAD")
    # The version's tag may exist already if this command was stopped after it made the tag. It then has to be on the
    # commit that is released. If the version still needs a commit, no commit can have the tag yet.
    tagged = head if before == after else None
    check_tags(version, release.remote_tags(), tagged)
    check_tags(version, local_tags(), tagged)

    if before != after:
        (release.ROOT / MANIFEST).write_text(after)
        release.run("git", "add", "--", MANIFEST)
        release.run("git", "commit", "-m", f"Release diagram-viewport {version}", capture=False)
        head = release.run("git", "rev-parse", "HEAD")

    # An explicit SHA/refspec prevents push.default or a changed branch from choosing another commit.
    release.run("git", "-c", "push.followTags=false", "push", "origin", f"{head}:refs/heads/main", capture=False)
    # CI tests the pages that use the viewport's script, and the package's own workflow packs it and tries it.
    for workflow in ("ci.yml", WORKFLOW):
        release.wait_for_workflow(repo, workflow, "main", head)
    if release.run("git", "rev-parse", "HEAD") != head or release.run("git", "status", "--porcelain"):
        release.fail("The checkout changed while the checks ran; refusing to tag. Restore it, then run the command "
                     "again.")
    remote_main = release.run("git", "ls-remote", "origin", "refs/heads/main").split()[0]
    if remote_main != head:
        release.fail("origin/main changed while the checks ran. Update main, then run the command again.")
    tags = release.remote_tags()
    check_tags(version, tags, head)
    check_tags(version, local_tags(), head)
    if tag not in tags:
        if tag not in local_tags():
            release.run("git", "tag", "-a", tag, head, "-m", f"{PACKAGE} {version}")
        release.run("git", "-c", "push.followTags=false", "push", "origin", f"refs/tags/{tag}:refs/tags/{tag}",
                    capture=False)
    print(f"{tag} is on GitHub. Two approvals publish {PACKAGE}@{version}:\n"
          f"1. On GitHub, the tag's run of {WORKFLOW} waits at the job npm for the environment's reviewer:\n"
          f"   https://github.com/{repo}/actions/workflows/{WORKFLOW}\n"
          "2. On npm, with two-factor authentication, approve the staged version on the package's Staged Packages\n"
          f"   tab, or with: npm stage list {PACKAGE}, then npm stage approve <stage-id>")


def preview(version):
    before, after = plan(version)
    head = release.run("git", "rev-parse", "HEAD")
    check_tags(version, local_tags(), head if before == after else None)
    if before == after:
        print(f"{MANIFEST} has {version} already: no commit is needed.")
    else:
        sys.stdout.writelines(difflib.unified_diff(before.splitlines(True), after.splitlines(True),
                                                 fromfile="a/" + MANIFEST, tofile="b/" + MANIFEST))
        print(f"\nThis change would be committed as: Release diagram-viewport {version}")
    dist_tag = "next" if "-" in version else "latest"
    print(f"The tag would be {TAG_PREFIX}{version}. Its run stages {PACKAGE}@{version} on npm under the dist-tag "
          f"{dist_tag}.")
    print(f"\nPreview only. To release: scripts/release_diagram_viewport.py {version} --publish")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("version", help="the package's version, such as 0.2.0, or a pre-release such as 0.3.0-rc.1")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--publish", action="store_true",
                      help="check that the environment npm has a required reviewer, commit the version if "
                           "package.json has another one, push main, wait for the checks, and push the tag")
    mode.add_argument("--dry-run", action="store_true",
                      help="show what a release would do, without changes or network calls (default)")
    args = parser.parse_args()
    try:
        numbers(args.version)
        if args.publish:
            publish(args.version)
        else:
            preview(args.version)
        return 0
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        print(f"Release stopped: {error}", file=sys.stderr)
        if isinstance(error, subprocess.CalledProcessError) and error.stderr:
            print(error.stderr.strip(), file=sys.stderr)
        if args.publish:
            print("No commit or tag was undone. Look at git status and at GitHub Actions. Once the fault is "
                  "corrected,\nrun the same command again: it makes no second commit and no second tag.",
                  file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

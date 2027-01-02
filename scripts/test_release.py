"""Exercise release preparation and publishing using disposable Git repositories and a fake GitHub CLI."""

import contextlib
import datetime
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import release


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "checkout"
        self.remote = Path(self.temp.name) / "origin.git"
        self.root.mkdir()
        # Keep fixtures independent of the real project's version: these tests also run on release commits.
        fixtures = {
            "gradle.properties": "version=0.1.0\nrdf4jVersion=6.0.0\n",
            "CHANGELOG.md": "# Changelog\n\n## Unreleased\n\n- A new feature.\n\n## 0.1.0\n\n- First release.\n",
            "README.md": "ArchiMate 3.2; Apache 2.0; D3 7.9.0\n"
                         "docker run ghcr.io/linked-archi/rdf2docs:0.1\n"
                         "java -jar rdf2docs-0.1.0-all.jar\n",
            "docs/00-cli.md": "java -jar build/libs/rdf2docs-0.1.0-all.jar --version\n",
            "docs/03-devops.md": "ArchiMate 3.2\nversion (`0.1.0`), its minor version (`0.1`, the latest of its fixes)\n"
                                 "ghcr.io/linked-archi/rdf2docs:0.1\njava -jar build/libs/rdf2docs-0.1.0-all.jar\n",
            "ci/README.md": "The templates run `:0.1`, the latest 0.1.x release.\n"
                            "`:0.1.0` pins one release; `:latest` follows every release.\n",
            "ci/github/rdf2docs.yml": "# 0.1: the latest 0.1.x release. ghcr.io/linked-archi/rdf2docs:0.1.0\n"
                                      "container: ghcr.io/linked-archi/rdf2docs:0.1\n",
            "ci/gitlab/rdf2docs.gitlab-ci.yml": "  # 0.1: the latest 0.1.x release. :0.1.0 pins one release\n"
                                               "  name: ghcr.io/linked-archi/rdf2docs:0.1\n",
        }
        for name, content in fixtures.items():
            dest = self.root / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_text(content)
        self.state = self.root / "docs/04-current-state.md"
        self.describe("0.2.0")
        self.git("init", "-b", "main")
        self.git("config", "user.name", "Release Test")
        self.git("config", "user.email", "release@example.invalid")
        self.git("config", "commit.gpgsign", "false")
        self.git("config", "tag.gpgsign", "false")
        self.git("add", ".")
        self.git("commit", "-m", "Initial sources")
        self.git("init", "--bare", str(self.remote))
        self.git("remote", "add", "origin", str(self.remote))
        self.git("push", "origin", "main")
        self.addCleanup(patch.stopall)
        patch.object(release, "ROOT", self.root).start()
        self.real_run = release.run
        patch.object(release, "run", side_effect=self.fake_run).start()
        self.calls = []
        self.ci_conclusion = "success"
        self.wrong_sha = False
        self.pending_ci = False
        self.during_ci = None

    def describe(self, version, status="The first features are released, in `0.1.0`; the new one\nis released, in `{}`",
                 last_release="The last release is `{}`. It brings a new feature. `0.1.0` was the first release."):
        """Write the page about the current state as it is before a release, with the text that describes the version."""
        self.state.write_text(
            "# Current State\n\n**Status date:** 2026-12-26  \n**Application version:** `0.1.0`, released on 2026-11-25  \n"
            f"**Implementation status:** {status.format(version)}\n\n## Summary\n\n- It runs.\n\n"
            f"{last_release.format(version)}\n\n## Version and release state\n\n"
            "The version is `0.1.0`, in `gradle.properties`, released on 2026-11-25. A release is a tag.\n")

    def git(self, *args):
        return subprocess.run(("git", *args), cwd=self.root, check=True, capture_output=True, text=True).stdout.strip()

    def fake_run(self, *args, **kwargs):
        self.calls.append(args)
        if args[0] != "gh":
            # Present the local test remote as a GitHub URL without contacting a real service.
            if args[:3] == ("git", "remote", "get-url"):
                return "git@github.com:example/rdf2docs.git"
            if kwargs.get("capture") is False:
                self.real_run(*args)
                return None
            return self.real_run(*args, **kwargs)
        if args[1:3] == ("auth", "status"):
            return "Authenticated"
        if args[1:3] == ("run", "list"):
            sha = args[args.index("--commit") + 1]
            workflow = args[args.index("--workflow") + 1]
            self.assertIn("--event", args)
            if workflow == "ci.yml":
                if self.during_ci:
                    self.during_ci()
                conclusion = self.ci_conclusion
                status = "in_progress" if self.pending_ci else "completed"
            else:
                self.assertIn("refs/tags/v0.2.0", self.git("ls-remote", "--tags", "origin"))
                conclusion, status = "success", "completed"
            return json.dumps([{
                "databaseId": 123, "headSha": "wrong" if self.wrong_sha else sha,
                "status": status, "conclusion": conclusion, "url": "https://example.invalid/run/123",
            }])
        if args[1:3] == ("run", "watch"):
            self.assertIn("--exit-status", args)
            return None
        if args[1:3] == ("run", "view"):
            return json.dumps({"conclusion": self.ci_conclusion})
        self.fail(f"Unexpected GitHub command: {args}")

    def publish(self, resume=False):
        with contextlib.redirect_stdout(io.StringIO()):
            release.publish("0.2.0", resume)

    def test_preview_does_not_write_or_contact_remote(self):
        before = self.git("status", "--porcelain")
        with patch("sys.argv", ["release.py", "0.2.0"]), contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(release.main(), 0)
        self.assertIn("+version=0.2.0", output.getvalue())
        self.assertEqual(self.git("status", "--porcelain"), before)
        self.assertFalse(any(cmd[0] == "gh" or "push" in cmd or "fetch" in cmd for cmd in self.calls))

    def test_publish_waits_for_ci_before_tag_and_updates_examples(self):
        self.pending_ci = True
        self.during_ci = lambda: self.assertEqual(self.git("ls-remote", "--tags", "origin"), "")
        self.publish()
        self.assertEqual(self.git("status", "--porcelain"), "")
        self.assertEqual(self.git("rev-parse", "v0.2.0^{commit}"), self.git("rev-parse", "HEAD"))
        self.assertEqual(self.git("log", "-1", "--format=%s"), "Release v0.2.0")
        self.assertIn("## Unreleased\n\n## 0.2.0 — ", (self.root / "CHANGELOG.md").read_text())
        self.assertIn("## 0.1.0", (self.root / "CHANGELOG.md").read_text())
        for name in release.EXAMPLES:
            text = (self.root / name).read_text()
            self.assertNotIn("rdf2docs:0.1", text)
            self.assertNotIn("rdf2docs-0.1.0-all.jar", text)
            self.assertNotIn("latest 0.1.x", text)
        self.assertIn("ArchiMate 3.2", (self.root / "docs/03-devops.md").read_text())
        state = self.state.read_text()
        today = datetime.date.today()
        self.assertIn(f"**Application version:** `0.2.0`, released on {today}  \n**Implementation status:**", state)
        self.assertIn(f"The version is `0.2.0`, in `gradle.properties`, released on {today}. A release is a tag.", state)
        self.assertIn("`0.1.0` was the first release.", state)
        ci = next(i for i, cmd in enumerate(self.calls) if cmd[:3] == ("gh", "run", "list"))
        tag = next(i for i, cmd in enumerate(self.calls) if cmd[:3] == ("git", "tag", "-a"))
        self.assertLess(ci, tag)

    def test_a_version_that_the_page_about_the_current_state_does_not_describe_is_rejected(self):
        unreleased = "The first features are released, in `0.1.0`; the new one is not released yet"
        for name, page in (
            ("Implementation status", dict(status=unreleased)),
            ("last release", dict(last_release="The last release is `0.1.0`, the first one.")),
        ):
            self.describe("0.2.0", **page)
            for publish in ([], ["--publish"]):
                self.git("commit", "-a", "--allow-empty", "-m", "Describe the state")
                before = self.git("rev-parse", "HEAD")
                with self.subTest(name, publish=publish), patch("sys.argv", ["release.py", "0.2.0", *publish]), \
                        contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()) as errors:
                    self.assertEqual(release.main(), 1)
                    self.assertRegex(errors.getvalue(), f"docs/04-current-state.md.*{name}.*0.2.0")
                self.assertEqual(self.git("rev-parse", "HEAD"), before)
                self.assertEqual(self.git("status", "--porcelain"), "")
        self.assertEqual(self.git("ls-remote", "--tags", "origin"), "")

    def test_a_page_about_the_current_state_without_its_version_lines_is_rejected(self):
        for line in ("**Application version:** `0.1.0`, released on 2026-11-25", "The version is `0.1.0`, in `gradle.properties`"):
            self.describe("0.2.0")
            self.state.write_text(self.state.read_text().replace(line, "The version is 0.1.0"))
            with self.subTest(line), self.assertRaisesRegex(ValueError, "docs/04-current-state.md"):
                release.prepare("0.2.0")

    def test_patch_keeps_minor_tag_and_updates_exact_pins(self):
        self.describe("0.1.1")
        changes = release.prepare("0.1.1")
        github = changes[self.root / "ci/github/rdf2docs.yml"][1]
        self.assertIn("container: ghcr.io/linked-archi/rdf2docs:0.1\n", github)
        self.assertIn("ghcr.io/linked-archi/rdf2docs:0.1.1", github)
        self.assertIn("latest 0.1.x", github)

    def test_failed_ci_does_not_tag_and_can_resume_without_another_commit(self):
        self.ci_conclusion = "failure"
        with self.assertRaisesRegex(ValueError, "ci.yml did not succeed"):
            self.publish()
        prepared = self.git("rev-parse", "HEAD")
        self.assertEqual(self.git("tag", "--list"), "")
        self.assertEqual(self.git("ls-remote", "--tags", "origin"), "")
        self.ci_conclusion = "success"
        self.publish(resume=True)
        self.assertEqual(self.git("rev-parse", "HEAD"), prepared)
        self.publish(resume=True)
        self.assertEqual(self.git("rev-parse", "HEAD"), prepared)

    def test_other_commit_or_cancelled_ci_cannot_authorize_tag(self):
        self.wrong_sha = True
        with self.assertRaisesRegex(ValueError, "another commit"):
            self.publish()
        self.wrong_sha = False
        self.pending_ci = True
        self.ci_conclusion = "cancelled"
        with self.assertRaisesRegex(ValueError, "cancelled"):
            self.publish(resume=True)
        self.assertEqual(self.git("tag", "--list"), "")

    def test_dirty_checkout_and_wrong_branch_are_rejected_before_network(self):
        (self.root / "untracked.txt").write_text("user work")
        with self.assertRaisesRegex(ValueError, "Commit or stash"):
            self.publish()
        (self.root / "untracked.txt").unlink()
        self.git("checkout", "-b", "feature")
        with self.assertRaisesRegex(ValueError, "Publish from main"):
            self.publish()
        self.assertFalse(any(cmd[0] == "gh" for cmd in self.calls))

    def test_local_or_remote_existing_tag_is_rejected(self):
        self.git("tag", "v0.2.0")
        with self.assertRaisesRegex(ValueError, "already exists"):
            self.publish()
        self.git("push", "origin", "v0.2.0")
        self.git("tag", "-d", "v0.2.0")
        with self.assertRaisesRegex(ValueError, "already exists"):
            self.publish()
        self.assertEqual(release.current_version(), "0.1.0")

    def test_changing_checkout_during_ci_stops_tagging(self):
        self.during_ci = lambda: (self.root / "README.md").write_text("concurrent work")
        with self.assertRaisesRegex(ValueError, "checkout changed"):
            self.publish()
        self.assertEqual(self.git("tag", "--list"), "")

    def test_remote_advancing_during_ci_stops_tagging(self):
        def advance_remote():
            parent = self.git("rev-parse", "HEAD")
            commit = self.git("commit-tree", "HEAD^{tree}", "-p", parent, "-m", "Concurrent commit")
            self.git("push", "origin", f"{commit}:refs/heads/main")
        self.during_ci = advance_remote
        with self.assertRaisesRegex(ValueError, "origin/main changed"):
            self.publish()
        self.assertEqual(self.git("tag", "--list"), "")

    def test_behind_main_is_rejected_before_editing(self):
        old_head = self.git("rev-parse", "HEAD")
        commit = self.git("commit-tree", "HEAD^{tree}", "-p", old_head, "-m", "New main commit")
        self.git("push", "origin", f"{commit}:refs/heads/main")
        with self.assertRaises(subprocess.CalledProcessError):
            self.publish()
        self.assertEqual(release.current_version(), "0.1.0")
        self.assertEqual(self.git("rev-parse", "HEAD"), old_head)

    def test_workflow_start_timeout_does_not_tag(self):
        real_fake_run = self.fake_run

        def no_run(*args, **kwargs):
            if args[:3] == ("gh", "run", "list"):
                return "[]"
            return real_fake_run(*args, **kwargs)

        with patch.object(release, "run", side_effect=no_run), patch.object(release.time, "monotonic", side_effect=[0, 181]):
            with self.assertRaisesRegex(ValueError, "No ci.yml run appeared"):
                self.publish()
        self.assertEqual(self.git("tag", "--list"), "")

    def test_invalid_versions_and_empty_notes_are_rejected(self):
        for value in ("v0.2.0", "0.2", "0.2.0-rc.1", "00.2.0", "0.0.9", "0.1.0"):
            with self.subTest(version=value), self.assertRaises(ValueError):
                release.prepare(value)
        (self.root / "CHANGELOG.md").write_text("# Changelog\n\n## Unreleased\n\n## 0.1.0\n\nOld notes\n")
        with self.assertRaisesRegex(ValueError, "Add release notes"):
            release.prepare("0.2.0")

    def test_release_text_is_the_versions_section_of_the_changelog(self):
        (self.root / "CHANGELOG.md").write_text(
            "# Changelog\n\n## Unreleased\n\n- Not released yet.\n\n"
            "## 0.2.0 — 2026-12-26\n\n"
            "- **A feature.** This entry is wrapped\n  over three lines, and the last one starts with\n  `code`.\n"
            "- A [link to a\n  page](docs/00-cli.md#exit-codes) and [one elsewhere](https://example.org/).\n\n"
            "### Fixed\n\nA paragraph\nof two lines:\n\n```bash\nfirst command\n  second command\n```\n\n"
            "## 0.1.0 — 2026-11-25\n\n- First release.\n")
        self.assertEqual(
            release.release_text("0.2.0"),
            "- **A feature.** This entry is wrapped over three lines, and the last one starts with `code`.\n"
            "- A [link to a page](https://github.com/example/rdf2docs/blob/v0.2.0/docs/00-cli.md#exit-codes) and "
            "[one elsewhere](https://example.org/).\n\n"
            "### Fixed\n\nA paragraph of two lines:\n\n```bash\nfirst command\n  second command\n```\n\n"
            "**Full Changelog**: https://github.com/example/rdf2docs/compare/v0.1.0...v0.2.0")
        # The first release has no earlier one to compare with.
        self.assertEqual(release.release_text("0.1.0"), "- First release.")

    def test_release_text_needs_release_notes_for_the_version(self):
        for changelog, message in (
            ("# Changelog\n\n## Unreleased\n\n- A new feature.\n", "no section for 0.2.0"),
            ("# Changelog\n\n## 0.2.0 — 2026-12-26\n\n## 0.1.0\n\n- First release.\n", "no release notes for 0.2.0"),
        ):
            (self.root / "CHANGELOG.md").write_text(changelog)
            with self.subTest(message), self.assertRaisesRegex(ValueError, message):
                release.release_text("0.2.0")

    def test_notes_prints_the_text_of_a_published_release_and_changes_nothing(self):
        self.publish()
        self.calls.clear()
        with patch("sys.argv", ["release.py", "0.2.0", "--notes"]), contextlib.redirect_stdout(io.StringIO()) as output:
            self.assertEqual(release.main(), 0)
        self.assertEqual(output.getvalue(), "- A new feature.\n\n"
                         "**Full Changelog**: https://github.com/example/rdf2docs/compare/v0.1.0...v0.2.0\n")
        self.assertEqual(self.calls, [("git", "remote", "get-url", "origin")])
        self.assertEqual(self.git("status", "--porcelain"), "")

    def test_github_origin_urls(self):
        for url in ("git@github.com:linked-archi/rdf2docs.git", "https://github.com/linked-archi/rdf2docs",
                    "ssh://git@github.com/linked-archi/rdf2docs.git"):
            self.assertEqual(release.github_repo(url), "linked-archi/rdf2docs")
        with self.assertRaises(ValueError):
            release.github_repo("https://gitlab.com/linked-archi/rdf2docs.git")


if __name__ == "__main__":
    unittest.main()

"""Exercise the release of the viewport package using disposable Git repositories and a fake GitHub CLI."""

import contextlib
import io
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import release
import release_diagram_viewport as viewport


MANIFEST = """{
  "name": "@linked.archi/diagram-viewport",
  "version": "0.2.0",
  "description": "Pan and zoom controls for an SVG architecture diagram.",
  "files": ["diagram-viewport.js", "index.d.ts", "LICENSE", "NOTICE"]
}
"""
CHANGELOG = """# Changelog

## Unreleased

- **`@linked.archi/diagram-viewport` 0.3.0**: a new function.

## 0.5.0 — 2027-01-01

- **`@linked.archi/diagram-viewport` 0.2.0**: `showDrawing` takes a second argument.
"""


class ReleaseDiagramViewportTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "checkout"
        self.remote = Path(self.temp.name) / "origin.git"
        (self.root / "packages/diagram-viewport").mkdir(parents=True)
        (self.root / viewport.MANIFEST).write_text(MANIFEST)
        (self.root / "CHANGELOG.md").write_text(CHANGELOG)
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
        self.conclusions = {"ci.yml": "success", "diagram-viewport.yml": "success"}
        self.during_checks = None
        # What GitHub answers for the environment npm: its JSON, or None for a repository that has no such environment.
        self.environment = {"name": "npm", "protection_rules": [
            {"type": "required_reviewers", "prevent_self_review": False,
             "reviewers": [{"type": "User", "reviewer": {"login": "maintainer"}}]},
            {"type": "branch_policy"},
        ]}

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
        if args[1:] == ("api", "repos/example/rdf2docs/environments/npm"):
            if isinstance(self.environment, Exception):
                raise self.environment
            if self.environment is None:
                raise subprocess.CalledProcessError(1, args, output='{"message":"Not Found","status":"404"}',
                                                    stderr="gh: Not Found (HTTP 404)")
            return json.dumps(self.environment)
        if args[1:3] == ("run", "list"):
            if self.during_checks:
                self.during_checks()
            self.assertEqual(args[args.index("--branch") + 1], "main")
            self.assertEqual(args[args.index("--event") + 1], "push")
            return json.dumps([{
                "databaseId": 123, "headSha": args[args.index("--commit") + 1], "status": "completed",
                "conclusion": self.conclusions[args[args.index("--workflow") + 1]],
                "url": "https://example.invalid/run/123",
            }])
        self.fail(f"Unexpected GitHub command: {args}")

    def publish(self, version="0.2.0"):
        with contextlib.redirect_stdout(io.StringIO()) as output:
            viewport.publish(version)
        return output.getvalue()

    def workflows_waited_for(self):
        return [cmd[cmd.index("--workflow") + 1] for cmd in self.calls if cmd[:3] == ("gh", "run", "list")]

    def test_preview_changes_nothing_and_contacts_no_remote(self):
        for version, expected in (("0.2.0", "has 0.2.0 already"), ("0.3.0", '+  "version": "0.3.0",')):
            with self.subTest(version=version):
                with patch("sys.argv", ["release_diagram_viewport.py", version]), \
                        contextlib.redirect_stdout(io.StringIO()) as output:
                    self.assertEqual(viewport.main(), 0)
                self.assertIn(expected, output.getvalue())
                self.assertIn(f"diagram-viewport-v{version}", output.getvalue())
        self.assertEqual(self.git("status", "--porcelain"), "")
        self.assertEqual(self.git("tag", "--list"), "")
        self.assertFalse(any(cmd[0] == "gh" or "push" in cmd or "fetch" in cmd or "ls-remote" in cmd
                             for cmd in self.calls))

    def test_version_that_package_json_has_is_tagged_without_a_commit(self):
        head = self.git("rev-parse", "HEAD")
        self.during_checks = lambda: self.assertEqual(self.git("ls-remote", "--tags", "origin"), "")
        output = self.publish()
        self.assertEqual(self.git("rev-parse", "HEAD"), head)
        self.assertEqual(self.workflows_waited_for(), ["ci.yml", "diagram-viewport.yml"])
        self.assertEqual(self.git("rev-parse", "diagram-viewport-v0.2.0^{commit}"), head)
        self.assertEqual(self.git("cat-file", "-t", "diagram-viewport-v0.2.0"), "tag")
        self.assertEqual(self.git("tag", "--list", "--format=%(contents:subject)"),
                         "@linked.archi/diagram-viewport 0.2.0")
        self.assertIn(f"{head}\trefs/tags/diagram-viewport-v0.2.0^{{}}", self.git("ls-remote", "--tags", "origin"))
        self.assertIn("https://github.com/example/rdf2docs/actions/workflows/diagram-viewport.yml", output)

    def test_new_version_is_committed_pushed_and_tagged(self):
        self.publish("0.3.0")
        self.assertEqual((self.root / viewport.MANIFEST).read_text(), MANIFEST.replace("0.2.0", "0.3.0"))
        self.assertEqual(self.git("status", "--porcelain"), "")
        self.assertEqual(self.git("log", "-1", "--format=%s"), "Release diagram-viewport 0.3.0")
        self.assertEqual(self.git("show", "--name-only", "--format=", "HEAD"), viewport.MANIFEST)
        head = self.git("rev-parse", "HEAD")
        self.assertEqual(self.git("ls-remote", "origin", "refs/heads/main").split()[0], head)
        self.assertEqual(self.git("rev-parse", "diagram-viewport-v0.3.0^{commit}"), head)
        self.assertIn("refs/tags/diagram-viewport-v0.3.0", self.git("ls-remote", "--tags", "origin"))

    def test_pre_release_is_tagged_with_its_label_and_needs_the_entry_of_its_final_version(self):
        self.publish("0.3.0-rc.1")
        self.assertEqual(json.loads((self.root / viewport.MANIFEST).read_text())["version"], "0.3.0-rc.1")
        self.assertIn("refs/tags/diagram-viewport-v0.3.0-rc.1", self.git("ls-remote", "--tags", "origin"))
        self.publish("0.3.0")
        self.assertIn("refs/tags/diagram-viewport-v0.3.0\n", self.git("ls-remote", "--tags", "origin") + "\n")
        with self.assertRaisesRegex(ValueError, "no entry for `@linked.archi/diagram-viewport` 0.4.0"):
            self.publish("0.4.0-rc.1")

    def test_failed_check_does_not_tag_and_the_command_can_be_run_again(self):
        self.conclusions["diagram-viewport.yml"] = "failure"
        with self.assertRaisesRegex(ValueError, "diagram-viewport.yml did not succeed"):
            self.publish("0.3.0")
        committed = self.git("rev-parse", "HEAD")
        self.assertEqual(self.git("tag", "--list"), "")
        self.assertEqual(self.git("ls-remote", "--tags", "origin"), "")
        self.conclusions["diagram-viewport.yml"] = "success"
        self.publish("0.3.0")
        self.assertEqual(self.git("rev-parse", "HEAD"), committed)
        self.assertEqual(self.git("rev-parse", "diagram-viewport-v0.3.0^{commit}"), committed)
        # A tag that is on GitHub already is left as it is.
        tags = self.git("ls-remote", "--tags", "origin")
        self.publish("0.3.0")
        self.assertEqual(self.git("ls-remote", "--tags", "origin"), tags)
        self.assertEqual(self.git("rev-parse", "HEAD"), committed)

    def test_failed_ci_does_not_tag(self):
        self.conclusions["ci.yml"] = "failure"
        with self.assertRaisesRegex(ValueError, "ci.yml did not succeed"):
            self.publish()
        self.assertEqual(self.workflows_waited_for(), ["ci.yml"])
        self.assertEqual(self.git("tag", "--list"), "")

    def test_tag_made_before_the_command_stopped_is_pushed(self):
        self.git("tag", "-a", "diagram-viewport-v0.2.0", "-m", "@linked.archi/diagram-viewport 0.2.0")
        self.publish()
        self.assertIn("refs/tags/diagram-viewport-v0.2.0", self.git("ls-remote", "--tags", "origin"))

    def test_tag_on_another_commit_or_of_a_later_version_is_refused(self):
        first = self.git("rev-parse", "HEAD")
        self.git("commit", "--allow-empty", "-m", "Another change")
        self.git("push", "origin", "main")
        self.git("tag", "diagram-viewport-v0.2.0", first)
        with self.assertRaisesRegex(ValueError, "already exists on another commit"):
            self.publish()
        self.git("tag", "-d", "diagram-viewport-v0.2.0")
        self.git("push", "origin", f"{first}:refs/tags/diagram-viewport-v0.2.0")
        with self.assertRaisesRegex(ValueError, "already exists on another commit"):
            self.publish()
        # The version needs a commit, so its tag cannot be on that commit yet.
        self.git("tag", "diagram-viewport-v0.3.0")
        with self.assertRaisesRegex(ValueError, "already exists on another commit"):
            self.publish("0.3.0")
        self.git("tag", "-d", "diagram-viewport-v0.3.0")
        self.git("push", "origin", f"{first}:refs/tags/diagram-viewport-v0.9.0")
        with self.assertRaisesRegex(ValueError, "later version already exists: diagram-viewport-v0.9.0"):
            self.publish("0.3.0")
        self.assertEqual(json.loads((self.root / viewport.MANIFEST).read_text())["version"], "0.2.0")
        self.assertFalse(any("push" in cmd for cmd in self.calls))

    def test_tags_of_rdf2docs_and_tags_of_the_package_do_not_count_for_each_other(self):
        self.git("tag", "v9.9.9")
        self.git("push", "origin", "v9.9.9")
        self.publish()
        self.assertIn("refs/tags/diagram-viewport-v0.2.0", self.git("ls-remote", "--tags", "origin"))
        self.git("tag", "diagram-viewport-v99.0.0")
        self.git("push", "origin", "diagram-viewport-v99.0.0")
        release.check_tags("10.0.0", release.remote_tags())
        self.assertEqual(list(release.local_tags()), ["v9.9.9"])

    def test_dirty_checkout_and_other_branch_are_refused_before_any_network_call(self):
        (self.root / "untracked").write_text("dirty")
        with self.assertRaisesRegex(ValueError, "Commit or stash"):
            self.publish()
        (self.root / "untracked").unlink()
        self.git("switch", "-c", "feature")
        with self.assertRaisesRegex(ValueError, "Release from main"):
            self.publish()
        self.assertFalse(any(cmd[0] == "gh" or "fetch" in cmd or "push" in cmd for cmd in self.calls))

    def test_environment_without_a_required_reviewer_is_refused_before_any_change(self):
        head = self.git("rev-parse", "HEAD")
        cases = (
            (None, "example/rdf2docs has no environment npm"),
            ({"name": "npm", "protection_rules": []}, "environment npm of example/rdf2docs has no required reviewer"),
            ({"name": "npm", "protection_rules": [{"type": "branch_policy"}, {"type": "wait_timer", "wait_timer": 5}]},
             "has no required reviewer"),
            ({"name": "npm", "protection_rules": [{"type": "required_reviewers", "reviewers": []}]},
             "has no required reviewer"),
        )
        for environment, message in cases:
            with self.subTest(environment=environment):
                self.environment = environment
                with self.assertRaisesRegex(ValueError, message) as stopped:
                    self.publish("0.3.0")
                self.assertIn("https://github.com/example/rdf2docs/settings/environments", str(stopped.exception))
        self.assertEqual(self.git("rev-parse", "HEAD"), head)
        self.assertEqual(self.git("status", "--porcelain"), "")
        self.assertEqual(self.git("tag", "--list"), "")
        self.assertFalse(any("push" in cmd or "fetch" in cmd or "commit" in cmd for cmd in self.calls))

    def test_environment_that_cannot_be_read_stops_the_release_with_the_error_of_the_github_cli(self):
        self.environment = subprocess.CalledProcessError(1, ("gh", "api"), output="",
                                                         stderr="gh: Server Error (HTTP 502)")
        with patch("sys.argv", ["release_diagram_viewport.py", "0.2.0", "--publish"]), \
                contextlib.redirect_stderr(io.StringIO()) as errors:
            self.assertEqual(viewport.main(), 1)
        self.assertIn("gh: Server Error (HTTP 502)", errors.getvalue())
        self.assertNotIn("has no environment", errors.getvalue())
        self.assertEqual(self.git("tag", "--list"), "")
        self.assertFalse(any("push" in cmd for cmd in self.calls))

    def test_checkout_behind_origin_is_refused_before_any_change(self):
        old_head = self.git("rev-parse", "HEAD")
        commit = self.git("commit-tree", "HEAD^{tree}", "-p", old_head, "-m", "New main commit")
        self.git("push", "origin", f"{commit}:refs/heads/main")
        with self.assertRaises(subprocess.CalledProcessError):
            self.publish("0.3.0")
        self.assertEqual(self.git("rev-parse", "HEAD"), old_head)
        self.assertEqual(self.git("status", "--porcelain"), "")
        self.assertEqual(self.git("tag", "--list"), "")

    def test_origin_moving_while_the_checks_run_stops_the_tag(self):
        def advance():
            self.during_checks = None
            head = self.git("rev-parse", "HEAD")
            commit = self.git("commit-tree", "HEAD^{tree}", "-p", head, "-m", "Concurrent main commit")
            self.git("push", "origin", f"{commit}:refs/heads/main")

        self.during_checks = advance
        with self.assertRaisesRegex(ValueError, "origin/main changed"):
            self.publish()
        self.assertEqual(self.git("tag", "--list"), "")
        self.assertEqual(self.git("ls-remote", "--tags", "origin"), "")

    def test_checkout_changing_while_the_checks_run_stops_the_tag(self):
        self.during_checks = lambda: (self.root / "late-change").write_text("dirty")
        with self.assertRaisesRegex(ValueError, "checkout changed"):
            self.publish()
        self.assertEqual(self.git("tag", "--list"), "")

    def test_versions_that_are_refused(self):
        for value in ("v0.2.0", "0.2", "00.2.0", "0.2.0-", "0.2.0+build", "0.2.0 "):
            with self.subTest(version=value), self.assertRaisesRegex(ValueError, "Use a version"):
                viewport.plan(value)
        with self.assertRaisesRegex(ValueError, "has the later version 0.2.0"):
            viewport.plan("0.1.9")
        with self.assertRaisesRegex(ValueError, "no entry for `@linked.archi/diagram-viewport` 0.2.1"):
            viewport.plan("0.2.1")
        # 0.3 is not 0.30, and 0.3.0 is not 0.3.0.1.
        (self.root / "CHANGELOG.md").write_text("`@linked.archi/diagram-viewport` 0.3.00 and 0.3.0.1\n")
        with self.assertRaisesRegex(ValueError, "no entry"):
            viewport.plan("0.3.0")

    def test_failure_is_reported_and_the_command_ends_with_1(self):
        with patch("sys.argv", ["release_diagram_viewport.py", "0.1.9"]), \
                contextlib.redirect_stderr(io.StringIO()) as errors:
            self.assertEqual(viewport.main(), 1)
        self.assertIn("Release stopped: packages/diagram-viewport/package.json has the later version 0.2.0.",
                      errors.getvalue())

    def test_workflow_runs_on_the_tags_that_the_command_makes(self):
        repository = Path(__file__).resolve().parents[1]
        workflow = (repository / ".github/workflows" / viewport.WORKFLOW).read_text()
        self.assertIn(f"tags: ['{viewport.TAG_PREFIX}*']", workflow)
        self.assertIn(f"^{viewport.TAG_PREFIX}[0-9]+", workflow)
        self.assertIn(f"environment:\n      name: {viewport.ENVIRONMENT}\n", workflow)
        manifest = json.loads((repository / viewport.MANIFEST).read_text())
        self.assertEqual(manifest["name"], viewport.PACKAGE)
        viewport.numbers(manifest["version"])


if __name__ == "__main__":
    unittest.main()

"""Execute the shipped CI shell boundaries with synthetic paths and dependency results."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import textwrap
import unittest

WORKFLOW = Path(__file__).resolve().parents[2] / ".github/workflows/ci.yml"
BASH = str(Path("C:/Program Files/Git/bin/bash.exe")) if os.name == "nt" else shutil.which("bash")


def block(name):
    text = WORKFLOW.read_text(encoding="utf-8")
    return textwrap.dedent(text.split("# " + name + ": begin\n", 1)[1].split("          # " + name + ": end", 1)[0])


@unittest.skipUnless(BASH and Path(BASH).is_file(), "Bash is required to exercise the shipped CI boundary")
class CiScopeTest(unittest.TestCase):
    def execute(self, script, **values):
        env = dict(os.environ, **values)
        flags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
        return subprocess.run([BASH, "-c", script], env=env, capture_output=True, timeout=15, creationflags=flags)

    def classify(self, paths, fail="false", base="a" * 40):
        # Git is the dependency fault injection. The actual workflow's Bash classifier runs unchanged.
        stub = 'git() { if [ "$TEST_FAIL" = true ]; then return 2; fi; printf "%s" "$TEST_PATHS"; }\n'
        with tempfile.TemporaryDirectory(prefix="milestone-ci-scope-") as folder:
            output = Path(folder) / "output"
            result = self.execute(stub + block("ci-scope"), BASE_SHA=base, GITHUB_OUTPUT=output.as_posix(), TEST_PATHS="\n".join(paths), TEST_FAIL=fail)
            return result, output.read_text() if output.exists() else ""

    def test_release_records_only_skip_android(self):
        result, value = self.classify(["docs/DEVLOG.md", "docs/todos.md", "docs/releases/v0/v0.6/development/history/phase.md", "docs/archives/v0/v0.5/plans/fixes.md"])
        self.assertEqual(0, result.returncode)
        self.assertEqual("run_android=false\n", value)

    def test_source_handbook_and_workflow_changes_require_android(self):
        for path in ["app/src/main/assets/chase-offers-read.js", "scripts/validate.py", "docs/handbooks/overview.md", ".github/workflows/ci.yml"]:
            with self.subTest(path=path):
                result, value = self.classify(["docs/todos.md", path])
                self.assertEqual(0, result.returncode)
                self.assertEqual("run_android=true\n", value)

    def test_unknown_quoted_empty_and_non_markdown_paths_fail_closed(self):
        for paths in [[], ["README.md"], ['"docs/todos.md\\napp/source.kt"'], ["docs/releases/v0/v0.6/plans/payload.py"]]:
            with self.subTest(paths=paths):
                result, value = self.classify(paths)
                self.assertEqual(0, result.returncode)
                self.assertEqual("run_android=true\n", value)

    def test_failed_diff_or_invalid_revision_cannot_emit_skip(self):
        for kwargs in [{"fail": "true"}, {"base": "--no-index"}, {"base": ""}]:
            result, value = self.classify(["docs/todos.md"], **kwargs)
            self.assertNotEqual(0, result.returncode)
            self.assertEqual("", value)

    def test_sha256_revision_is_accepted(self):
        result, value = self.classify(["docs/todos.md"], base="a" * 64)
        self.assertEqual(0, result.returncode)
        self.assertEqual("run_android=false\n", value)

    def test_required_result_accepts_only_selected_success(self):
        for selected, result in [("true", "success"), ("false", "skipped")]:
            r = self.execute(block("ci-result"), BASE="develop", SCOPE_RESULT="success", RUN_ANDROID=selected, RESULT=result)
            self.assertEqual(0, r.returncode, r.stderr)

    def test_required_result_rejects_failed_unknown_and_missing_dependencies(self):
        for selected, result, scope in [("true", "skipped", "success"), ("false", "success", "success"), ("false", "skipped", "failure"), ("true", "failure", "success"), ("", "skipped", "success"), ("unexpected", "success", "success"), ("true", "success", "cancelled")]:
            with self.subTest(selected=selected, result=result, scope=scope):
                r = self.execute(block("ci-result"), BASE="main", SCOPE_RESULT=scope, RUN_ANDROID=selected, RESULT=result)
                self.assertNotEqual(0, r.returncode)

    def test_required_job_always_runs_and_missing_scope_selects_full_gate(self):
        workflow = WORKFLOW.read_text(encoding="utf-8")
        aggregate = workflow.split("  ci:\n", 1)[1]
        self.assertIn("if: ${{ always() }}", aggregate)
        self.assertIn("needs: [scope, android]", aggregate)
        self.assertIn("!cancelled()", workflow)
        self.assertIn("needs.scope.outputs.run_android != 'false'", workflow)
        self.assertNotIn("pull_request_target:", workflow)
        self.assertIn("cache-provider: basic", workflow)
        self.assertIn("cache-read-only: ${{ github.event.pull_request.head.repo.full_name != github.repository }}", workflow)


if __name__ == "__main__":
    unittest.main()

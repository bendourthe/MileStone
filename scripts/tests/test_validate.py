"""Contract checks use temporary outputs and never run Gradle or a device suite."""
from contextlib import redirect_stdout
import io
import hashlib
import json
from pathlib import Path
from types import SimpleNamespace
import tempfile
import unittest
from unittest.mock import patch
import sys
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import validate


class ProfilesTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="milestone-validation-test-")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        self.reports = self.root / "evidence"
        self.args = SimpleNamespace(profile="fast", base_ref="origin/develop", gitleaks_executable=None)

    def run_context(self):
        for name in ("metadata", "sarif", "junit", "coverage"):
            (self.reports / name).mkdir(parents=True, exist_ok=True)
        return validate.Run(self.root, self.reports, self.args)

    def main(self, profile, *extra):
        output = io.StringIO()
        with redirect_stdout(output):
            code = validate.main(["--profile", profile, "--reports-dir", str(self.reports), "--json", *extra], root=self.root)
        return code, json.loads(output.getvalue())

    def test_every_profile_lists_without_running_or_writing(self):
        with patch.object(validate.Run, "raw", side_effect=AssertionError("listing must not execute")):
            for name in validate.PROFILES:
                code, listing = self.main(name, "--list")
                self.assertEqual(0, code)
                self.assertEqual(name, listing["profile"])
        self.assertFalse(self.reports.exists())

    def test_local_full_serializes_capture_and_ci_excludes_it(self):
        local = validate.groups("full", "windows")
        android = next(group for group in local if group.name == "android")
        tasks = android.steps[0].argv
        self.assertIn("-Pkotlin.compiler.execution.strategy=in-process", tasks)
        self.assertNotIn("assembleCapture", tasks)
        self.assertIn("assembleCapture", android.steps[1].argv)
        all_tasks = tuple(part for step in android.steps for part in step.argv)
        for task in ("testDebugUnitTest", "lintDebug", "assembleDebug", "assembleCapture", "compileDebugAndroidTestKotlin", "createDebugUnitTestCoverageReport"):
            self.assertEqual(1, all_tasks.count(task))
        self.assertNotIn("connectedDebugAndroidTest", tasks)
        remote = next(group for group in validate.groups("full", "ci-linux") if group.name == "android")
        self.assertNotIn("assembleCapture", remote.steps[0].argv)
        self.assertNotIn("-Pkotlin.compiler.execution.strategy=in-process", remote.steps[0].argv)
        self.assertTrue(any("ADR-0001" in note for note in validate.limitations("full", "ci-linux")))

    def test_fast_has_no_suite_or_install_and_release_does_not_revalidate(self):
        fast = " ".join(part for group in validate.groups("fast", "linux") for step in group.steps for part in step.argv)
        self.assertNotIn("testDebugUnitTest", fast)
        self.assertNotIn("unittest", fast)
        self.assertNotIn("install", fast)
        release = " ".join(part for group in validate.groups("release", "linux") for step in group.steps for part in step.argv)
        self.assertIn("@source-package", release)
        self.assertNotIn("assembleRelease", release)
        self.assertNotIn("testDebugUnitTest", release)
        self.assertNotIn("lintDebug", release)
        self.assertNotIn("publish", release)

    def test_failure_stops_its_group_but_later_groups_run_and_reports_survive(self):
        calls = []

        def command(run, argv, *args, **kwargs):
            calls.append(argv)
            if "py_compile" in argv:
                raise RuntimeError("Synthetic syntax failure")
            return b"ok"

        with patch.object(validate, "fingerprint", return_value="scope"), patch.dict(validate.ACTIONS, {"@private": lambda run: None}), patch.object(validate.Run, "command", command):
            code, summary = self.main("fast")
        self.assertEqual(1, code)
        self.assertEqual("FAIL", summary["status"])
        self.assertFalse(any("node" in argv for argv in calls))
        self.assertTrue(any("scripts/build_handbooks.py" in argv for argv in calls))
        self.assertTrue((self.reports / "summary.md").is_file())
        self.assertTrue((self.reports / "metadata/environment.json").is_file())

    def test_private_boundary_blocks_all_later_commands(self):
        def fail(run):
            raise RuntimeError("Private inputs are tracked")

        with patch.object(validate, "fingerprint", return_value="scope"), patch.dict(validate.ACTIONS, {"@private": fail}), patch.object(validate.Run, "command") as command:
            code, summary = self.main("fast")
        self.assertEqual(1, code)
        command.assert_not_called()
        self.assertEqual(["FAIL", "BLOCKED", "BLOCKED"], [g["status"] for g in summary["profiles"][0]["groups"]])

    def test_report_aggregates_only_and_rejects_a_stale_receipt(self):
        directory = self.reports / "results"
        directory.mkdir(parents=True)
        receipt = {"profile": "fast", "status": "PASS", "source_sha256": "old", "groups": []}
        (directory / "fast.json").write_text(json.dumps(receipt))
        with patch.object(validate, "fingerprint", return_value="current"), patch.object(validate.Run, "command") as command:
            code, summary = self.main("report")
        command.assert_not_called()
        self.assertEqual(1, code)
        self.assertTrue(any("stale" in note for note in summary["limitations"]))

    def test_report_without_any_receipt_cannot_claim_success(self):
        with patch.object(validate, "fingerprint", return_value="scope"):
            code, summary = self.main("report")
        self.assertEqual(1, code)
        self.assertEqual("FAIL", summary["status"])

    def test_emulator_guard_rejects_a_physical_or_unverified_target(self):
        run = self.run_context()
        with patch.object(run, "command", return_value=b"0") as command:
            with self.assertRaisesRegex(RuntimeError, "not a verified Android emulator"):
                validate.emulator_boundary(run)
        self.assertEqual(("adb", "-s", "emulator-5554", "shell", "getprop", "ro.kernel.qemu"), command.call_args.args[0])
        self.args.profile = "platform"
        platform_run = self.run_context()
        self.assertEqual("emulator-5554", platform_run.env["ANDROID_SERIAL"])

    def test_redaction_covers_environment_secrets_and_user_paths(self):
        secret = "unit-" + "credential"
        message = f"{secret} C:/Users/Somebody/secret.txt /home/somebody/a.txt"
        result = validate.redact(message, self.root, {"SERVICE_TOKEN": secret})
        self.assertNotIn(secret, result)
        self.assertNotIn("Somebody", result)
        self.assertNotIn("somebody", result)

    def test_shared_windows_spawn_hides_consoles_and_preserves_compatible_flags(self):
        with patch.object(validate.os, "name", "nt"), patch.object(validate.subprocess, "CREATE_NO_WINDOW", 0x08000000, create=True), patch.object(validate.subprocess, "Popen") as popen:
            validate.spawn(["tool"], creationflags=0x200)
            self.assertEqual(0x08000200, popen.call_args.kwargs["creationflags"])
            with self.assertRaises(ValueError):
                validate.spawn(["tool"], creationflags=0x10)

    def test_real_owned_child_timeout_returns_failure_without_delay_workaround(self):
        run = self.run_context()
        code, output = run.raw([sys.executable, "-c", "import time; time.sleep(30)"], timeout=0.05)
        self.assertEqual(124, code)
        self.assertIn(b"timed out", output)

    def test_security_missing_tools_is_failure_not_a_fake_scan(self):
        run = self.run_context()
        with patch.object(validate.shutil, "which", return_value=None):
            with self.assertRaisesRegex(RuntimeError, "Security not covered"):
                validate.security(run)
        self.assertFalse((self.reports / "metadata/security.json").exists())

    def test_docker_scan_mounts_only_config_and_sarif_and_detects_its_control(self):
        run = self.run_context()
        source, token = self.public_digest_fixture()
        payload = b'Synthetic public source\n"' + token
        calls = []

        def command(argv, timeout=60, data=None, allowed=(0,)):
            calls.append((argv, data, allowed))
            if allowed == (1,):
                return b"leaks found: 1"
            if "--report-format" in argv:
                (self.reports / "sarif/gitleaks.sarif").write_text('{"runs": [{"results": []}]}')
            return b"cached image"

        with patch.object(validate.shutil, "which", side_effect=lambda name: "docker" if name == "docker" else None), patch.object(run, "command", command), patch.object(run, "git", return_value=source), patch.object(validate, "candidate_input", return_value=payload):
            validate.security(run)
        scan = next(argv for argv, _, _ in calls if "--report-format" in argv)
        mounts = [scan[i + 1] for i, value in enumerate(scan) if value == "--mount"]
        self.assertEqual([f"type=bind,source={self.root / '.gitleaks.toml'},target=/config/gitleaks.toml,readonly", f"type=bind,source={self.reports / 'sarif'},target=/report"], mounts)
        self.assertIn("--pull=never", scan)
        self.assertIn("--network=none", scan)
        self.assertNotIn("/repo", scan)
        scanned = next(data for argv, data, _ in calls if "--report-format" in argv)
        self.assertEqual(b'Synthetic public source\n"CredentialVault.kt": ""', scanned)
        receipt = json.loads((self.reports / "metadata/security.json").read_text())
        self.assertTrue(receipt["positive_control_detected"])
        self.assertEqual(hashlib.sha256(payload).hexdigest(), receipt["input_sha256"])
        self.assertEqual(len(payload), receipt["input_bytes"])
        self.assertEqual(hashlib.sha256(scanned).hexdigest(), receipt["scanned_input_sha256"])
        self.assertEqual(len(scanned), receipt["scanned_bytes"])
        self.assertEqual(1, receipt["public_metadata_exemptions"])

    def test_undetected_positive_control_stops_the_security_group(self):
        run = self.run_context()
        with patch.object(validate.shutil, "which", side_effect=lambda name: "docker" if name == "docker" else None), patch.object(run, "command", return_value=b"") as command:
            with self.assertRaisesRegex(RuntimeError, "positive control"):
                validate.security(run)
        self.assertFalse(any("--report-format" in call.args[0] for call in command.call_args_list))

    def test_public_input_fingerprint_ignores_release_receipts_but_not_code(self):
        run = self.run_context()
        source = self.root / "app/src/main/Source.kt"
        source.parent.mkdir(parents=True)
        source.write_text("Synthetic source one")
        evidence = self.root / "docs/archives/v0/v0.4/development/verification.json"
        evidence.parent.mkdir(parents=True)
        evidence.write_text("Initial receipt")
        listing = b"app/src/main/Source.kt\0docs/releases/v0/v0.4/development/verification.json\0"
        with patch.object(run, "git", return_value=listing):
            before = validate.fingerprint(run)
            evidence.write_text("Final receipt")
            self.assertEqual(before, validate.fingerprint(run))
            source.write_text("Synthetic source two")
            self.assertNotEqual(before, validate.fingerprint(run))

    def test_failed_task_does_not_reuse_old_test_xml_but_success_names_cache_scope(self):
        run = self.run_context()
        self.args.profile = "full"
        result = self.root / "app/build/test-results/testDebugUnitTest/TEST-sample.xml"
        result.parent.mkdir(parents=True)
        result.write_text('<testsuite tests="3" failures="0" errors="0" skipped="0"/>')
        import os
        os.utime(result, (run.started - 100, run.started - 100))
        partial = validate.collect_reports(run, succeeded=False)
        self.assertEqual(0, partial["tests"])
        reused = validate.collect_reports(run, succeeded=True)
        self.assertEqual(3, reused["tests"])
        self.assertIn("Gradle-validated up-to-date", reused["evidence_origin"])

    def test_source_input_never_reads_private_untracked_files_or_report_outputs(self):
        run = self.run_context()
        public = self.root / "public.txt"
        public.write_text("Synthetic public source")
        private = self.root / "app/src/test/resources/fixtures-private/private.txt"
        private.parent.mkdir(parents=True)
        private.write_text("Synthetic data that must not be opened")
        sensitive = [self.root / name for name in (".env.local", ".ENV", "snapshot.db-wal", "snapshot.db-shm", "private.key")]
        for path in sensitive:
            path.write_text("Synthetic secret-shaped input that must not be opened")
        (self.reports / "summary.json").write_text("Generated report excluded from source")

        def git(*args):
            return b"public.txt\0app/src/test/resources/fixtures-private/private.txt\0evidence/summary.json\0.env.local\0.ENV\0snapshot.db-wal\0snapshot.db-shm\0private.key\0" if args[0] == "ls-files" else b""

        original = Path.read_bytes

        def read(path):
            self.assertNotEqual(private, path)
            self.assertNotIn(path, sensitive)
            return original(path)

        with patch.object(run, "git", git), patch.object(Path, "read_bytes", read):
            content = validate.candidate_input(run)
        self.assertIn(b"Synthetic public source", content)
        self.assertNotIn(b"Generated report", content)

    def test_source_package_uses_clean_immutable_canonical_archive(self):
        run = self.run_context()
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            archive.writestr("app/build.gradle.kts", 'versionName = "0.4.0"')
            archive.writestr("README.md", "Synthetic public source")
        content = buffer.getvalue()
        calls = []

        def git(*args):
            calls.append(args)
            if args[0] == "status": return b""
            if args[0] == "rev-parse": return b"a" * 40
            if args[0] == "ls-tree": return b"app/build.gradle.kts\0README.md\0"
            if args[0] == "show": return b'versionName = "0.4.0"'
            if args[:6] == ("-c", "core.autocrlf=false", "-c", "core.eol=lf", "archive", "--format=zip"): return content
            raise AssertionError(args)

        with patch.object(run, "git", git):
            validate.source_package(run)
        metadata = json.loads((self.reports / "release/artifacts.json").read_text())
        self.assertEqual("a" * 40, metadata["commit"])
        self.assertTrue(metadata["canonical_archive_verified"])
        self.assertFalse(metadata["private_inputs_included"])
        self.assertEqual(2, sum(args[:6] == ("-c", "core.autocrlf=false", "-c", "core.eol=lf", "archive", "--format=zip") for args in calls))
        self.assertEqual(content, (self.reports / metadata["path"]).read_bytes())

    def test_real_source_package_preserves_committed_lf_with_autocrlf_enabled(self):
        import os
        self.run_context()
        repository = self.root / "repository"
        repository.mkdir()
        run = validate.Run(repository, self.reports, self.args)
        run.env.update(GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1",
                       GIT_AUTHOR_NAME="Synthetic Test", GIT_AUTHOR_EMAIL="test@example.invalid",
                       GIT_COMMITTER_NAME="Synthetic Test", GIT_COMMITTER_EMAIL="test@example.invalid")
        run.git("init", "--quiet")
        run.git("config", "core.autocrlf", "true")
        run.git("config", "commit.gpgsign", "false")
        build = repository / "app/build.gradle.kts"
        build.parent.mkdir()
        build.write_bytes(b'versionName = "0.4.0"\n')
        readme = repository / "README.md"
        readme.write_bytes(b"Synthetic public source\nSecond line\n")
        run.git("add", "app/build.gradle.kts", "README.md")
        run.git("commit", "--quiet", "-m", "Synthetic source archive regression")
        blob = run.git("show", "HEAD:README.md")
        self.assertNotIn(b"\r", blob)
        with zipfile.ZipFile(io.BytesIO(run.git("archive", "--format=zip", "HEAD"))) as archive:
            self.assertNotEqual(blob, archive.read("README.md"))
        validate.source_package(run)
        metadata = json.loads((self.reports / "release/artifacts.json").read_text())
        with zipfile.ZipFile(self.reports / metadata["path"]) as archive:
            self.assertEqual(blob, archive.read("README.md"))
            self.assertEqual(run.git("show", "HEAD:app/build.gradle.kts"), archive.read("app/build.gradle.kts"))
        self.assertEqual(b"true", run.git("config", "core.autocrlf").strip())

    def test_source_package_refuses_a_dirty_tree_before_reading_or_archiving(self):
        run = self.run_context()
        with patch.object(run, "git", return_value=b" M app/source.kt") as git:
            with self.assertRaisesRegex(RuntimeError, "clean committed candidate"):
                validate.source_package(run)
        self.assertEqual(1, git.call_count)

    def test_tracked_private_paths_are_rejected_by_shared_policy_without_reading_contents(self):
        run = self.run_context()
        for name in ("keys/private.key", "keys/client.p12", "id_rsa", "snapshot.db-wal", "snapshot.sqlite-shm", "nested/.ENV.production"):
            with self.subTest(name=name), patch.object(run, "git", return_value=name.encode() + b"\0") as git, patch.object(Path, "read_bytes", side_effect=AssertionError("Private contents must not be read")):
                with self.assertRaisesRegex(RuntimeError, "contents were not read"):
                    validate.private_boundary(run)
                self.assertEqual(("ls-files", "--cached", "-z"), git.call_args.args)
        with patch.object(run, "git", return_value=b".env.example\0README.md\0"):
            validate.private_boundary(run)

    def test_source_package_preflights_committed_names_before_show_or_archive(self):
        run = self.run_context()
        calls = []

        def git(*args):
            calls.append(args)
            if args[0] == "status": return b""
            if args[0] == "rev-parse": return b"a" * 40
            if args[0] == "ls-tree": return b"README.md\0keys/private.key\0"
            raise AssertionError("Private committed contents were requested")

        with patch.object(run, "git", git), patch.object(Path, "read_bytes", side_effect=AssertionError("No private byte reads")):
            with self.assertRaisesRegex(RuntimeError, "contents were not read"):
                validate.source_package(run)
        self.assertEqual(["status", "rev-parse", "ls-tree"], [call[0] for call in calls])
        self.assertFalse((self.reports / "release").exists())

    def test_report_rechecks_security_payload_without_rerunning_scan_or_invalidating_android(self):
        run = self.run_context()
        evidence = self.root / "docs/archives/v0/v0.4/development/evidence.md"
        evidence.parent.mkdir(parents=True)
        evidence.write_text("Synthetic release evidence before scan")

        def git(_run, *args):
            return evidence.relative_to(self.root).as_posix().encode() + b"\0" if args[0] == "ls-files" else b""

        with patch.object(validate.Run, "git", git):
            original = hashlib.sha256(validate.candidate_input(run, history=True)).hexdigest()
        directory = self.reports / "results"
        directory.mkdir()
        receipt = {"profile": "full", "status": "PASS", "source_sha256": "unchanged-code", "groups": [{"name": "android", "status": "PASS", "seconds": 1}, {"name": "security", "status": "PASS", "seconds": 1}], "security": {"status": "PASS", "base_ref": "origin/develop", "input_sha256": original, "findings": 0}}
        retained = directory / "full.json"
        retained.write_text(json.dumps(receipt))
        with patch.object(validate, "fingerprint", return_value="unchanged-code"), patch.object(validate.Run, "git", git), patch.object(validate.Run, "command", side_effect=AssertionError("Report cannot run validators")):
            code, _ = self.main("report")
            self.assertEqual(0, code)
            evidence.write_text("Synthetic release evidence changed after scan")
            code, summary = self.main("report")
        self.assertEqual(1, code)
        current = summary["profiles"][0]
        self.assertEqual("STALE", current["security"]["status"])
        self.assertEqual(["PASS", "STALE"], [group["status"] for group in current["groups"]])
        self.assertEqual(receipt, json.loads(retained.read_text()))
        self.assertIn("Security evidence is stale", (self.reports / "summary.md").read_text())

    def test_blocked_full_clears_owned_exports_and_security_but_preserves_platform_evidence(self):
        self.run_context()
        owned = ["junit/full-000.xml", "coverage/report.xml", "lint-results-debug.xml", "sarif/gitleaks.sarif", "sarif/index.json", "metadata/security.json"]
        for name in owned:
            (self.reports / name).write_text("Old passing exported evidence")
        preserved = self.reports / "junit/platform-000.xml"
        preserved.write_text("Other profile evidence")
        directory = self.reports / "results"
        directory.mkdir()
        platform_receipt = directory / "platform-windows.json"
        platform_receipt.write_text('{"profile":"platform","status":"PASS"}')
        source = self.root / "app/build/test-results/testDebugUnitTest/TEST-old.xml"
        source.parent.mkdir(parents=True)
        source.write_text('<testsuite tests="3"/>')
        import os
        os.utime(source, (1, 1))
        with patch.object(validate, "fingerprint", return_value="scope"), patch.dict(validate.ACTIONS, {"@private": lambda run: (_ for _ in ()).throw(RuntimeError("Synthetic boundary failure"))}), patch.object(validate.Run, "raw", return_value=(0, b"Synthetic tool")), patch.object(validate.Run, "command", side_effect=AssertionError("Blocked full cannot start commands")):
            code, summary = self.main("full")
        self.assertEqual(1, code)
        self.assertEqual(0, summary["profiles"][0]["counts"]["tests"])
        for name in owned:
            if name == "sarif/index.json":
                self.assertEqual([], json.loads((self.reports / name).read_text()))
            else:
                self.assertFalse((self.reports / name).exists(), name)
        self.assertEqual("Other profile evidence", preserved.read_text())
        self.assertEqual('{"profile":"platform","status":"PASS"}', platform_receipt.read_text())

    def test_collection_replaces_exported_xml_on_repeated_failed_invocations(self):
        self.args.profile = "full"
        run = self.run_context()
        old = self.reports / "junit/full-000.xml"
        old.write_text('<testsuite tests="999"/>')
        self.assertEqual(0, validate.collect_reports(run, succeeded=False)["tests"])
        self.assertFalse(old.exists())

    def test_fatal_profile_error_replaces_its_retained_pass_receipt(self):
        directory = self.reports / "results"
        directory.mkdir(parents=True)
        retained = directory / ("full-" + validate.host_class() + ".json")
        retained.write_text('{"profile":"full","status":"PASS"}')
        with patch.object(validate, "fingerprint", side_effect=RuntimeError("Synthetic unreadable inputs")):
            code, _ = self.main("full")
        self.assertEqual(1, code)
        self.assertEqual("FAIL", json.loads(retained.read_text())["status"])


    def public_digest_fixture(self):
        source = b"Synthetic public Kotlin source\n"
        digest = hashlib.sha256(source).hexdigest()
        config = ('[[rules]]\nid = "generic-api-key"\n[[rules.allowlists]]\n'
                  'regexTarget = "match"\nregexes = [\'\'\'^CredentialVault\\.kt": "' + digest + '"$\'\'\']\n')
        (self.root / ".gitleaks.toml").write_text(config)
        token = b'CredentialVault.kt": "' + digest.encode() + b'"'
        return source, token

    def test_public_digest_exception_requires_complete_exact_metadata(self):
        source, token = self.public_digest_fixture()
        untouched = [token[:-7], b"Fake" + token, token.replace(b"CredentialVault.kt", b"ApiKeyVault.kt"),
                     token.replace(b'.kt"', b'.kt_token"'), token.replace(b'": "', b'": "0'),
                     b'api_key = "' + token.split(b'": "')[1]]
        payload = b'"' + token + b'\n"path/' + token + b'\n' + b'\n'.join(untouched)
        with patch.object(validate.Run, "git", return_value=source.replace(b"\n", b"\r\n")) as git:
            scanned, count = validate.apply_public_digest_allowlist(self.run_context(), payload)
        self.assertEqual(2, count)
        self.assertEqual(b'"CredentialVault.kt": ""\n"path/CredentialVault.kt": ""\n' + b'\n'.join(untouched), scanned)
        git.assert_called_once_with("show", "HEAD:app/src/main/java/com/bendourthe/milestone/data/credentials/CredentialVault.kt")

    def test_current_public_digest_requires_tracked_source_and_exact_literal_grant(self):
        source, token = self.public_digest_fixture()
        name = "app/src/main/java/com/bendourthe/milestone/data/credentials/CredentialVault.kt"
        current = self.root / name
        current.parent.mkdir(parents=True)
        current.write_bytes(source)
        api_key = b'api_key = "' + token.split(b'": "')[1]
        payload = token + b"\n" + api_key
        def tracked(*args):
            if args == ("show", "HEAD:" + name):
                return b"Older public Kotlin source\n"
            if args == ("ls-files", "--error-unmatch", "--", name):
                return name.encode()
            raise AssertionError("Unexpected git access")
        with patch.object(validate.Run, "git", side_effect=tracked):
            scanned, count = validate.apply_public_digest_allowlist(self.run_context(), payload)
        self.assertEqual(1, count)
        self.assertEqual(b'CredentialVault.kt": ""\n' + api_key, scanned)
        config = self.root / ".gitleaks.toml"
        config.write_text(config.read_text().replace(token.split(b'": "')[1][:-1].decode(), "0" * 64))
        with patch.object(validate.Run, "git", side_effect=tracked):
            self.assertEqual((payload, 0), validate.apply_public_digest_allowlist(self.run_context(), payload))

    def test_current_public_digest_never_accepts_an_untracked_source(self):
        source, token = self.public_digest_fixture()
        name = "app/src/main/java/com/bendourthe/milestone/data/credentials/CredentialVault.kt"
        current = self.root / name
        current.parent.mkdir(parents=True)
        current.write_bytes(source)
        def untracked(*args):
            if args == ("show", "HEAD:" + name):
                return b"Older public Kotlin source\n"
            raise RuntimeError("Source is not tracked")
        with patch.object(validate.Run, "git", side_effect=untracked):
            self.assertEqual((token, 0), validate.apply_public_digest_allowlist(self.run_context(), token))

    def test_historical_public_digest_requires_the_named_tracked_source_revision(self):
        source, token = self.public_digest_fixture()
        name = "app/src/main/java/com/bendourthe/milestone/data/credentials/CredentialVault.kt"
        revision = "a" * 40
        def historical(*args):
            if args == ("show", "HEAD:" + name):
                return b"Newer public source\n"
            if args == ("log", "-n", "64", "--format=%H", "--", name):
                return (revision + "\n").encode()
            if args == ("show", revision + ":" + name):
                return source
            raise AssertionError("Unexpected source lookup")
        with patch.object(validate.Run, "git", side_effect=historical):
            scanned, count = validate.apply_public_digest_allowlist(self.run_context(), token)
        self.assertEqual((b'CredentialVault.kt": ""', 1), (scanned, count))

    def test_historical_public_digest_never_uses_an_unvalidated_revision(self):
        _, token = self.public_digest_fixture()
        name = "app/src/main/java/com/bendourthe/milestone/data/credentials/CredentialVault.kt"
        def invalid(*args):
            if args == ("show", "HEAD:" + name):
                return b"Unrelated source\n"
            if args == ("log", "-n", "64", "--format=%H", "--", name):
                return b"--bad-revision\n../../private\n"
            raise AssertionError("Unvalidated revision must never be read")
        with patch.object(validate.Run, "git", side_effect=invalid):
            self.assertEqual((token, 0), validate.apply_public_digest_allowlist(self.run_context(), token))

    def test_public_digest_exception_fails_closed_without_matching_source_and_policy(self):
        source, token = self.public_digest_fixture()
        run = self.run_context()
        with patch.object(validate.Run, "git", return_value=b"Different source"):
            self.assertEqual((token, 0), validate.apply_public_digest_allowlist(run, token))
        config = self.root / ".gitleaks.toml"
        original = config.read_text()
        for text in (original.replace('regexTarget = "match"', 'regexTarget = "secret"'),
                     original.replace('generic-api-key', 'different-rule'), 'invalid = ['):
            config.write_text(text)
            with patch.object(validate.Run, "git", return_value=source):
                self.assertEqual((token, 0), validate.apply_public_digest_allowlist(run, token))
        config.unlink()
        with patch.object(validate.Run, "git", side_effect=RuntimeError("Git unavailable")):
            self.assertEqual((token, 0), validate.apply_public_digest_allowlist(run, token))

    def test_public_digest_exception_does_not_read_source_without_metadata_marker(self):
        payload = b'api_key = "Synthetic positive control"'
        with patch.object(validate.Run, "git", side_effect=AssertionError("No source lookup needed")):
            self.assertEqual((payload, 0), validate.apply_public_digest_allowlist(self.run_context(), payload))



    def test_auth_source_digest_requires_exact_grant_and_reproduced_bytes(self):
        source = b"class PublicAuthView {}\n"
        digest = hashlib.sha256(source.replace(b"\n", b"\r\n")).hexdigest()
        regex = '^AuthWebViewModal\\.kt": "' + digest + '"$'
        config = self.root / ".gitleaks.toml"
        config.write_text('[[rules]]\nid = "generic-api-key"\n[[rules.allowlists]]\nregexTarget = "match"\nregexes = [\'' + regex + '\']\n')
        token = b'AuthWebViewModal.kt": "' + digest.encode() + b'"'
        api_key = b'api_key = "' + digest.encode() + b'"'
        payload = b'"' + token + b'\n' + api_key
        with patch.object(validate.Run, "git", return_value=source):
            scanned, count = validate.apply_public_digest_allowlist(self.run_context(), payload)
        self.assertEqual(1, count)
        self.assertEqual(b'"AuthWebViewModal.kt": ""\n' + api_key, scanned)
        with patch.object(validate.Run, "git", return_value=b"Different public source"):
            self.assertEqual((payload, 0), validate.apply_public_digest_allowlist(self.run_context(), payload))
        for malformed in [token[:-1], b"Fake" + token, token.replace(b'": "', b'": "0')]:
            with patch.object(validate.Run, "git", return_value=source):
                self.assertEqual((malformed, 0), validate.apply_public_digest_allowlist(self.run_context(), malformed))

    def test_auth_source_digest_does_not_borrow_another_newline_grant(self):
        source = b"class PublicAuthView {}\n"
        lf_digest = hashlib.sha256(source).hexdigest()
        crlf_digest = hashlib.sha256(source.replace(b"\n", b"\r\n")).hexdigest()
        regex = '^AuthWebViewModal\\.kt": "' + lf_digest + '"$'
        (self.root / ".gitleaks.toml").write_text('[[rules]]\nid = "generic-api-key"\n[[rules.allowlists]]\nregexTarget = "match"\nregexes = [\'' + regex + '\']\n')
        token = b'AuthWebViewModal.kt": "' + crlf_digest.encode() + b'"'
        with patch.object(validate.Run, "git", return_value=source):
            self.assertEqual((token, 0), validate.apply_public_digest_allowlist(self.run_context(), token))



    def paired_coverage_fixture(self):
        run = self.run_context()
        command = patch.object(run, "command", return_value=b"Report completed")
        run.report_command = command.start()
        self.addCleanup(command.stop)
        (self.reports / "logs").mkdir(exist_ok=True)
        (self.reports / "logs/command-00.txt").write_text("Report completed")
        for name in validate.DEBUG_CLASSES:
            directory = self.root / name
            directory.mkdir(parents=True)
            (directory / "Public.class").write_bytes(b"public class bytes")
        execution = self.root / validate.UNIT_EXECUTION
        execution.parent.mkdir(parents=True)
        execution.write_bytes(b"complete unit execution")
        for name, covered in ((validate.UNIT_COVERAGE_XML, 76), (validate.COMBINED_COVERAGE_XML, 85)):
            path = self.root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(f'<report><counter type="LINE" covered="{covered}" missed="{100-covered}"/></report>')
        native = self.root / "app/build/outputs/code_coverage/debugAndroidTest/connected/emulator.ec"
        native.parent.mkdir(parents=True)
        native.write_bytes(b"fresh emulator execution")
        run.started = native.stat().st_mtime - 1
        return run, execution, native

    def test_combined_coverage_requires_paired_complete_unit_proof(self):
        run, _, _ = self.paired_coverage_fixture()
        with self.assertRaisesRegex(RuntimeError, "Run full then platform"):
            validate.combined_coverage(run)

    def test_combined_coverage_preserves_denominator_and_records_real_input_hashes(self):
        run, _, _ = self.paired_coverage_fixture()
        with patch.object(validate, "fingerprint", return_value="candidate"):
            validate.unit_coverage_inputs(run)
            validate.combined_coverage(run)
        proof = json.loads((self.reports / "metadata/combined-coverage.json").read_text())
        self.assertEqual((85, 100, 85.0), (proof["covered"], proof["total"], proof["percent"]))
        self.assertEqual("debug-unit+emulator", proof["scope"])
        self.assertIn("--warn", run.report_command.call_args.args[0])
        self.assertNotIn("-q", run.report_command.call_args.args[0])
        self.assertEqual(hashlib.sha256(b"Report completed").hexdigest(), proof["report_output_sha256"])
        self.assertEqual(76, proof["unit_lines"]["covered"])
        self.assertEqual(hashlib.sha256(b"fresh emulator execution").hexdigest(), proof["native_files"][0]["sha256"])

    def test_combined_coverage_rejects_changed_source_unit_data_and_class_bytes(self):
        run, execution, _ = self.paired_coverage_fixture()
        with patch.object(validate, "fingerprint", return_value="candidate"):
            validate.unit_coverage_inputs(run)
        with patch.object(validate, "fingerprint", return_value="changed"):
            with self.assertRaisesRegex(RuntimeError, "source does not match"):
                validate.combined_coverage(run)
        with patch.object(validate, "fingerprint", return_value="candidate"):
            execution.write_bytes(b"filtered unit execution")
            with self.assertRaisesRegex(RuntimeError, "Unit execution data changed"):
                validate.combined_coverage(run)
            execution.write_bytes(b"complete unit execution")
            (self.root / validate.DEBUG_CLASSES[0] / "Public.class").write_bytes(b"changed class bytes")
            with self.assertRaisesRegex(RuntimeError, "same debug class bytes"):
                validate.combined_coverage(run)

    def test_combined_coverage_rejects_stale_missing_and_empty_native_data(self):
        run, _, native = self.paired_coverage_fixture()
        with patch.object(validate, "fingerprint", return_value="candidate"):
            validate.unit_coverage_inputs(run)
            run.started = native.stat().st_mtime + 1
            with self.assertRaisesRegex(RuntimeError, "Fresh emulator"):
                validate.combined_coverage(run)
            run.started = 0
            native.write_bytes(b"")
            with self.assertRaisesRegex(RuntimeError, "Fresh emulator"):
                validate.combined_coverage(run)
            native.unlink()
            with self.assertRaisesRegex(RuntimeError, "Fresh emulator"):
                validate.combined_coverage(run)

    def test_combined_coverage_rejects_engine_mismatches_and_reduced_denominator(self):
        run, _, _ = self.paired_coverage_fixture()
        log = self.reports / "logs/command-00.txt"
        with patch.object(validate, "fingerprint", return_value="candidate"):
            validate.unit_coverage_inputs(run)
            for warning in ("Execution data for class example does not match", "Classes in bundle do not match execution data"):
                run.report_command.return_value = warning.encode() + b"X" * 70000
                with self.assertRaisesRegex(RuntimeError, "incompatible execution"):
                    validate.combined_coverage(run)
            run.report_command.return_value = b"Report completed"
            (self.root / validate.COMBINED_COVERAGE_XML).write_text('<report><counter type="LINE" covered="85" missed="14"/></report>')
            with self.assertRaisesRegex(RuntimeError, "reduced.*denominator"):
                validate.combined_coverage(run)

    def test_combined_coverage_enforces_unrounded_eighty_percent_floor(self):
        run, _, _ = self.paired_coverage_fixture()
        with patch.object(validate, "fingerprint", return_value="candidate"):
            validate.unit_coverage_inputs(run)
            path = self.root / validate.COMBINED_COVERAGE_XML
            path.write_text('<report><counter type="LINE" covered="79999" missed="20001"/></report>')
            with self.assertRaisesRegex(RuntimeError, "below 80 percent"):
                validate.combined_coverage(run)
            path.write_text('<report><counter type="LINE" covered="80000" missed="20000"/></report>')
            validate.combined_coverage(run)

    def test_line_coverage_uses_only_nonempty_report_level_counter(self):
        path = self.root / "coverage.xml"
        for xml in ('<report><package><counter type="LINE" covered="99" missed="1"/></package></report>',
                    '<report><counter type="LINE" covered="0" missed="0"/></report>',
                    '<report><counter type="LINE" covered="-1" missed="20"/></report>'):
            path.write_text(xml)
            with self.assertRaises(RuntimeError):
                validate.line_coverage(path)


if __name__ == "__main__":
    unittest.main()

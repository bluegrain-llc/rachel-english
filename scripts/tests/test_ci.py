import importlib.util
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('ci', Path(__file__).resolve().parents[1] / 'ci.py')
ci = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ci)


class ScopeTest(unittest.TestCase):
    def test_known_website_and_documentation_changes_skip_android(self):
        self.assertFalse(ci.android_required([
            'site/index.template.html', 'site/style.css', 'site/showcase-course.png',
            'site-tests/package-lock.json', 'site-tests/site.spec.cjs',
            'scripts/site.py', 'scripts/tests/test_site.py', 'README.md', 'RELEASE.md',
        ]))

    def test_android_and_unknown_paths_require_android_even_with_site_edits(self):
        for path in [
            'app/src/main/java/Screen.kt', 'app/src/androidTest/Test.kt',
            'app/src/test/Test.kt', 'app/build.gradle.kts', 'build.gradle.kts',
            'settings.gradle.kts', 'gradle.properties', 'gradle/wrapper/gradle-wrapper.properties',
            'gradlew', 'version.properties', 'releases/v0.3.0.md',
            'scripts/release.py', 'scripts/tests/test_release.py',
            'scripts/ci.py', 'scripts/tests/test_ci.py', '.github/workflows/checks.yml',
            '.github/workflows/release.yml', '.github/workflows/publish-site.yml',
            'new-build-input', 'new-doc.md',
        ]:
            with self.subTest(path=path):
                self.assertTrue(ci.android_required(['site/style.css', path]))

    def test_empty_diff_requires_android(self):
        self.assertTrue(ci.android_required([]))

    def test_reusable_workflow_can_force_android_for_a_site_only_pr(self):
        self.assertTrue(ci.android_required(ci.changed_paths(
            'pull_request', 'refs/pull/1/merge', {}, '.', force_full=True)))

    def test_manual_and_release_events_always_require_android(self):
        for name, ref in [('workflow_dispatch', 'refs/heads/main'),
                          ('workflow_call', 'refs/heads/main'),
                          ('push', 'refs/tags/v0.2.1')]:
            with self.subTest(name=name, ref=ref):
                self.assertTrue(ci.android_required(ci.changed_paths(name, ref, {}, '.')))


class GitDiffTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.git('init', '-q')
        self.git('config', 'user.name', 'CI test')
        self.git('config', 'user.email', 'ci@example.invalid')
        self.write('app/source.kt', 'app')
        self.write('site/style.css', 'site')
        self.base = self.commit()

    def git(self, *args):
        return subprocess.check_output(['git', *args], cwd=self.root, stderr=subprocess.PIPE).decode().strip()

    def write(self, path, value):
        p = self.root / path
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(value)

    def commit(self):
        self.git('add', '.')
        self.git('commit', '-qm', 'Test change')
        return self.git('rev-parse', 'HEAD')

    def pr_diff(self, base, head):
        return ci.changed_paths('pull_request', 'refs/pull/1/merge',
                                {'pull_request': {'base': {'sha': base}, 'head': {'sha': head}}}, self.root)

    def test_pull_request_ignores_unrelated_changes_on_base_branch(self):
        self.write('site/style.css', 'new site')
        head = self.commit()
        self.git('checkout', '-q', self.base)
        self.write('app/source.kt', 'unrelated app change')
        base = self.commit()
        self.assertEqual(self.pr_diff(base, head), ['site/style.css'])

    def test_rename_out_of_app_still_requires_android(self):
        self.git('mv', 'app/source.kt', 'site/source.kt')
        paths = self.pr_diff(self.base, self.commit())
        self.assertIn('app/source.kt', paths)
        self.assertTrue(ci.android_required(paths))

    def test_deleted_android_source_still_requires_android(self):
        (self.root / 'app/source.kt').unlink()
        self.assertTrue(ci.android_required(self.pr_diff(self.base, self.commit())))

    def test_push_compares_both_endpoints(self):
        self.write('site/new file.css', 'new site')
        head = self.commit()
        paths = ci.changed_paths('push', 'refs/heads/main',
                                {'before': self.base, 'after': head}, self.root)
        self.assertEqual(paths, ['site/new file.css'])
        self.assertFalse(ci.android_required(paths))

    def test_unavailable_commit_is_an_error(self):
        with self.assertRaises(subprocess.CalledProcessError):
            self.pr_diff('1' * 40, self.base)

    def test_invalid_or_initial_commit_is_an_error(self):
        for sha in ['0' * 40, '--help', None]:
            with self.subTest(sha=sha), self.assertRaises(ValueError):
                self.pr_diff(sha, self.base)


class OutputTest(unittest.TestCase):
    def test_failed_comparison_emits_full_suite_output(self):
        with tempfile.TemporaryDirectory() as tmp:
            event = Path(tmp) / 'event.json'
            output = Path(tmp) / 'output'
            event.write_text('{}')
            with patch.dict('os.environ', {
                'GITHUB_EVENT_PATH': str(event), 'GITHUB_OUTPUT': str(output),
                'GITHUB_EVENT_NAME': 'pull_request', 'GITHUB_REF': 'refs/pull/1/merge',
            }):
                ci.main()
            self.assertEqual(output.read_text(), 'android=true\n')

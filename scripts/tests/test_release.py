"""Contrato dos artefatos públicos e evidência de testes do CI."""
import hashlib
import json
import os
import subprocess
from pathlib import Path
import sys
import tarfile
import tempfile
import unittest

CI = Path(__file__).resolve().parents[1] / 'ci'
sys.path.insert(0, str(CI))
import release
import verify_surefire


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.images = {name: f'ghcr.io/luizvitord/projetocompdist/{name}@sha256:' + 'a' * 64
                       for name in release.SERVICES}
        self.commit = 'b' * 40

    def test_manifest_requires_six_immutable_images_and_matching_bundle_checksum(self):
        bundle = self.root / 'deploy.tar.gz'
        bundle.write_bytes(b'conteudo do artefato')
        result = release.make_manifest('luizvitord/projetocompdist', self.commit, self.images, bundle)
        self.assertEqual(1, result['schemaVersion'])
        self.assertEqual(self.images, result['images'])
        self.assertEqual(hashlib.sha256(bundle.read_bytes()).hexdigest(), result['bundle']['sha256'])
        self.assertEqual(f'https://github.com/luizvitord/projetocompdist/releases/download/deploy-{self.commit}/deploy.tar.gz', result['bundle']['url'])

    def test_incomplete_extra_mutable_or_foreign_images_are_rejected(self):
        invalid = [dict(self.images), dict(self.images), dict(self.images), dict(self.images)]
        invalid[0].pop('frontend')
        invalid[1]['extra'] = self.images['frontend']
        invalid[2]['frontend'] = 'ghcr.io/luizvitord/projetocompdist/frontend:latest'
        invalid[3]['frontend'] = 'ghcr.io/another/repo/frontend@sha256:' + 'a' * 64
        for images in invalid:
            with self.subTest(images=images), self.assertRaises(ValueError):
                release.validate_images('luizvitord/projetocompdist', images)

    def test_invalid_commit_or_repository_is_rejected(self):
        for repo, commit in [('luizvitord/projetocompdist', 'master'), ('../repo', self.commit)]:
            with self.subTest(repo=repo), self.assertRaises(ValueError):
                release.make_manifest(repo, commit, self.images, self.root / 'absent')

    def prepare_bundle(self):
        tracked = ['k8s/base/kustomization.yaml', 'k8s/overlays/aws/kustomization.yaml']
        for item in tracked:
            path = self.root / item
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text('resources: []\n')
        return tracked

    def test_bundle_contains_only_tracked_deployment_files(self):
        tracked = self.prepare_bundle()
        secret = self.root / 'k8s/overlays/aws/.env'
        secret.write_text('JWT_SECRET=never-publish')
        (self.root / 'k8s/overlays/aws/untracked.yaml').write_text('password: never-publish')
        destination = self.root / 'deploy.tar.gz'
        release.create_bundle(self.root, destination, tracked + ['README.md'])
        with tarfile.open(destination) as bundle:
            self.assertEqual(sorted(tracked), sorted(bundle.getnames()))
            self.assertTrue(all(member.isfile() for member in bundle.getmembers()))

    def test_tracked_secret_or_symlink_aborts_instead_of_publishing(self):
        tracked = self.prepare_bundle()
        for name, content in [('.secrets/db.env', 'PASSWORD=secret'), ('secret.yaml', 'kind: Secret\ndata: {}\n')]:
            item = 'k8s/overlays/aws/' + name
            path = self.root / item
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(content)
            with self.subTest(name=name), self.assertRaises(ValueError):
                release.create_bundle(self.root, self.root / 'deploy.tar.gz', tracked + [item])
        linked = self.root / 'k8s/overlays/aws/link.yaml'
        linked.symlink_to(self.root / tracked[0])
        with self.assertRaises(ValueError):
            release.create_bundle(self.root, self.root / 'deploy.tar.gz', tracked + ['k8s/overlays/aws/link.yaml'])

    def test_digest_files_reject_duplicates(self):
        directory = self.root / 'digests'
        directory.mkdir()
        for index in range(2):
            (directory / f'{index}.json').write_text(json.dumps({'service': 'frontend', 'image': self.images['frontend']}))
        with self.assertRaises(ValueError):
            release.read_images(directory)


class SurefireTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        source = self.root / 'src/test/java/example'
        source.mkdir(parents=True)
        (source / 'PostgresBase.java').write_text('package example; @Testcontainers(disabledWithoutDocker = true) abstract class PostgresBase {}')
        (source / 'DataTest.java').write_text('package example; class DataTest extends PostgresBase {}')
        self.reports = self.root / 'target/surefire-reports'
        self.reports.mkdir(parents=True)

    def report(self, name='example.DataTest', skipped=0):
        (self.reports / ('TEST-' + name + '.xml')).write_text(f'<testsuite name="{name}" tests="2" failures="0" errors="0" skipped="{skipped}"/>')

    def test_real_container_suite_is_required(self):
        self.report()
        self.assertEqual(2, verify_surefire.verify(self.root))

    def test_skipped_containers_fail_even_when_maven_succeeded(self):
        self.report(skipped=2)
        with self.assertRaises(ValueError):
            verify_surefire.verify(self.root)

    def test_missing_inherited_container_suite_fails(self):
        self.report(name='example.OtherTest')
        with self.assertRaises(ValueError):
            verify_surefire.verify(self.root)

    def test_absent_reports_fail(self):
        with self.assertRaises(ValueError):
            verify_surefire.verify(self.root)


class PublishTest(unittest.TestCase):
    def run_publish(self, branch, existing='absent'):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        fake = root / 'gh'
        fake.write_text(r"""#!/usr/bin/env python3
import json, os, pathlib, sys
with open(os.environ['GH_CALL_LOG'], 'a') as log:
    log.write(json.dumps(sys.argv[1:]) + '\n')
if sys.argv[1:3] == ['release', 'view']:
    if os.environ['EXISTING_RELEASE'] == 'absent':
        sys.exit(1)
    print(os.environ['EXISTING_RELEASE'])
""")
        fake.chmod(0o700)
        log = root / 'calls.jsonl'
        env = dict(os.environ, PATH=str(root) + os.pathsep + os.environ['PATH'],
                   GH_CALL_LOG=str(log), EXISTING_RELEASE=existing,
                   GITHUB_REPOSITORY='luizvitord/projetocompdist', GITHUB_SHA='a' * 40,
                   GITHUB_REF='refs/heads/' + branch)
        result = subprocess.run(['bash', str(CI / 'publish-release.sh')], env=env,
                                text=True, capture_output=True)
        calls = [json.loads(line) for line in log.read_text().splitlines()] if log.exists() else []
        return result, calls

    def test_preview_uploads_before_publishing_and_never_advances_latest(self):
        result, calls = self.run_publish('feat/aws-cicd')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(['view', 'create', 'upload', 'edit'], [call[1] for call in calls])
        self.assertIn('--draft', calls[1])
        self.assertIn('--prerelease=true', calls[-1])
        self.assertIn('--latest=false', calls[-1])

    def test_master_can_promote_same_commit_preview_without_replacing_assets(self):
        result, calls = self.run_publish('master', 'false\ttrue')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(['view', 'edit'], [call[1] for call in calls])
        self.assertIn('--prerelease=false', calls[-1])
        self.assertIn('--latest=true', calls[-1])

    def test_published_release_is_preserved_on_rerun(self):
        result, calls = self.run_publish('master', 'false\tfalse')
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(['view'], [call[1] for call in calls])

    def test_unapproved_branch_cannot_publish(self):
        result, calls = self.run_publish('other')
        self.assertNotEqual(0, result.returncode)
        self.assertEqual([], calls)


class WrapperDownloadRetryTest(unittest.TestCase):
    def run_retry(self, mode, failures):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        command = root / 'build-command'
        command.write_text(r"""#!/usr/bin/env python3
import os, pathlib, sys
counter = pathlib.Path(os.environ['ATTEMPT_FILE'])
count = int(counter.read_text()) + 1 if counter.exists() else 1
counter.write_text(str(count))
if count <= int(os.environ['FAILURES']):
    if os.environ['MODE'] == 'download':
        print('wget: Failed to fetch https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.tar.gz')
    elif os.environ['MODE'] == 'maven429':
        print('[ERROR] Could not transfer artifact org.springframework.boot:spring-boot-starter-parent:pom:4.1.1 from/to central (https://repo.maven.apache.org/maven2): status code: 429, reason phrase: Too Many Requests (429)')
    elif os.environ['MODE'] == 'other429':
        print('[ERROR] Could not transfer artifact example:parent:pom:1 from/to other (https://repo.example.org/maven2): status code: 429, reason phrase: Too Many Requests (429)')
    elif os.environ['MODE'] == 'separate429':
        print('[ERROR] Could not transfer artifact example:parent:pom:1 from/to central (https://repo.maven.apache.org/maven2): status code: 404')
        print('[ERROR] Another request failed: status code: 429')
    elif os.environ['MODE'] == 'assertion':
        print('AssertionError: https://repo.maven.apache.org/maven2 returned status code: 429')
    else:
        print('[ERROR] Compilation failure: incompatible types')
    sys.exit(42)
print('build concluido')
""")
        command.chmod(0o700)
        pause = root / 'sleep'
        pause.write_text('#!/bin/sh\nexit 0\n')
        pause.chmod(0o700)
        counter = root / 'count'
        env = dict(os.environ, MODE=mode, FAILURES=str(failures), ATTEMPT_FILE=str(counter),
                   PATH=str(root) + os.pathsep + os.environ['PATH'])
        result = subprocess.run(['bash', str(CI / 'retry-wrapper-download.sh'), str(command)],
                                env=env, capture_output=True, text=True)
        return result, int(counter.read_text()) if counter.exists() else 0

    def test_transient_wrapper_download_retries_and_then_succeeds(self):
        result, attempts = self.run_retry('download', 2)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(3, attempts)

    def test_permanent_download_failure_stops_after_three_attempts(self):
        result, attempts = self.run_retry('download', 5)
        self.assertEqual(42, result.returncode, result.stderr)
        self.assertEqual(3, attempts)

    def test_maven_central_429_retries_and_then_succeeds(self):
        result, attempts = self.run_retry('maven429', 2)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(3, attempts)

    def test_persistent_maven_central_429_stops_after_three_attempts(self):
        result, attempts = self.run_retry('maven429', 5)
        self.assertEqual(42, result.returncode, result.stderr)
        self.assertEqual(3, attempts)

    def test_429_from_another_repository_is_never_retried(self):
        result, attempts = self.run_retry('other429', 2)
        self.assertEqual(42, result.returncode, result.stderr)
        self.assertEqual(1, attempts)

    def test_unrelated_lines_or_assertions_do_not_trigger_maven_retry(self):
        for mode in ('separate429', 'assertion'):
            with self.subTest(mode=mode):
                result, attempts = self.run_retry(mode, 2)
                self.assertEqual(42, result.returncode, result.stderr)
                self.assertEqual(1, attempts)

    def test_compilation_failure_is_never_retried(self):
        result, attempts = self.run_retry('compile', 2)
        self.assertEqual(42, result.returncode, result.stderr)
        self.assertEqual(1, attempts)


if __name__ == '__main__':
    unittest.main()

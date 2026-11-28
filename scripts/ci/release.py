#!/usr/bin/env python3
"""Monta a release pública: seis imagens imutáveis e manifests sem arquivos locais."""
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import tarfile

SERVICES = ('api-gateway', 'usuarios-service', 'gestao-administrativa-service',
            'gestao-escolar-service', 'notificacao-service', 'frontend')
ROOTS = ('k8s/base/', 'k8s/overlays/aws/')


def validate_repository(repository):
    if not re.fullmatch(r'[a-z0-9][a-z0-9-]*/[a-z0-9][a-z0-9._-]*', repository):
        raise ValueError('Repositório inválido.')


def validate_images(repository, images):
    validate_repository(repository)
    if set(images) != set(SERVICES):
        raise ValueError('A release exige exatamente as seis imagens da aplicação.')
    for service in SERVICES:
        expected = re.escape(f'ghcr.io/{repository}/{service}@sha256:') + r'[0-9a-f]{64}'
        if not isinstance(images[service], str) or not re.fullmatch(expected, images[service]):
            raise ValueError(f'Imagem de {service} não pertence ao repositório ou não usa digest.')


def read_images(directory):
    images = {}
    for path in sorted(Path(directory).rglob('*.json')):
        record = json.loads(path.read_text(encoding='utf-8'))
        service = record['service']
        if service in images:
            raise ValueError(f'Digest repetido: {service}.')
        images[service] = record['image']
    return images


def make_manifest(repository, commit, images, bundle):
    validate_repository(repository)
    if not re.fullmatch(r'[0-9a-f]{40}', commit):
        raise ValueError('A release exige o SHA completo do commit.')
    validate_images(repository, images)
    return {
        'schemaVersion': 1,
        'repository': repository,
        'commit': commit,
        'images': images,
        'bundle': {
            'url': f'https://github.com/{repository}/releases/download/deploy-{commit}/deploy.tar.gz',
            'sha256': hashlib.sha256(Path(bundle).read_bytes()).hexdigest(),
        },
    }


def create_bundle(source, destination, tracked_paths):
    source = Path(source).resolve()
    included = []
    for item in sorted(set(tracked_paths)):
        if not item.startswith(ROOTS):
            continue
        relative = PurePosixPath(item)
        if '..' in relative.parts or any(part == '.secrets' or part.startswith('.env') for part in relative.parts):
            raise ValueError('Arquivo privado não pode integrar o bundle.')
        path = source / relative
        if path.is_symlink() or any(parent.is_symlink() for parent in path.parents if parent != source):
            raise ValueError('Links simbólicos não podem integrar o bundle.')
        if relative.suffix not in ('.yaml', '.yml', '.json'):
            continue
        if not path.is_file() or not path.resolve().is_relative_to(source):
            raise ValueError(f'Arquivo de implantação inválido: {item}.')
        if re.search(r'^\s*kind:\s*Secret\s*(?:#.*)?$', path.read_text(encoding='utf-8'), re.MULTILINE):
            raise ValueError('Secrets Kubernetes devem ser gerados no servidor, fora do bundle.')
        included.append((item, path))
    for required in ('k8s/base/kustomization.yaml', 'k8s/overlays/aws/kustomization.yaml'):
        if required not in {item for item, _ in included}:
            raise ValueError(f'Bundle incompleto: falta {required}.')
    # Somente arquivos rastreados. Nenhum .env, diretório privado ou estado do operador.
    with tarfile.open(destination, 'w:gz', format=tarfile.PAX_FORMAT) as archive:
        for item, path in included:
            info = archive.gettarinfo(str(path), arcname=item)
            info.uid = info.gid = 0
            info.uname = info.gname = ''
            info.mode = 0o644
            info.mtime = 0
            with path.open('rb') as stream:
                archive.addfile(info, stream)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--repository', required=True)
    parser.add_argument('--commit', required=True)
    parser.add_argument('--digests-dir', type=Path, required=True)
    parser.add_argument('--output-dir', type=Path, required=True)
    parser.add_argument('--source-dir', type=Path, default=Path('.'))
    args = parser.parse_args()
    images = read_images(args.digests_dir)
    validate_images(args.repository, images)
    if not re.fullmatch(r'[0-9a-f]{40}', args.commit):
        parser.error('Informe o SHA completo do commit.')
    tracked = subprocess.check_output(['git', 'ls-files', '-z'], cwd=args.source_dir).decode().split('\0')
    args.output_dir.mkdir(parents=True, exist_ok=True)
    bundle = args.output_dir / 'deploy.tar.gz'
    create_bundle(args.source_dir, bundle, tracked)
    manifest = make_manifest(args.repository, args.commit, images, bundle)
    (args.output_dir / 'release.json').write_text(json.dumps(manifest, indent=2) + '\n', encoding='utf-8')
    print('Bundle e manifesto completos; seis imagens por digest.')


if __name__ == '__main__':
    main()

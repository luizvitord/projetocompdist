#!/usr/bin/env python3
"""Falha se Maven não produziu evidência de execução, inclusive dos Testcontainers."""
import argparse
from pathlib import Path
import re
import xml.etree.ElementTree as ET


def container_suites(module):
    classes = {}
    for path in (Path(module) / 'src/test/java').rglob('*.java'):
        source = path.read_text(encoding='utf-8')
        package = re.search(r'\bpackage\s+([\w.]+)\s*;', source)
        declaration = re.search(r'\b(abstract\s+)?class\s+(\w+)(?:\s+extends\s+(\w+))?', source)
        if package and declaration:
            classes[declaration[2]] = (package[1], bool(declaration[1]), declaration[3], '@Testcontainers' in source)
    marked = {name for name, (_, _, _, direct) in classes.items() if direct}
    while True:
        inherited = {name for name, (_, _, parent, _) in classes.items() if parent in marked}
        if inherited <= marked:
            break
        marked.update(inherited)
    return {f'{classes[name][0]}.{name}' for name in marked if not classes[name][1]}


def verify(module):
    reports = list((Path(module) / 'target/surefire-reports').glob('TEST-*.xml'))
    if not reports:
        raise ValueError('Maven não produziu relatórios Surefire.')
    executed = set()
    total = 0
    for path in reports:
        suite = ET.parse(path).getroot()
        tests = int(suite.get('tests', '0'))
        failed = sum(int(suite.get(key, '0')) for key in ('skipped', 'failures', 'errors'))
        if failed:
            raise ValueError(f'Suíte com falhas ou testes ignorados: {suite.get("name")}.')
        if tests:
            executed.add(suite.get('name'))
            total += tests
    missing = container_suites(module) - executed
    if missing:
        raise ValueError('Suítes Testcontainers sem execução: ' + ', '.join(sorted(missing)))
    if not total:
        raise ValueError('Nenhum teste executado.')
    return total


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('module', type=Path)
    args = parser.parse_args()
    count = verify(args.module)
    print(f'{args.module.name}: {count} testes executados; nenhum ignorado.')

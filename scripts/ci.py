#!/usr/bin/env python3
"""Select Android checks conservatively; website/tooling checks always run."""
import json
import os
from pathlib import Path
import re
import subprocess


DOCUMENTATION = {
    'ACCEPTANCE.md', 'AGENT_PLAN.md', 'CI_PERFORMANCE.md', 'DESIGN.md',
    'IMPLEMENTATION_PLAN.md', 'README.md', 'RELEASE.md',
    'SOURCE_CAPABILITIES.md', 'UI_CONTROL_AUDIT.md', 'UI_PLAN.md',
}
WEBSITE_FILES = {'scripts/site.py', 'scripts/tests/test_site.py'}
SHA = re.compile(r'[0-9a-f]{40}')


def android_required(paths):
    # An empty or unknown diff must never silently waive Android validation.
    return not paths or any(
        path not in DOCUMENTATION | WEBSITE_FILES
        and not path.startswith(('site/', 'site-tests/'))
        for path in paths
    )


def changed_paths(event_name, ref, event, root, force_full=False):
    if force_full:
        return []
    if event_name == 'pull_request':
        base = event['pull_request']['base']['sha']
        head = event['pull_request']['head']['sha']
        separator = '...'
    elif event_name == 'push' and ref == 'refs/heads/main':
        base, head = event['before'], event['after']
        separator = '..'
    else:
        # In particular, tag pushes, manual checks and release workflow calls.
        return []
    if any(not isinstance(sha, str) or not SHA.fullmatch(sha) or sha == '0' * 40
           for sha in (base, head)):
        raise ValueError('Missing or invalid comparison commit')
    result = subprocess.run(
        ['git', 'diff', '--name-only', '--no-renames', '-z', f'{base}{separator}{head}', '--'],
        cwd=root, check=True, capture_output=True,
    )
    # Disabling rename detection includes both old and new paths. An app file
    # moved under site/ must still trigger Android checks.
    return [os.fsdecode(path) for path in result.stdout.split(b'\0') if path]


def main():
    try:
        event = json.loads(Path(os.environ['GITHUB_EVENT_PATH']).read_text())
        paths = changed_paths(os.environ['GITHUB_EVENT_NAME'], os.environ['GITHUB_REF'],
                              event, Path(__file__).resolve().parents[1],
                              force_full=os.environ.get('FORCE_FULL_CHECKS') == 'true')
        required = android_required(paths)
    except (OSError, KeyError, TypeError, ValueError, subprocess.CalledProcessError):
        print('Could not establish a safe website-only diff; running all Android checks.')
        required = True
    value = str(required).lower()
    with open(os.environ['GITHUB_OUTPUT'], 'a') as output:
        output.write(f'android={value}\n')
    print(f'Android checks required: {value}')


if __name__ == '__main__':
    main()

#!/usr/bin/env python3
"""Write public Android and Worker configuration. Never accepts or writes API secrets."""
import argparse
import json
from pathlib import Path
import re
from urllib.parse import urlparse


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--client-id', required=True, help='Existing mobile WorkOS client ID, not an API key')
    parser.add_argument('--allowed-user-id', action='append', required=True, help='WorkOS user ID allowed to store backups; repeat for another user')
    parser.add_argument('--api-url', required=True, help='HTTPS URL of the deployed Worker')
    parser.add_argument('--turso-url', required=True, help='libsql:// or https:// database URL, without credentials')
    parser.add_argument('--worker-name', default='lazarus-cloud-backup')
    parser.add_argument('--account-id', help='Cloudflare account ID, if you have multiple accounts')
    parser.add_argument('--issuer', default='https://api.workos.com/')
    args = parser.parse_args()
    if not re.fullmatch(r'client_[A-Za-z0-9]+', args.client_id): parser.error('Invalid WorkOS client ID')
    if not all(re.fullmatch(r'user_[A-Za-z0-9]+', value) for value in args.allowed_user_id): parser.error('Invalid WorkOS user ID')
    for value, schemes in [(args.api_url, {'https'}), (args.turso_url, {'libsql', 'https'}), (args.issuer, {'https'})]:
        url = urlparse(value)
        if any(ord(char) < 32 for char in value) or url.scheme not in schemes or not url.hostname or url.username or url.password or url.query or url.fragment:
            parser.error('URLs must use a supported secure scheme and contain no credentials, query, or fragment')
    root = Path(__file__).resolve().parent.parent
    config = json.loads((root / 'cloud/wrangler.jsonc').read_text())
    config['name'] = args.worker_name
    if args.account_id: config['account_id'] = args.account_id
    config['vars'] = {
        'WORKOS_CLIENT_ID': args.client_id, 'WORKOS_ISSUER': args.issuer,
        'WORKOS_ALLOWED_USER_IDS': ','.join(args.allowed_user_id), 'TURSO_DATABASE_URL': args.turso_url,
    }
    (root / 'cloud/wrangler.deploy.json').write_text(json.dumps(config, indent=2) + '\n')
    (root / 'cloud.properties').write_text(f'# Public client configuration; no secrets.\nworkosClientId={args.client_id}\ncloudApiUrl={args.api_url.rstrip("/")}\n')
    print('Wrote ignored public configuration: cloud.properties and cloud/wrangler.deploy.json')
    print('Register both callback URLs in this WorkOS environment:')
    print('  com.lazarus.training.debug.auth://callback')
    print('  com.lazarus.training.auth://callback')
    print('The Turso auth token must be installed separately as a Cloudflare Worker secret.')


if __name__ == '__main__':
    main()

#!/usr/bin/env python3
"""Check one CRM host and alert a named owner. Run every minute by athenz-monitor.timer. Standard library only.

It keeps the last sample in a state file, so rates cover the time between runs. Output and alerts contain check names
and numbers, never customer data. If this host dies nothing here can run, so HEARTBEAT_URL must point to an outside
service that alerts when the pings stop.
"""
import json, os, re, shutil, socket, ssl, subprocess, sys, time, urllib.request
from pathlib import Path

CHECKS = ('readiness', 'metrics', 'errors', 'latency', 'database_pool', 'queue_age', 'failed_jobs',
          'backup', 'disk', 'certificate', 'identity')
LIMITS = {'errors': 0.02, 'latency': 0.05, 'database_pool': 0, 'queue_age': 300, 'failed_jobs': 5,
          'backup': 1800, 'disk': 0.15, 'certificate': 14}


def get(url, timeout=5, ca=None):
    context = ssl.create_default_context(cafile=ca) if url.startswith('https') else None
    with urllib.request.urlopen(url, timeout=timeout, context=context) as response:
        return response.read().decode()


def resolve(names):
    """Optional fixed addresses, for hosts whose public name does not resolve locally."""
    original = socket.getaddrinfo
    socket.getaddrinfo = lambda host, *args, **kw: original(names.get(host, host), *args, **kw)


def parse(text):
    metrics = {}
    for line in text.splitlines():
        match = re.fullmatch(r'([a-zA-Z_:][\w:]*)(?:\{(.*)\})? ([^ ]+)(?: \d+)?', line)
        if match:
            labels = dict(re.findall(r'(\w+)="((?:[^"\\]|\\.)*)"', match[2] or ''))
            metrics.setdefault(match[1], []).append((labels, float(match[3])))
    return metrics


def total(metrics, name, keep=lambda labels: True):
    return sum(value for labels, value in metrics.get(name, []) if keep(labels))


def measure(config, previous):
    """Return {check: None when healthy, otherwise a short reason} and the sample for the next run."""
    results, sample = {}, {'time': time.time()}
    limits = LIMITS | config.get('limits', {})
    base = config['management']

    def check(name, probe):
        try:
            results[name] = probe()
        except Exception as failure:  # A check that cannot run is a failed check.
            results[name] = 'check failed: ' + type(failure).__name__

    check('readiness', lambda: None if '"UP"' in get(base + '/actuator/health/readiness') else 'not ready')
    metrics = {}

    def load():
        metrics.update(parse(get(base + '/actuator/prometheus')))
        return None if metrics.get('crm_agent_jobs_waiting') else 'application metrics are missing'
    check('metrics', load)
    if metrics:
        name = 'http_server_requests_seconds'
        api = lambda labels: labels.get('uri', '').startswith('/v1/')
        sample.update(requests=total(metrics, name + '_count', api),
                      errors=total(metrics, name + '_count', lambda l: api(l) and l.get('outcome') == 'SERVER_ERROR'),
                      # The model and voice routes wait on an optional provider, so they are left out of latency.
                      timed=total(metrics, name + '_count', lambda l: api(l) and '/agents' not in l['uri']),
                      quick=total(metrics, name + '_bucket', lambda l: api(l) and '/agents' not in l['uri'] and l.get('le') == '0.5'))
        delta = {key: sample[key] - previous.get(key, 0) for key in ('requests', 'errors', 'timed', 'quick')}
        if previous.get('requests') is None or min(delta.values()) < 0:  # First run, or the application restarted.
            delta = dict.fromkeys(delta, 0)
        # Fewer than 20 requests say little, so a single failure at night does not page anyone.
        results['errors'] = f"{delta['errors']:.0f} of {delta['requests']:.0f} requests failed" \
            if delta['requests'] >= 20 and delta['errors'] / delta['requests'] > limits['errors'] else None
        slow = 1 - delta['quick'] / delta['timed'] if delta['timed'] >= 20 else 0
        results['latency'] = f'{slow:.0%} of requests took over 500 ms' if slow > limits['latency'] else None
        pending = total(metrics, 'hikaricp_connections_pending')
        # One busy moment is normal. Two samples in a row are not.
        sample['pending'] = pending
        results['database_pool'] = f'{pending:.0f} requests are waiting for a connection' \
            if min(pending, previous.get('pending', 0)) > limits['database_pool'] else None
        check('queue_age', lambda: threshold(metrics, 'crm_agent_jobs_oldest_seconds', limits['queue_age'], 'oldest job has waited {:.0f} s'))
        check('failed_jobs', lambda: threshold(metrics, 'crm_agent_jobs_failed_last_hour', limits['failed_jobs'], '{:.0f} jobs failed in the last hour'))
    else:
        for name in ('errors', 'latency', 'database_pool', 'queue_age', 'failed_jobs'):
            results[name] = None  # Covered by the metrics alert.

    def backup():
        # backup.sh check runs on its own timer and writes this file only after every check passes.
        age = time.time() - float(Path(config['backup_marker']).read_text())
        return f'last good backup check was {age / 60:.0f} minutes ago' if age > limits['backup'] else None
    check('backup', backup)

    def disk():
        for path in config['disks']:
            usage = shutil.disk_usage(path)
            if usage.free / usage.total < limits['disk']:
                return f'{path} has {usage.free / usage.total:.0%} free'
    check('disk', disk)

    def certificate():
        for host in config['certificates']:
            name, _, port = host.partition(':')
            context = ssl.create_default_context(cafile=config.get('ca'))
            with socket.create_connection((name, int(port or 443)), timeout=5) as raw:
                with context.wrap_socket(raw, server_hostname=name) as secure:
                    days = (ssl.cert_time_to_seconds(secure.getpeercert()['notAfter']) - time.time()) / 86400
            if days < limits['certificate']:
                return f'{name} expires in {days:.0f} days'
    check('certificate', certificate)
    check('identity', lambda: None if json.loads(get(config['identity'], ca=config.get('ca')))['issuer'] else 'no issuer')
    return results, sample


def threshold(metrics, name, limit, message):
    value = total(metrics, name)
    if value != value:
        return 'no value'
    return message.format(value) if value > limit else None


def main():
    config = json.loads(Path(sys.argv[1]).read_text())
    missing = [name for name in CHECKS if not str(config.get('owners', {}).get(name, '')).strip()]
    if missing:
        sys.exit('Name an owner for: ' + ', '.join(missing))
    resolve(config.get('resolve', {}))
    path = Path(config['state'])
    state = json.loads(path.read_text()) if path.exists() else {}
    results, sample = measure(config, state.get('sample', {}))
    active, now, undelivered = state.get('active', {}), time.time(), False
    for name in CHECKS:
        reason, owner = results.get(name), config['owners'][name]
        known = active.get(name)
        if reason and (not known or now - known['sent'] > 4 * 3600):
            text = f'FIRING {name}: {reason}. Owner: {owner}'
        elif not reason and known:
            text = f'RESOLVED {name}. Owner: {owner}'
        else:
            continue
        print(text)
        # The alert command gets the text as one argument, without a shell.
        if subprocess.run([*config['alert'], text], timeout=30).returncode:
            undelivered = True  # Leave the state unchanged so the next run tries again.
        elif reason:
            active[name] = {'sent': now}
        else:
            del active[name]
    path.with_suffix('.tmp').write_text(json.dumps({'active': active, 'sample': sample}))
    path.with_suffix('.tmp').replace(path)
    if config.get('heartbeat'):
        get(config['heartbeat'])
    print('MONITOR ' + (','.join(name for name in CHECKS if results.get(name)) or 'healthy'))
    if undelivered:
        sys.exit('An alert could not be delivered')


if __name__ == '__main__':
    main()

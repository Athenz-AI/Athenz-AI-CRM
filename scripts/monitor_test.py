"""Each check must fire once, name its owner, repeat only after four hours and resolve."""
import http.server, json, subprocess, sys, tempfile, threading, time
from pathlib import Path

state = dict(ready='UP', count=100, errors=0, quick=100, pending=0, oldest=0, failed=0)


class App(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        s = state
        body = {'/actuator/health/readiness': f'{{"status":"{s["ready"]}"}}', '/id': '{"issuer":"x"}', '/actuator/prometheus': '\n'.join([
            f'http_server_requests_seconds_count{{outcome="SUCCESS",uri="/v1/workspaces/{{id}}/leads"}} {s["count"] - s["errors"]}',
            f'http_server_requests_seconds_count{{outcome="SERVER_ERROR",uri="/v1/workspaces/{{id}}/leads"}} {s["errors"]}',
            f'http_server_requests_seconds_bucket{{outcome="SUCCESS",uri="/v1/workspaces/{{id}}/leads",le="0.5"}} {s["quick"]}',
            f'hikaricp_connections_pending{{pool="p"}} {s["pending"]}', 'crm_agent_jobs_waiting 0.0',
            f'crm_agent_jobs_oldest_seconds {s["oldest"]}', f'crm_agent_jobs_failed_last_hour {s["failed"]}'])}.get(self.path)
        self.send_response(200 if body else 404); self.end_headers(); self.wfile.write((body or '').encode())

    def log_message(self, *args): pass


server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), App)
threading.Thread(target=server.serve_forever, daemon=True).start()
base = f'http://127.0.0.1:{server.server_port}'
with tempfile.TemporaryDirectory() as folder:
    root = Path(folder)
    sink = root / 'alerts'
    (root / 'alert.py').write_text('import sys\nfrom pathlib import Path\np=Path(sys.argv[1])\nif p.with_name("down").exists(): sys.exit(1)\np.open("a").write(sys.argv[2]+"\\n")\n')
    config = dict(management=base, identity=base + '/id', certificates=[], disks=[folder], backup_marker=str(root / 'CHECKED'),
                  state=str(root / 'state.json'), alert=[sys.executable, str(root / 'alert.py'), str(sink)], limits={'disk': 0},
                  owners={k: 'Dana' for k in 'readiness metrics errors latency database_pool queue_age failed_jobs backup disk certificate identity'.split()})

    def run(expect):
        (root / 'c.json').write_text(json.dumps(config))
        if sink.exists(): sink.unlink()
        result = subprocess.run([sys.executable, '-I', str(Path(__file__).with_name('monitor.py')), str(root / 'c.json')], capture_output=True, text=True)
        seen = [line.split(':')[0].rstrip('.').split('. ')[0] for line in sink.read_text().splitlines()] if sink.exists() else []
        assert sorted(seen) == sorted(expect), (seen, expect, result.stdout, result.stderr)
        assert not sink.exists() or all('Owner: Dana' in line for line in sink.read_text().splitlines())
        return result

    marker = root / 'CHECKED'
    marker.write_text(str(time.time()))
    run([])
    state.update(count=200, quick=200); run([])
    state.update(count=300, errors=10, quick=290); run(['FIRING errors', 'FIRING latency'])
    state.update(count=400, quick=390); run(['RESOLVED errors', 'RESOLVED latency'])
    state.update(count=410, errors=15); run([])  # Too few requests to judge.
    state.update(pending=3); run([])
    run(['FIRING database_pool'])
    state.update(pending=0, oldest=900, failed=9); run(['RESOLVED database_pool', 'FIRING queue_age', 'FIRING failed_jobs'])
    run([])  # Still firing, already sent.
    saved = json.loads((root / 'state.json').read_text()); saved['active']['queue_age']['sent'] -= 5 * 3600
    (root / 'state.json').write_text(json.dumps(saved)); run(['FIRING queue_age'])
    state.update(oldest=float('nan'), failed=0); run(['RESOLVED failed_jobs'])
    state.update(oldest=0); marker.write_text('1'); (root / 'down').touch()
    assert run([]).returncode  # The alert command is broken, so nothing may be recorded as sent.
    (root / 'down').unlink(); run(['RESOLVED queue_age', 'FIRING backup'])
    config['limits']['disk'] = 1.1; run(['FIRING disk'])
    config['certificates'] = ['127.0.0.1:1']; config['identity'] = base + '/none'; run(['FIRING certificate', 'FIRING identity'])
    state.update(ready='DOWN'); run(['FIRING readiness'])
    config['management'] = 'http://127.0.0.1:1'; run(['FIRING metrics'])
    config['owners']['disk'] = ' '
    assert 'Name an owner for: disk' in run([]).stderr
print('MONITOR_TEST_PASSED')

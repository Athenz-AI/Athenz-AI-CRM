"""Reject incomplete M0 evidence or accidental inclusion of local secrets."""
import csv
from pathlib import Path
import xml.etree.ElementTree as ET

target = Path('apps/api/target')
reports = Path('apps/web/reports')
for folder, count in [('surefire', 2), ('failsafe', 2)]:
    files = list((target / (folder+'-reports')).glob('TEST-*.xml'))
    if len(files) < count:
        raise SystemExit('Missing '+folder+' XML')
    for file in files:
        info = ET.parse(file).getroot()
        if int(info.attrib['tests']) == 0 or any(int(info.get(k, '0')) for k in ['skipped','errors','failures']):
            raise SystemExit('Review '+str(file))
for name in ['vitest','playwright']:
    suites = ET.parse(reports / (name+'.xml')).getroot()
    if not suites.findall('.//testcase') or any(suites.findall('.//'+k) for k in ['skipped','error','failure']):
        raise SystemExit('Review '+name)
with (target / 'site/jacoco/jacoco.csv').open() as data:
    rows = list(csv.DictReader(data))
for counter, minimum in [('LINE',80), ('BRANCH',75)]:
    covered = sum(int(r[counter+'_COVERED']) for r in rows)
    total = covered + sum(int(r[counter+'_MISSED']) for r in rows)
    print(f'{counter} {covered}/{total} = {100*covered/total:.2f}%')
    if covered*100 < minimum*total:
        raise SystemExit('Insufficient coverage')
secrets = [r.partition('=')[2].encode() for r in Path('.env').read_text().splitlines() if len(r.partition('=')[2]) >= 20]
for file in [*target.glob('*-reports/TEST-*.xml'), *reports.glob('*.xml'), Path('.local/server.log')]:
    content = file.read_bytes()
    if any(secret in content for secret in secrets):
        raise SystemExit('Local credential present in '+str(file))

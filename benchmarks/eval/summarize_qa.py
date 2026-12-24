"""Publish bounded summaries of actual owned-fixture QA observations; never synthesize a result."""
import json
from datetime import datetime
from pathlib import Path

root = Path(__file__).resolve().parents[2]
data = json.loads((root / '.tools/qa-scan-acceptance.json').read_text(encoding='utf-8-sig'))
expiry = json.loads((root / '.tools/qa-scope-expiry.json').read_text(encoding='utf-8-sig'))
runs = []
for run in data['runs']:
    attempts = []
    for row in run['coverage']['qaMeasurements']:
        attempts.append({'attempt': row['attempt'], 'artifactId': row['artifact_id'], 'artifactHash': row['artifact_hash'], **row['evidence']})
    runs.append({'scanId': run['scanId'], 'status': run['state'], 'findingCount': run['findingCount'],
                 'regressionHash': run['regressionHash'], 'artifacts': run['artifacts'], 'attempts': attempts})
report = {'timestamp': datetime.now().astimezone().isoformat(), 'sourceCommit': data['sourceCommit'], 'imageId': data['imageId'],
          'runs': runs, 'boundarySamples': data['boundaries'], 'cancellation': data['cancel'], 'scopeExpiry': expiry,
          'profileEscalationDenied': data['profileEscalationDenied'], 'extraUrlDenied': data['extraUrlDenied'],
          'limitations': ['Owned correct synthetic fixture only; passing experiments do not establish absence of defects.',
                         'Five-second, two-VU local load; not an enterprise or production SLO benchmark.',
                         'JaCoCo/PIT scope is SeatLedger only. PIT runs in the image build, not each runtime attempt.',
                         'Explicit QA client spans only; no complete server/k6/distributed tracing claim.',
                         'Trusted Docker boundary; hardened arbitrary-code isolation and independent review remain unfinished.']}
compatibility = {}
for name, filename in [('runtime', 'runtime-acceptance.json'), ('web', 'web-acceptance.json')]:
    source = json.loads((root / '.tools' / filename).read_text(encoding='utf-8-sig'))
    compatibility[name] = {'manifest': source['manifest'], 'cancellation': source['cancellation'],
                           'runs': [{'scanId': item['scanId'], 'status': item['status'],
                                     'configurationFingerprint': item['configurationFingerprint'], 'manifestHash': item['manifestHash'],
                                     'regressionHash': item['regression']['plan_hash']} for item in source['runs']]}
report['priorMilestoneCompatibility'] = compatibility
(root / 'benchmarks/results/qa-2026-12-25.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')

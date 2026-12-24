import json
from pathlib import Path
root=Path(__file__).resolve().parents[2]
data=json.loads((root/'.tools/web-acceptance.json').read_text(encoding='utf-8-sig'))
runs=[]
for run in data['runs']:
    attempts=[]
    for item in run['attempts']:
        evidence=item['evidence']; observed=evidence['observation']
        summary={'attempt':item['attempt'],'milliseconds':evidence.get('milliseconds'),'toolOutputHash':evidence['toolOutputHash'],'adapter':observed.get('adapter')}
        if item['attempt'].startswith('WEB_'):
            summary.update(navigation=observed['navigation'],accessibility={'totalViolations':observed['accessibility']['totalViolations'],'ruleIds':[rule['id'] for rule in observed['accessibility']['violations']]},passive={'unauthorized':observed['passive']['unauthorized'],'redirect':observed['passive']['redirect']},browserScopeProbeBlocked=observed['network']['scopeProbeBlocked'],screenshot=observed['screenshot'],axeVersion=observed['axeVersion'],chromiumVersion=observed['chromiumVersion'])
        elif item['attempt'].startswith('SCHEMA_'):
            summary.update(verdict=observed['verdict'],schemaHash=observed['schemaHash'],actualBody=observed['actualBody'])
        else:
            summary.update(componentCount=observed['componentCount'],database=observed['database'],totalAdvisoryMatches=observed['totalAdvisoryMatches'],advisories=[{'id':v.get('VulnerabilityID'),'package':v.get('PkgName'),'version':v.get('InstalledVersion'),'severity':v.get('Severity'),'primaryUrl':v.get('PrimaryURL')} for v in observed['vulnerabilities']])
        attempts.append(summary)
    findings=[{'rule':f['evidence']['issue']['rule'],'status':f['evidence']['issue']['status'],'verificationMethod':f['evidence']['issue']['verificationMethod'],'scope':f['evidence']['scope']} for f in run['findings']]
    runs.append({'scanId':run['scanId'],'status':run['status'],'configurationFingerprint':run['configurationFingerprint'],'manifestHash':run['manifestHash'],'findings':findings,'attempts':attempts,'artifacts':run['artifacts'],'regressionHash':run['regression']['plan_hash']})
report={'timestamp':data['timestamp'],'manifest':data['manifest'],'runs':runs,'boundarySamples':data['boundarySamples'],'cancellation':data['cancellation'],'limitations':data['limitations']}
(root/'benchmarks/results/web-2026-12-25.json').write_text(json.dumps(report,indent=2)+'\n')

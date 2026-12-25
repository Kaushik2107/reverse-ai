"""Summarize actual bounded source indexing benchmarks, preserving limitations."""
import json
import argparse
from datetime import datetime
from pathlib import Path

root=Path(__file__).resolve().parents[2]
parser=argparse.ArgumentParser()
parser.add_argument('--output',default='benchmarks/results/scale-2026-12-25.json')
arguments=parser.parse_args()
sizes=[]
for count in (1000,10000,50000):
    source=json.loads((root/f'.tools/scale-{count}.json').read_text(encoding='utf-8-sig'))
    assert source['files']==count and source['targetExecution'] is False
    for run in source['runs']:
        metrics=json.loads(run['indexMetrics'])
        run['indexMetrics']={key:({'count':value['count'],'truncated':value['truncated']} if isinstance(value,dict) and 'paths' in value else value) for key,value in metrics.items()}
    sizes.append(source)
report={'timestamp':datetime.now().astimezone().isoformat(),'benchmarks':sizes,
        'method':'Packed owned Git source, PostgreSQL file/chunk/graph index; full, 1% changes plus add/delete/rename, fresh reindex; real manifest and evidence equality assertions.',
        'limits':['512 MiB Java heap; no target builds/scripts executed on the host.',
                  'RSS is benchmark-JVM lifetime high-water, not an isolated per-run peak.',
                  'pg_database_size measures allocated disposable test database including dead tuples, not isolated tenant live bytes.',
                  'Same JVM/JIT for each size; compare incremental with the warm fresh reindex, not only the initial full run.',
                  'Java source indexing benchmark; not a 50k-file embedding or production retrieval/load benchmark.',
                  'Imports are statically resolved only where unique; impact depth four and returned paths bounded.']}
(root/arguments.output).write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')

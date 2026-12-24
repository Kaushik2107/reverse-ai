# Reproducible benchmark results

static-2026-12-24.json is an actual API/Temporal/PostgreSQL run of scripts/test-static-benchmark.ps1 against the synthetic source snapshots defined in benchmarks/ground-truth/static.json. Four seeded cases matched and four clean controls produced no findings. Precision/recall are 1.0 on this tiny labeled set only; two literal-rule families are supported. This does not measure general Java defect recall, runtime reachability or enterprise scale. RSS/CPU were not measured.

The report records exact source commits, manifest hashes, scan IDs, analyzer versions, wall times and scanner Git/dirty state. It was run on Windows with Java 23 and the development Docker Compose profile. Fixtures are parsed as Git data; no target code or hooks run on the host. Ground truth is evaluator-only and outside the approved fixture root.

The first benchmark evaluator used an incorrect rule ID for negative array size; that failed run is not this result. After aligning the label to the preexisting analyzer contract, a fresh complete benchmark passed. No detector was tuned or altered to match these fixtures.

## Retrieval benchmark scope

The initial measured run indexed 24 chunks from 24 files (12 expected functions plus 12 decoys). Hybrid achieved Recall@5=1 and MRR=1 over 12 semantic queries, with p50/p95 293/604 ms. Lexical AND-term matching returned no expected spans for these natural-language paraphrases. This selected synthetic set is not a broad lexical-versus-vector superiority claim. The following ablation run adds explicit vector-only and graph-disabled modes and validates method and exact line span, not merely filename. Graph augmentation contributes declaration context; it does not rerank candidates, so equal hybrid ranking with/without graph is expected and disclosed.

runtime-2026-12-25.json records two actual controlled runtime scans with matching regression hashes, two reproductions and a clean control per scan, container boundary samples, and actual running cancellation/cleanup. The documented quantity oracle is separate from the observed verdict. These results apply only to the pinned owned synthetic fixture/image; no arbitrary-code isolation or general application correctness claim follows.

web-2026-12-25.json is derived from two actual owned-fixture browser/schema/advisory runs. Each produced five verified contract/DOM-rule findings and 28 separately suspected dependency matches, with matching replay hashes. Tool/database versions, real durations, screenshot hashes, scope denials and resource configuration samples are recorded. The separate expiry result proves a live synthetic grant expiry stopped execution without confirming a finding. The runtime-compatibility report reruns M3 after shared-driver/dependency changes. These are bounded local fixture measurements, not production coverage or a general live scanner.

'use client';
import {useEffect,useRef,useState} from 'react';
type Project={id:string;name:string;modelDataConsent:string};
type Scan={id:string;status:string;manifest_hash:string|null;error_code?:string|null;project_id?:string;scope_grant_id?:string;created_at?:string;deadline_at?:string};
type Finding={id:string;evidence:Evidence};
type Evidence={path?:string;commit:string;issue:{rule:string;startLine?:number;expected:string;actual:string;verificationMethod:string;status?:string};limitations:string;observations?:{first?:{screenshot?:{artifactId?:string}}}};
type QaMeasurement={attempt:string;artifact_id:string;artifact_hash:string;evidence:{contractMet:boolean;coverage:{scope:string[];counters:Record<string,{covered:number;missed:number;total:number;denominatorStatus:string}>};load:{requests:number;p95Milliseconds:number;p95ObjectiveMilliseconds:number;objectiveMet:boolean};mutations:{total:number;detected:number;statuses:Record<string,number>};traces:{spanCount:number;scope:string};concurrency:{requests:number;remainingAvailable:number;invariantMet:boolean};resilience:{timeoutObserved:boolean;recoveryMilliseconds:number;recoveryObjectiveMet:boolean}}};
type PathSample={count:number;paths:string[];truncated:boolean};
type IndexEvidence={base_scan_id:string|null;analyzed_files:number;reused_files:number;persisted_files:number;total_files:number;completed:boolean;evidence:{added?:PathSample;changed?:PathSample;deleted?:PathSample;affected?:PathSample;dependencyScope?:string}};
export default function Console() {
  const [authorization,setAuthorization]=useState(''),[csrf,setCsrf]=useState(''),[projects,setProjects]=useState<Project[]>([]),[project,setProject]=useState('');
  const [scan,setScan]=useState<Scan|null>(null),[findings,setFindings]=useState<Finding[]>([]),[error,setError]=useState('');
  const [retrieval,setRetrieval]=useState<{mode:string;commit:string;gap:string;results:{id:string;path:string;start_line:number;end_line:number;content:string}[]}|null>(null);
  const [plan,setPlan]=useState<{id:string;executionStatus?:string;plan?:unknown}|null>(null);
  const [execution,setExecution]=useState<unknown>(null);
  const [measurements,setMeasurements]=useState<QaMeasurement[]|null>(null);
  const [indexing,setIndexing]=useState<IndexEvidence[]|null>(null);
  const [history,setHistory]=useState<Scan[]|null>(null),[operations,setOperations]=useState<unknown>(null);
  const [purgeConsent,setPurgeConsent]=useState(false),[deletion,setDeletion]=useState<{id:string;state:string;error_code?:string|null}|null>(null);
  const [preview,setPreview]=useState<string|null>(null);const sessionGeneration=useRef(0);
  useEffect(()=>()=>{if(preview)URL.revokeObjectURL(preview);},[preview]);
  async function showArtifact(artifact:string){
    if(!scan)return;const generation=sessionGeneration.current;
    try{
      const response=await fetch(`/api/backend/scans/${scan.id}/artifacts/${artifact}`,{headers:{Authorization:authorization},cache:'no-store'});
      if(!response.ok||!response.headers.get('content-type')?.startsWith('image/png'))throw new Error('Artifact unavailable');
      const blob=await response.blob();if(blob.size>24576||generation!==sessionGeneration.current)return;
      setPreview(URL.createObjectURL(blob));
    }catch{setError('Screenshot unavailable or access denied.');}
  }
  async function downloadQaEvidence(row:QaMeasurement){
    if(!scan)return;const generation=sessionGeneration.current;
    try{
      const response=await fetch(`/api/backend/scans/${scan.id}/artifacts/${row.artifact_id}`,{headers:{Authorization:authorization},cache:'no-store'});
      if(!response.ok||!response.headers.get('content-type')?.startsWith('application/json'))throw new Error('Artifact unavailable');
      const bytes=await response.arrayBuffer();if(bytes.byteLength>1048576)throw new Error('Artifact too large');
      const hash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),value=>value.toString(16).padStart(2,'0')).join('');
      if(hash!==row.artifact_hash)throw new Error('Artifact integrity mismatch');
      if(generation!==sessionGeneration.current)return;
      const url=URL.createObjectURL(new Blob([bytes],{type:'application/json'}));const anchor=document.createElement('a');anchor.href=url;anchor.download=`${row.attempt}-evidence.json`;anchor.click();URL.revokeObjectURL(url);
    }catch{setError('QA artifact unavailable, integrity check failed or access denied.');}
  }
  async function api(path:string,body?:unknown,key?:string,auth=authorization,token=csrf) {
    const generation=sessionGeneration.current;
    const response=await fetch(`/api/backend/${path}`,{method:body===undefined?'GET':'POST',headers:{Authorization:auth,'Content-Type':'application/json','X-CSRF-TOKEN':token,...(key?{'Idempotency-Key':key}:{})},body:body===undefined?undefined:JSON.stringify(body)});
    if(!response.ok) throw new Error(`Request failed (${response.status})`);
    const value=await response.json();if(generation!==sessionGeneration.current)throw new Error('STALE_SESSION');return value;
  }
  function chooseProject(id:string){sessionGeneration.current++;setProject(id);setScan(null);setFindings([]);setHistory(null);setIndexing(null);setMeasurements(null);setPreview(null);setRetrieval(null);setPlan(null);setExecution(null);setPurgeConsent(false);setDeletion(null);setError('');}
  async function loadHistory(older=false){if(!project)return;try{const cursor=older&&history?.length?`?cursor=${history[history.length-1].id}`:'';const rows:Scan[]=await api(`projects/${project}/scans${cursor}`);setHistory(older?[...(history??[]),...rows]:rows);}catch{setError('Scan history unavailable.');}}
  async function openScan(row:Scan){sessionGeneration.current++;setFindings([]);setPurgeConsent(false);setIndexing(null);setMeasurements(null);setPreview(null);setRetrieval(null);setPlan(null);setExecution(null);setScan(row);try{setFindings(await api(`scans/${row.id}/findings`));}catch{setError('Scan evidence unavailable.');}}
  async function loadIndexing(){if(!scan)return;const generation=sessionGeneration.current;try{const report=await api(`scans/${scan.id}/coverage`);if(generation===sessionGeneration.current)setIndexing(report.indexing);}catch{setError('Source indexing evidence unavailable.');}}
  async function login(event:React.FormEvent<HTMLFormElement>) {
    event.preventDefault();setError('');const form=new FormData(event.currentTarget);
    sessionGeneration.current++;
    const auth='Basic '+btoa(`${form.get('username')}:${form.get('password')}`);
    try {const session=await api('session',undefined,undefined,auth,'');sessionGeneration.current++;setAuthorization(auth);setCsrf(session.csrf.token);setProjects(await api('projects',undefined,undefined,auth,session.csrf.token));}
    catch {setError('Sign-in failed. Check operator credentials and backend availability.');}
  }
  useEffect(()=>{
    if(!scan || ['COMPLETED','PARTIAL','CANCELLED','FAILED'].includes(scan.status)) return;
    const generation=sessionGeneration.current;
    const timer=setInterval(()=>{if(generation!==sessionGeneration.current)return;api(`scans/${scan.id}`).then(async (next:Scan)=>{if(generation!==sessionGeneration.current)return;setScan(next);const rows=await api(`scans/${next.id}/findings`);if(generation===sessionGeneration.current)setFindings(rows);}).catch(()=>{if(generation===sessionGeneration.current)setError('Connection interrupted; retrying.');});},1500);
    return ()=>clearInterval(timer);
  // Credentials remain in this tab's memory only.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  },[scan?.id,scan?.status,authorization,csrf]);
  return <section><h2>Scan console</h2>{error&&<p role="alert">{error}</p>}
    {!authorization?<form onSubmit={login}><label>Username <input name="username" autoComplete="username" required/></label><label>Password <input name="password" type="password" autoComplete="current-password" required/></label><button>Sign in</button></form>:<>
      <button onClick={()=>{chooseProject('');setOperations(null);setAuthorization('');setCsrf('');setProjects([]);}}>Sign out of this tab</button>
      <button onClick={async()=>{try{setOperations(await api('operations'));}catch{setError('Operations require administrative access and backend availability.');}}}>View operations and release gates</button>
      <button onClick={async()=>{try{setOperations(await api('audit?limit=20'));}catch{setError('Audit records require administrative access.');}}}>View recent audit records</button>
      {operations!==null&&<details open><summary>Tenant operations and audit evidence</summary><pre>{JSON.stringify(operations,null,2)}</pre></details>}
      {deletion&&<section aria-label="Evidence purge status"><p>Purge {deletion.id}: {deletion.state}</p>{deletion.error_code&&<p>{deletion.error_code}</p>}<button onClick={async()=>{try{setDeletion(await api(`retention/${deletion.id}`));}catch{setError('Purge status unavailable.');}}}>Refresh purge status</button></section>}
      <form onSubmit={async e=>{e.preventDefault();setError('');const form=new FormData(e.currentTarget);try{const p=await api('projects',{name:form.get('name'),modelDataConsent:form.get('consent')?'EXTERNAL_ALLOWED':'LOCAL_ONLY'},crypto.randomUUID());setProjects([...projects,p]);chooseProject(p.id);}catch{setError('Project creation failed.');}}}>
        <label>Project name <input name="name" maxLength={120} required/></label><label><input name="consent" type="checkbox"/> Allow external AI analysis of this project&apos;s masked source context</label><button>Create project</button>
      </form>
      <form onSubmit={async e=>{e.preventDefault();setError('');const form=new FormData(e.currentTarget);if(['web','runtime','qa'].filter(name=>form.get(name)).length>1){setError('Choose one execution profile for this scan.');return;}const profile=form.get('qa')?'TRUSTED_QA':form.get('web')?'TRUSTED_WEB':(form.get('runtime')?'TRUSTED_FIXTURE':'STATIC_ONLY');try{const grant=await api(`projects/${project}/scope-grants`,{fixture:form.get('fixture'),commit:form.get('commit'),executionProfile:profile});const next=await api(`projects/${project}/scans`,{scopeGrantId:grant.id,profile},crypto.randomUUID());sessionGeneration.current++;setFindings([]);setPreview(null);setIndexing(null);setMeasurements(null);setRetrieval(null);setPlan(null);setExecution(null);setPurgeConsent(false);setDeletion(null);setScan(next);}catch{setError('Scan could not start. Confirm approved fixture, exact commit and Temporal availability.');}}}>
        <label>Project <select value={project} onChange={e=>chooseProject(e.target.value)} required><option value="">Choose project</option>{projects.map(p=><option key={p.id} value={p.id}>{p.name}</option>)}</select></label>
        <label>Approved fixture name <input name="fixture" pattern="[A-Za-z0-9_-]{1,100}" required/></label>
        <label>Exact commit SHA <input name="commit" pattern="[0-9a-f]{40}" required/></label>
        <label><input type="checkbox" name="runtime"/> Authorize bundled trusted-fixture runtime (requires operator setup)</label><label><input type="checkbox" name="web"/> Authorize extended owned-fixture browser, schema and advisory QA</label><label><input type="checkbox" name="qa"/> Authorize owned QA fixture concurrency, load and recovery measurements</label><button disabled={!project}>Start scan</button>
      </form>
      <button disabled={!project} onClick={()=>loadHistory()}>Load scan history</button>
      {history!==null&&<section aria-label="Scan history"><h3>Scan history</h3>{history.length===0&&<p>No stored scans in this project.</p>}<ul>{history.map(row=><li key={row.id}><span>{row.created_at} · {row.status} </span><button onClick={()=>openScan(row)}>Open scan {row.id}</button></li>)}</ul>{history.length>=50&&<button onClick={()=>loadHistory(true)}>Load older scans</button>}</section>}
      {scan&&<section aria-live="polite"><h3>Scan {scan.id}</h3><p>Status: {scan.status}</p>{scan.error_code&&<p role="alert">Scan could not finish: {scan.error_code}</p>}{scan.manifest_hash&&<p>Manifest: <code>{scan.manifest_hash}</code></p>}
        {scan.deadline_at&&<p>Execution deadline: {scan.deadline_at}</p>}
        <button disabled={!scan.project_id||!scan.scope_grant_id} onClick={async()=>{try{await api(`projects/${scan.project_id}/scope-grants/${scan.scope_grant_id}/revoke`,{});setError('Execution authorization revoked; active work will cancel and clean up.');}catch{setError('Authorization revocation failed.');}}}>Revoke this execution authorization</button>
        {['COMPLETED','PARTIAL','FAILED','CANCELLED'].includes(scan.status)&&<section aria-label="Purge derived evidence"><p>Purging removes the stored scan, derived evidence and associated workflow history. Completion is tracked separately.</p><label><input type="checkbox" checked={purgeConsent} onChange={event=>setPurgeConsent(event.target.checked)}/> Permanently purge this scan&apos;s derived evidence</label><button disabled={!purgeConsent} onClick={async()=>{try{const job=await api(`scans/${scan.id}/retention`,{});chooseProject(project);setDeletion(job);}catch{setError('Purge request failed. Check administrative access and active investigations.');}}}>Purge derived scan evidence</button></section>}
        <button onClick={loadIndexing}>Load source indexing evidence</button>
        {indexing!==null&&<section aria-label="Source indexing evidence"><h3>Source indexing evidence</h3>{indexing.length===0&&<p>No index progress recorded.</p>}{indexing.map((row,index)=><article key={index}><p>Persisted files: {row.persisted_files}/{row.total_files}; analyzed: {row.analyzed_files}; reused: {row.reused_files}.</p><p>Snapshot index: {row.completed?'COMPLETE':'IN PROGRESS OR INCOMPLETE'}</p>{row.completed&&<><p>{row.evidence.dependencyScope}</p>{(['added','changed','deleted','affected'] as const).map(kind=>{const sample=row.evidence[kind];return sample&&<details key={kind}><summary>{kind}: {sample.count}{sample.truncated?' (path list truncated)':''}</summary><pre>{sample.paths.join('\n')}</pre></details>;})}</>}</article>)}</section>}
        {scan.status==='PARTIAL'&&<p role="alert">Some source or execution steps were incomplete. Available evidence covers only the recorded portion; inspect the error code and coverage gaps.</p>}
        {!['COMPLETED','PARTIAL','FAILED','CANCELLED'].includes(scan.status)&&<button onClick={async()=>{try{setScan(await api(`scans/${scan.id}/cancel`,{},crypto.randomUUID()));}catch{setError('Cancellation request failed.');}}}>Cancel scan</button>}
        <button onClick={async()=>{try{const report=await api(`scans/${scan.id}/export`);const url=URL.createObjectURL(new Blob([JSON.stringify(report,null,2)],{type:'application/json'}));const a=document.createElement('a');a.href=url;a.download=`scan-${scan.id}.json`;a.click();URL.revokeObjectURL(url);}catch{setError('Export failed.');}}}>Export JSON</button>
        <button onClick={async()=>{const generation=sessionGeneration.current;try{const report=await api(`scans/${scan.id}/coverage`);if(generation===sessionGeneration.current)setMeasurements(report.qaMeasurements);}catch{setError('Measured QA evidence unavailable.');}}}>Load measured QA evidence</button>
        {measurements!==null&&<section aria-label="Measured QA evidence"><h3>Measured QA evidence</h3>{measurements.length===0&&<p>No completed instrumented QA attempts are recorded.</p>}{measurements.map(row=><article key={row.attempt}><h4>{row.attempt}</h4><p>Experiment contract: {row.evidence.contractMet?'MET':'NOT MET'}. This does not establish absence of defects.</p><p>Concurrent requests: {row.evidence.concurrency.requests}; remaining seats: {row.evidence.concurrency.remainingAvailable}; invariant: {row.evidence.concurrency.invariantMet?'MET':'NOT MET'}.</p><p>Load requests: {row.evidence.load.requests}; measured p95: {row.evidence.load.p95Milliseconds.toFixed(2)} ms; declared objective: below {row.evidence.load.p95ObjectiveMilliseconds} ms.</p><p>Injected-latency timeout observed: {row.evidence.resilience.timeoutObserved?'YES':'NO'}; measured recovery: {row.evidence.resilience.recoveryMilliseconds.toFixed(2)} ms.</p><p>Instrumented scope: {row.evidence.coverage.scope.join(', ')}</p><table><caption>Actual JaCoCo counters</caption><thead><tr><th>Counter</th><th>Covered</th><th>Total</th></tr></thead><tbody>{Object.entries(row.evidence.coverage.counters).map(([kind,counter])=><tr key={kind}><th>{kind}</th><td>{counter.covered}</td><td>{counter.total===0?'Not applicable':counter.total}</td></tr>)}</tbody></table><p>PIT mutations: {row.evidence.mutations.total}; detected: {row.evidence.mutations.detected}. Statuses: {JSON.stringify(row.evidence.mutations.statuses)}. Mutation outcomes are not verified defects.</p><p>Trace spans: {row.evidence.traces.spanCount}; {row.evidence.traces.scope}.</p><p>Raw artifact hash: <code>{row.artifact_hash}</code></p><button onClick={()=>downloadQaEvidence(row)}>Download {row.attempt} evidence</button></article>)}</section>}
        <h3>Findings ({findings.length})</h3>{findings.length===0&&<p>No findings returned for this scan.</p>}
        {findings.map(f=>{const data=f.evidence;return <article key={f.id}><h4>{data.issue.rule}</h4><p>{data.path?`${data.path}:${data.issue.startLine??"unknown"}`:"Pinned runtime fixture"} · {data.issue.verificationMethod}</p><p>Commit: <code>{data.commit}</code></p><p>Finding status: {data.issue.status??"NOT_RECORDED"}</p><p>Expected: {data.issue.expected}</p><p>Actual: {data.issue.actual}</p><p>{data.limitations}</p>{data.observations?.first?.screenshot?.artifactId&&<button onClick={()=>showArtifact(data.observations!.first!.screenshot!.artifactId!)}>View browser evidence</button>}</article>;})}
        {preview&&<figure><img src={preview} alt="Captured owned fixture browser state" width={640}/><figcaption>Actual captured fixture state; access is scoped to this scan.</figcaption></figure>}
        {['COMPLETED','PARTIAL'].includes(scan.status)&&<section aria-labelledby="knowledge"><h3 id="knowledge">Source knowledge</h3>
          <form onSubmit={async e=>{e.preventDefault();setError('');const data=new FormData(e.currentTarget);try{setRetrieval(await api(`scans/${scan.id}/retrieve?query=${encodeURIComponent(String(data.get('query')))}&hybrid=${data.get('hybrid')?'true':'false'}`));}catch{setError('Retrieval unavailable. Hybrid mode requires the local BGE-M3 model and indexed vectors.');}}}>
            <label>Source query <input name="query" maxLength={1000} required/></label><label><input type="checkbox" name="hybrid"/> Use local hybrid retrieval</label><button>Retrieve evidence</button>
          </form>
          <button onClick={async()=>{try{const result=await api(`scans/${scan.id}/vectors?limit=20`,{});setError(`Processed ${result.indexed} chunks locally; ${result.remaining} remain for this model. No cloud embeddings used.`);}catch{setError('Local vector indexing unavailable. Check BGE-M3 and pgvector readiness.');}}}>Index up to 20 local embeddings</button>
          {retrieval&&<div><p>Mode: {retrieval.mode}</p>{retrieval.gap&&<p>{retrieval.gap}</p>}<p>Commit: <code>{retrieval.commit}</code></p>{retrieval.results.length===0&&<p>No matching source evidence.</p>}{retrieval.results.map(row=><article key={row.id}><h4>{row.path}:{row.start_line}–{row.end_line}</h4><pre>{row.content}</pre></article>)}</div>}
          <h3>Bounded AI investigation</h3><p>Requires explicit project consent. A plan is a hypothesis; only deterministic observations can verify a finding.</p>
          <form onSubmit={async e=>{e.preventDefault();setError('');const data=new FormData(e.currentTarget);try{setPlan(await api(`scans/${scan.id}/agent-plan`,{query:data.get('query'),retrievalMode:data.get('hybrid')?'HYBRID':'LEXICAL'}));setExecution(null);}catch{setError('AI planning unavailable: check project consent, provider quota and matching source evidence.');}}}>
            <label>Investigation query <input name="query" maxLength={1000} required/></label><label><input type="checkbox" name="hybrid"/> Ground plan with local hybrid retrieval</label><button>Propose validated plan</button>
          </form>
          {plan&&<article><h4>Plan {plan.id}</h4><pre>{JSON.stringify(plan.plan,null,2)}</pre><button onClick={async()=>{try{setExecution(await api(`scans/${scan.id}/agent-plan/${plan.id}/execute`,{},crypto.randomUUID()));}catch{setError('Plan execution unavailable.');}}}>Execute allowlisted tasks</button><button onClick={async()=>{try{setExecution(await api(`scans/${scan.id}/agent-plan/${plan.id}`));}catch{setError('Unable to refresh plan status.');}}}>Refresh task evidence</button>{execution!==null&&<pre>{JSON.stringify(execution,null,2)}</pre>}</article>}
        </section>}
      </section>}
    </>}
    <p>Only operator-approved local fixtures are accepted. Runtime execution requires the bundled pinned image and an explicit trusted-fixture grant. Browser/schema/advisory QA and concurrency/load/recovery QA each require their own approved fixture profile and pinned tools. General live URLs and production load testing remain unavailable. Hybrid retrieval requires local model readiness; AI plans require consent and provider quota.</p>
  </section>;
}

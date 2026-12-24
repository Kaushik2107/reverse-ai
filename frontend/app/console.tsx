'use client';
import {useEffect,useRef,useState} from 'react';
type Project={id:string;name:string;modelDataConsent:string};
type Scan={id:string;status:string;manifest_hash:string|null;error_code?:string|null};
type Finding={id:string;evidence:Evidence};
type Evidence={path?:string;commit:string;issue:{rule:string;startLine?:number;expected:string;actual:string;verificationMethod:string;status?:string};limitations:string;observations?:{first?:{screenshot?:{artifactId?:string}}}};
export default function Console() {
  const [authorization,setAuthorization]=useState(''),[csrf,setCsrf]=useState(''),[projects,setProjects]=useState<Project[]>([]),[project,setProject]=useState('');
  const [scan,setScan]=useState<Scan|null>(null),[findings,setFindings]=useState<Finding[]>([]),[error,setError]=useState('');
  const [retrieval,setRetrieval]=useState<{mode:string;commit:string;gap:string;results:{id:string;path:string;start_line:number;end_line:number;content:string}[]}|null>(null);
  const [plan,setPlan]=useState<{id:string;executionStatus?:string;plan?:unknown}|null>(null);
  const [execution,setExecution]=useState<unknown>(null);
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
  async function api(path:string,body?:unknown,key?:string,auth=authorization,token=csrf) {
    const response=await fetch(`/api/backend/${path}`,{method:body===undefined?'GET':'POST',headers:{Authorization:auth,'Content-Type':'application/json','X-CSRF-TOKEN':token,...(key?{'Idempotency-Key':key}:{})},body:body===undefined?undefined:JSON.stringify(body)});
    if(!response.ok) throw new Error(`Request failed (${response.status})`);
    return response.json();
  }
  async function login(event:React.FormEvent<HTMLFormElement>) {
    event.preventDefault();setError('');const form=new FormData(event.currentTarget);
    const auth='Basic '+btoa(`${form.get('username')}:${form.get('password')}`);
    try {const session=await api('session',undefined,undefined,auth,'');sessionGeneration.current++;setAuthorization(auth);setCsrf(session.csrf.token);setProjects(await api('projects',undefined,undefined,auth,session.csrf.token));}
    catch {setError('Sign-in failed. Check operator credentials and backend availability.');}
  }
  useEffect(()=>{
    if(!scan || ['COMPLETED','PARTIAL','CANCELLED','FAILED'].includes(scan.status)) return;
    const timer=setInterval(()=>{api(`scans/${scan.id}`).then(async (next:Scan)=>{setScan(next);setFindings(await api(`scans/${next.id}/findings`));}).catch(()=>setError('Connection interrupted; retrying.'));},1500);
    return ()=>clearInterval(timer);
  // Credentials remain in this tab's memory only.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  },[scan?.id,scan?.status,authorization,csrf]);
  return <section><h2>Scan console</h2>{error&&<p role="alert">{error}</p>}
    {!authorization?<form onSubmit={login}><label>Username <input name="username" autoComplete="username" required/></label><label>Password <input name="password" type="password" autoComplete="current-password" required/></label><button>Sign in</button></form>:<>
      <button onClick={()=>{sessionGeneration.current++;setPreview(null);setAuthorization('');setCsrf('');setProjects([]);setScan(null);setFindings([]);}}>Sign out of this tab</button>
      <form onSubmit={async e=>{e.preventDefault();setError('');const form=new FormData(e.currentTarget);try{const p=await api('projects',{name:form.get('name'),modelDataConsent:form.get('consent')?'EXTERNAL_ALLOWED':'LOCAL_ONLY'},crypto.randomUUID());setProjects([...projects,p]);setProject(p.id);}catch{setError('Project creation failed.');}}}>
        <label>Project name <input name="name" maxLength={120} required/></label><label><input name="consent" type="checkbox"/> Allow external AI analysis of this project&apos;s masked source context</label><button>Create project</button>
      </form>
      <form onSubmit={async e=>{e.preventDefault();setError('');const form=new FormData(e.currentTarget);try{const grant=await api(`projects/${project}/scope-grants`,{fixture:form.get('fixture'),commit:form.get('commit'),executionProfile:form.get('web')?'TRUSTED_WEB':(form.get('runtime')?'TRUSTED_FIXTURE':'STATIC_ONLY')});const next=await api(`projects/${project}/scans`,{scopeGrantId:grant.id,profile:form.get('web')?'TRUSTED_WEB':(form.get('runtime')?'TRUSTED_FIXTURE':'STATIC_ONLY')},crypto.randomUUID());setFindings([]);setPreview(null);setRetrieval(null);setPlan(null);setExecution(null);setScan(next);}catch{setError('Scan could not start. Confirm approved fixture, exact commit and Temporal availability.');}}}>
        <label>Project <select value={project} onChange={e=>setProject(e.target.value)} required><option value="">Choose project</option>{projects.map(p=><option key={p.id} value={p.id}>{p.name}</option>)}</select></label>
        <label>Approved fixture name <input name="fixture" pattern="[A-Za-z0-9_-]{1,100}" required/></label>
        <label>Exact commit SHA <input name="commit" pattern="[0-9a-f]{40}" required/></label>
        <label><input type="checkbox" name="runtime"/> Authorize bundled trusted-fixture runtime (requires operator setup)</label><label><input type="checkbox" name="web"/> Authorize extended owned-fixture browser, schema and advisory QA</label><button disabled={!project}>Start scan</button>
      </form>
      {scan&&<section aria-live="polite"><h3>Scan {scan.id}</h3><p>Status: {scan.status}</p>{scan.error_code&&<p role="alert">Scan could not finish: {scan.error_code}</p>}{scan.manifest_hash&&<p>Manifest: <code>{scan.manifest_hash}</code></p>}
        {scan.status==='PARTIAL'&&<p role="alert">Some source files could not be parsed. Available evidence covers the supported portion only.</p>}
        {!['COMPLETED','PARTIAL','FAILED','CANCELLED'].includes(scan.status)&&<button onClick={async()=>{try{setScan(await api(`scans/${scan.id}/cancel`,{},crypto.randomUUID()));}catch{setError('Cancellation request failed.');}}}>Cancel scan</button>}
        <button onClick={async()=>{try{const report=await api(`scans/${scan.id}/export`);const url=URL.createObjectURL(new Blob([JSON.stringify(report,null,2)],{type:'application/json'}));const a=document.createElement('a');a.href=url;a.download=`scan-${scan.id}.json`;a.click();URL.revokeObjectURL(url);}catch{setError('Export failed.');}}}>Export JSON</button>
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
    <p>Only operator-approved local fixtures are accepted. Runtime execution requires the bundled pinned image and an explicit trusted-fixture grant. Extended browser/schema/advisory QA requires a separate owned-fixture grant and pinned tools. General live URLs and performance capabilities remain unavailable. Hybrid retrieval requires local model readiness; AI plans require consent and provider quota.</p>
  </section>;
}

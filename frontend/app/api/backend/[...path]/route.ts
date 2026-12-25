import type { NextRequest } from 'next/server';
const allowed = /^(session|operations|audit|retention\/[0-9a-f-]+|findings\/[0-9a-f-]+|models\/(?:status|diagnostic)|projects(?:\/[0-9a-f-]+(?:\/(?:scope-grants(?:\/[0-9a-f-]+\/revoke)?|scans|capabilities))?)?|scans\/[0-9a-f-]+(?:\/(?:cancel|retention|files|findings|export|events|retrieve|vectors|graph|coverage|runtime-regression|artifacts\/[0-9a-f-]+|agent-plan(?:\/[0-9a-f-]+(?:\/(?:execute|cancel))?)?))?)$/;
async function forward(request: NextRequest, context: {params: Promise<{path:string[]}>}) {
  const {path} = await context.params;
  const resource=path.join('/');
  if(!allowed.test(resource)) return Response.json({message:'Unknown endpoint'},{status:404});
  const headers=new Headers();
  for(const name of ['authorization','cookie','content-type','x-csrf-token','idempotency-key','last-event-id']) {
    const value=request.headers.get(name); if(value) headers.set(name,value);
  }
  const body=request.method==='POST'?await request.text():undefined;
  if(body && body.length>16384) return Response.json({message:'Request too large'},{status:413});
  try {
    const timeout=resource.endsWith('/vectors')?185000:resource.includes('/agent-plan')||resource.endsWith('/retrieve')?65000:10000;
    const upstream=await fetch(`${process.env.API_BASE_URL??'http://127.0.0.1:8080'}/api/v1/${resource}${request.nextUrl.search}`,{method:request.method,headers,body,cache:'no-store',redirect:'error',signal:AbortSignal.timeout(timeout)});
    const output=new Headers({'content-type':upstream.headers.get('content-type')??'application/json','cache-control':'no-store'});
    for(const name of ['content-disposition','content-security-policy','x-content-type-options']) {const value=upstream.headers.get(name);if(value)output.set(name,value);}
    for(const cookie of upstream.headers.getSetCookie()) output.append('set-cookie',cookie);
    return new Response(upstream.body,{status:upstream.status,headers:output});
  } catch {return Response.json({message:'Backend unreachable'},{status:503});}
}
export const GET=forward;
export const POST=forward;

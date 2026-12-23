export const dynamic = 'force-dynamic';
async function readiness(): Promise<string> {
  try {
    const response = await fetch(`${process.env.API_BASE_URL ?? 'http://127.0.0.1:8080'}/api/v1/health/ready`, {cache:'no-store',signal:AbortSignal.timeout(3000)});
    if (!response.ok) return 'Backend unavailable';
    const body: unknown = await response.json();
    return typeof body === 'object' && body !== null && 'status' in body && body.status === 'UP' ? 'Backend database ready' : 'Backend unavailable';
  } catch { return 'Backend unreachable'; }
}
export default async function Page() {
  const state = await readiness();
  return <main><p>ReVerse AI / Foundation</p><h1>Software intelligence, grounded in evidence.</h1><p role="status">{state}</p><section aria-labelledby="support"><h2 id="support">Implementation status</h2><p>Foundation under verification. Repository scanning, RAG, runtime testing and findings are not available yet.</p><p>No scan has been executed. No findings or coverage are claimed.</p></section></main>;
}

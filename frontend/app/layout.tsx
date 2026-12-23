import type { ReactNode } from 'react';
export const metadata = { title: 'ReVerse AI', description: 'Software intelligence with traceable evidence' };
export default function Layout({ children }: { children: ReactNode }) {
  return <html lang="en"><body style={{fontFamily:'system-ui',margin:'3rem auto',maxWidth:900,padding:'0 1.5rem',background:'#101820',color:'#e9f0f5'}}>{children}</body></html>;
}

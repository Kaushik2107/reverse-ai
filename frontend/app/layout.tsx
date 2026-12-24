import type { ReactNode } from 'react';
import './globals.css';
export const metadata = { title: 'ReVerse AI', description: 'Software intelligence with traceable evidence' };
export default function Layout({ children }: { children: ReactNode }) {
  return <html lang="en"><body>{children}</body></html>;
}

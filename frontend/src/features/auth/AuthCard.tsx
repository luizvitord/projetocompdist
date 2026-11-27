import type { PropsWithChildren, ReactNode } from 'react';

/** Moldura das telas públicas (login e recuperação de senha). */
export function AuthCard({ titulo, subtitulo, rodape, children }: PropsWithChildren<{ titulo: string; subtitulo: string; rodape?: ReactNode }>) {
  return <main className="grid min-h-screen place-items-center bg-slate-100 p-4 sm:p-6">
    <section className="w-full max-w-md rounded-2xl bg-white p-6 shadow-xl shadow-slate-300/50 sm:p-8">
      <p className="text-sm font-bold uppercase tracking-[0.18em] text-teal-700">DistriSchool</p>
      <h1 className="mt-3 text-2xl font-bold text-navy">{titulo}</h1>
      <p className="mt-2 text-sm text-slate-600">{subtitulo}</p>
      {children}
      {rodape}
    </section>
  </main>;
}

export const inputClass = 'mt-1 w-full rounded-lg border border-slate-300 px-3 py-2';

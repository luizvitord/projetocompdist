import * as RadixDialog from '@radix-ui/react-dialog';
import type { PropsWithChildren, ReactNode } from 'react';

export function Dialog({ trigger, title, children, open, onOpenChange }: PropsWithChildren<{ trigger: ReactNode; title: string; open?: boolean; onOpenChange?: (open: boolean) => void }>) {
  return <RadixDialog.Root open={open} onOpenChange={onOpenChange}>
    <RadixDialog.Trigger asChild>{trigger}</RadixDialog.Trigger>
    <RadixDialog.Portal>
      <RadixDialog.Overlay className="fixed inset-0 z-40 bg-slate-950/40" />
      <RadixDialog.Content aria-describedby={undefined} onEscapeKeyDown={(event) => {
        // Esc com a lista de sugestões aberta fecha só a lista (o próprio combobox trata a tecla)
        const alvo = event.target;
        if (alvo instanceof HTMLElement && alvo.getAttribute('role') === 'combobox' && alvo.getAttribute('aria-expanded') === 'true') event.preventDefault();
      }} className="fixed left-1/2 top-1/2 z-50 w-[min(92vw,42rem)] -translate-x-1/2 -translate-y-1/2 max-h-[90vh] overflow-y-auto rounded-xl bg-white p-6 shadow-xl">
        <RadixDialog.Title className="text-lg font-bold text-slate-900">{title}</RadixDialog.Title>
        <div className="mt-4">{children}</div>
        <RadixDialog.Close className="absolute right-4 top-4 text-slate-500" aria-label="Fechar">×</RadixDialog.Close>
      </RadixDialog.Content>
    </RadixDialog.Portal>
  </RadixDialog.Root>;
}

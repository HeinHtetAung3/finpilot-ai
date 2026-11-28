import { createContext, type ReactNode, useContext } from 'react';

export interface ConfirmOptions {
  title: string;
  message?: ReactNode;
  /** The action as a verb ("Discard draft"), never "OK". */
  confirmLabel: string;
  cancelLabel?: string;
  /** `danger` for actions that delete something or cannot be undone. */
  tone?: 'primary' | 'danger';
}

export type Confirm = (options: ConfirmOptions) => Promise<boolean>;

export const ConfirmContext = createContext<Confirm | null>(null);

/**
 * Asks before a consequential action (ui-design §12.3): `if (!(await confirm({...}))) return;`. Replaces the
 * browser's `window.confirm`, which cannot be styled or worded per action.
 */
export function useConfirm(): Confirm {
  const confirm = useContext(ConfirmContext);
  if (!confirm) throw new Error('useConfirm needs a ConfirmProvider');
  return confirm;
}

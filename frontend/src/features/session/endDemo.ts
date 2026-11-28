import type { ConfirmOptions } from '../../components/ui/confirmContext';

/** The same question wherever the visitor can end the demo (banner and workspace settings). */
export const END_DEMO: ConfirmOptions = {
  title: 'End the demo?',
  message: 'Your workspace and its data will be discarded.',
  confirmLabel: 'End demo',
  tone: 'danger',
};

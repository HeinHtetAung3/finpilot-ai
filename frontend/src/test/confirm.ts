import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

/**
 * Answers the app's confirmation dialog (`useConfirm`): the action button when `accept`, otherwise Cancel. Returns the
 * dialog's text so a test can check what was asked.
 */
export async function answerConfirm(accept: boolean): Promise<string> {
  const dialog = await screen.findByRole('alertdialog');
  const text = dialog.textContent ?? '';
  const buttons = within(dialog).getAllByRole('button');
  await userEvent.click(
    accept ? buttons[buttons.length - 1] : within(dialog).getByRole('button', { name: 'Cancel' }),
  );
  return text;
}

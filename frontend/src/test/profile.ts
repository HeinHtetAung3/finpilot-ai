import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';

/** The profile button in the top bar; its name says who the visitor is acting as. */
export function profileButton(name?: string) {
  return screen.findByRole('button', {
    name: name ? `Acting as ${name}. Profile and settings` : /^Acting as .*Profile and settings$/,
  });
}

/** Opens the profile panel (identity, appearance, settings, end demo) and returns it. */
export async function openProfile() {
  const button = await profileButton();
  if (button.getAttribute('aria-expanded') !== 'true') await userEvent.click(button);
  return screen.getByRole('dialog', { name: 'Profile and settings' });
}

/** Chooses another identity in the profile panel; the app then asks for confirmation (see answerConfirm). */
export async function chooseIdentity(displayName: string) {
  const panel = await openProfile();
  const group = within(panel).getByRole('radiogroup', { name: 'Act as' });
  await userEvent.click(within(group).getByRole('radio', { name: new RegExp(`^${displayName},`) }));
}

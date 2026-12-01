import '@testing-library/jest-dom/vitest';
import { cleanup, configure } from '@testing-library/react';
import { afterEach, vi } from 'vitest';

// Pages load through several chained requests (session → record → related lists); the default 1 s is too tight for the
// first render of a test file when all files run in parallel on a busy machine.
configure({ asyncUtilTimeout: 3000 });

// jsdom does not scroll; the shell scrolls to the top on every new page. Tests can spy on this.
window.scrollTo = vi.fn() as unknown as typeof window.scrollTo;

afterEach(() => {
  cleanup();
});

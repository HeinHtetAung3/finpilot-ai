// Applies the light or dark theme before the first paint, so pages never flash light (lib/theme.ts keeps it in sync
// afterwards). A file, not an inline script: the app's Content Security Policy allows scripts from this site only.
(function () {
  var choice = null;
  try {
    choice = window.localStorage.getItem('finpilot.theme');
  } catch (e) {
    // Storage blocked (private window): follow the system setting.
  }
  var dark =
    choice === 'dark' ||
    (choice !== 'light' &&
      window.matchMedia &&
      window.matchMedia('(prefers-color-scheme: dark)').matches);
  if (dark) document.documentElement.classList.add('dark');
})();

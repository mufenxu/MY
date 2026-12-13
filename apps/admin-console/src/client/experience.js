import { createPlatformBrowserRuntime } from '@my-platform/platform-browser-runtime';

const consoleRuntime = createPlatformBrowserRuntime({
  appName: 'console',
  resolveExperienceRoute: () => new URLSearchParams(window.location.search).get('view') || 'overview',
});

export function reportConsoleExperience(input = {}) {
  return consoleRuntime.reportExperience(input);
}

export function installConsoleExperienceMonitoring() {
  return consoleRuntime.installExperienceMonitoring();
}

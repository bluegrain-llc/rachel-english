const { defineConfig } = require('@playwright/test');
module.exports = defineConfig({
  testDir: '.',
  testMatch: 'site.spec.cjs',
  fullyParallel: true,
  workers: 2,
  reporter: 'list',
  use: {
    baseURL: 'http://127.0.0.1:8090',
    launchOptions: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH
      ? { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH } : {},
  },
  webServer: {
    command: 'python3 -m http.server 8090 --bind 127.0.0.1 --directory ../dist/site',
    url: 'http://127.0.0.1:8090',
    reuseExistingServer: false,
    stdout: 'ignore',
    stderr: 'ignore',
  },
});

/**
 * One automated WCAG 2.1 AA pass over every page of the demo, in light and dark, on a
 * desktop and a phone.
 *
 * It runs in a real browser on purpose. axe can only judge colour contrast when something
 * has actually been laid out and painted, so a jsdom test would have reported this app as
 * clean while six elements on it failed contrast.
 *
 * What a clean run means: no failure that a machine can detect. That is a floor, not a
 * certificate. axe covers roughly a third of the WCAG criteria; keyboard order, focus
 * handling, and whether the words make sense still need a person.
 *
 *   npm run a11y                              # build, serve and sweep
 *   node tools/a11y_sweep.mjs --no-serve      # against a preview already running
 */

import { chromium, devices } from "playwright";
import { createRequire } from "node:module";
import { spawn } from "node:child_process";
import { setTimeout as sleep } from "node:timers/promises";

const require = createRequire(import.meta.url);
const AXE_PATH = require.resolve("axe-core/axe.min.js");

const PORT = Number(process.env.A11Y_PORT ?? 4173);
const ORIGIN = process.env.A11Y_ORIGIN ?? `http://localhost:${PORT}`;
const SERVE = !process.argv.includes("--no-serve");

/** Serve frontend/dist, and wait until it actually answers. */
async function startPreview() {
  const child = spawn("npx", ["vite", "preview", "--port", String(PORT), "--strictPort"], {
    cwd: new URL("../", import.meta.url).pathname,
    stdio: "ignore",
  });
  for (let attempt = 0; attempt < 60; attempt += 1) {
    try {
      const response = await fetch(`${ORIGIN}/`);
      if (response.ok) return child;
    } catch {
      // not up yet
    }
    await sleep(500);
  }
  child.kill();
  throw new Error(`the preview server never answered on ${ORIGIN}; run a build first`);
}

// The pages a signed-in user actually lands on.
const PAGES = [
  "/dashboard",
  "/transactions",
  "/budgets",
  "/goals",
  "/calendar",
  "/summary",
  "/notifications",
  "/settings",
];

const MODES = [
  ["desktop, light", { viewport: { width: 1280, height: 900 } }],
  ["desktop, dark", { viewport: { width: 1280, height: 900 }, colorScheme: "dark" }],
  ["phone, light", devices["iPhone 13"]],
  ["phone, dark", { ...devices["iPhone 13"], colorScheme: "dark" }],
];

const WCAG = ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"];

async function sweep() {
  const browser = await chromium.launch();
  const failures = [];
  let audits = 0;

  for (const [mode, options] of MODES) {
    const context = await browser.newContext(options);
    const page = await context.newPage();

    await page.goto(`${ORIGIN}/`, { waitUntil: "networkidle" });
    await page.getByRole("button", { name: /try the demo/i }).click();
    await page.waitForURL("**/dashboard");

    for (const path of PAGES) {
      await page.goto(ORIGIN + path, { waitUntil: "networkidle" });
      // Let anything that loads after paint settle, so the sweep sees the real page
      // rather than its skeleton.
      await page.waitForTimeout(350);
      await page.addScriptTag({ path: AXE_PATH });
      const result = await page.evaluate(
        async (tags) => window.axe.run(document, { runOnly: { type: "tag", values: tags } }),
        WCAG,
      );
      audits += 1;
      for (const violation of result.violations) {
        failures.push({
          mode,
          path,
          id: violation.id,
          impact: violation.impact,
          help: violation.help,
          nodes: violation.nodes.map((node) => ({
            html: node.html.slice(0, 160).replace(/\s+/g, " "),
            why: (node.any[0]?.message ?? node.all[0]?.message ?? "").replace(/\s+/g, " "),
          })),
        });
      }
    }
    await context.close();
  }

  await browser.close();
  return { failures, audits };
}

const preview = SERVE ? await startPreview() : null;
let outcome;
try {
  outcome = await sweep();
} finally {
  preview?.kill();
}
const { failures, audits } = outcome;

if (failures.length === 0) {
  console.log(`${audits} audits (${PAGES.length} pages x ${MODES.length} modes): no WCAG 2.1 AA violations.`);
  process.exit(0);
}

console.error(`${failures.length} violation(s) across ${audits} audits:\n`);
for (const failure of failures) {
  console.error(`  [${failure.impact}] ${failure.id} — ${failure.help}`);
  console.error(`     ${failure.mode}, ${failure.path}`);
  for (const node of failure.nodes.slice(0, 3)) {
    console.error(`       ${node.html}`);
    if (node.why) console.error(`         ${node.why}`);
  }
}
process.exit(1);

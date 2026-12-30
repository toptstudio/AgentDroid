#!/usr/bin/env node
"use strict";

const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const sourcePath = path.join(__dirname, "..", "src", "studio", "topt", "agentdroid", "browser", "PageInspector.java");
const source = fs.readFileSync(sourcePath, "utf8");
const inspectMatch = source.match(/private\\s+static\\s+final\\s+String\\s+INSPECT_SCRIPT\\s*=\\s*("(?:\\.|[^"\\])*");/);
const crawlMatch = source.match(/private\\s+static\\s+final\\s+String\\s+CRAWL_SCRIPT\\s*=\\s*("(?:\\.|[^"\\])*");/);
if (!inspectMatch) throw new Error("Could not find the INSPECT_SCRIPT Java string literal.");
if (!crawlMatch) throw new Error("Could not find the CRAWL_SCRIPT Java string literal.");

const inspectScript = JSON.parse(inspectMatch[1]);
if (/\b[A-Za-z_$][\w$]*\.getAttribute\s*\(/.test(inspectScript)) {
  throw new Error("Use guarded native Element attribute access.");
}
if (!/nativeGet\.call/.test(inspectScript) || !/nodeType===1/.test(inspectScript)) {
  throw new Error("Missing native getter or Element validation.");
}
new vm.Script(inspectScript, { filename: "AgentDroid-PageInspector.js" });

const crawlScript = JSON.parse(crawlMatch[1]);
if (!/window\.__agentdroidCrawlState=state/.test(crawlScript)
    || !/return 'started'/.test(crawlScript)) {
  throw new Error("The same-site crawler must publish its startup state and start marker.");
}
new vm.Script(crawlScript, { filename: "AgentDroid-Crawl.js" });
process.stdout.write("Page inspection and same-site crawl JavaScript syntax checks passed.\n");

#!/usr/bin/env node
"use strict";

const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const sourcePath = path.join(__dirname, "..", "src", "studio", "topt", "agentdroid", "browser", "PageInspector.java");
const source = fs.readFileSync(sourcePath, "utf8");
const match = source.match(/private static final String INSPECT_SCRIPT = ("(?:\\.|[^"\\])*");/);
if (!match) throw new Error("Could not find the INSPECT_SCRIPT Java string literal.");

const script = JSON.parse(match[1]);
if (/\b[A-Za-z_$][\w$]*\.getAttribute\s*\(/.test(script)) {
  throw new Error("Use guarded native Element attribute access.");
}
if (!/nativeGet\.call/.test(script) || !/nodeType===1/.test(script)) {
  throw new Error("Missing native getter or Element validation.");
}
new vm.Script(script, { filename: "AgentDroid-PageInspector.js" });
process.stdout.write("Page inspection JavaScript syntax and safe attribute access checks passed.\n");

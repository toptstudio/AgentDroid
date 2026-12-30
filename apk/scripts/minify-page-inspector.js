#!/usr/bin/env node
"use strict";

const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const { createRequire } = require("node:module");

const [inputPath, outputPath, dependencyRoot] = process.argv.slice(2);
if (!inputPath || !outputPath || !dependencyRoot) {
  throw new Error("Usage: minify-page-inspector.js <input-java> <output-java> <node-dependency-root>");
}

const dependencyRequire = createRequire(path.join(path.resolve(dependencyRoot), "package.json"));
let esbuild;
try {
  esbuild = dependencyRequire("esbuild");
} catch (error) {
  throw new Error("Wrangler's esbuild package is required to minify AgentDroid's embedded page scripts.", {
    cause: error
  });
}

const source = fs.readFileSync(inputPath, "utf8");

function javaStringLiteral(value) {
  let output = '"';
  for (let index = 0; index < value.length; index += 1) {
    const character = value[index];
    const code = value.charCodeAt(index);
    switch (character) {
      case "\\": output += "\\\\"; break;
      case '"': output += '\\"'; break;
      case "\n": output += "\\n"; break;
      case "\r": output += "\\r"; break;
      case "\t": output += "\\t"; break;
      case "\b": output += "\\b"; break;
      case "\f": output += "\\f"; break;
      default:
        if (code < 0x20 || code === 0x2028 || code === 0x2029) {
          output += "\\u" + code.toString(16).padStart(4, "0");
        } else {
          output += character;
        }
    }
  }
  return output + '"';
}

function minifyConstant(javaSource, name) {
  const declaration = new RegExp(
    "private\\\\s+static\\\\s+final\\\\s+String\\\\s+" + name + "\\\\s*=\\\\s*(\\\"(?:\\\\\\\\.|[^\\\"\\\\\\\\])*\\\");"
  );
  const match = declaration.exec(javaSource);
  if (!match) throw new Error("Could not find Java string constant " + name + ".");
  const javaLiteral = match[1];
  const original = JSON.parse(javaLiteral);
  const result = esbuild.transformSync(original, {
    loader: "js",
    target: "es2020",
    minify: true,
    legalComments: "none"
  }).code.trim();
  new vm.Script(result, { filename: name + ".min.js" });
  const replacement = match[0].replace(javaLiteral, javaStringLiteral(result));
  return {
    source: javaSource.slice(0, match.index) + replacement + javaSource.slice(match.index + match[0].length),
    before: Buffer.byteLength(original, "utf8"),
    after: Buffer.byteLength(result, "utf8")
  };
}

let output = source;
const summaries = [];
for (const name of ["INSPECT_SCRIPT", "CRAWL_SCRIPT"]) {
  const result = minifyConstant(output, name);
  output = result.source;
  summaries.push({ name, ...result });
}

fs.mkdirSync(path.dirname(outputPath), { recursive: true });
fs.writeFileSync(outputPath, output, "utf8");

for (const item of summaries) {
  const reduction = item.before > 0 ? (1 - item.after / item.before) * 100 : 0;
  process.stdout.write(
    item.name + ": " + item.before + " -> " + item.after +
    " bytes (" + reduction.toFixed(1) + "% smaller)\n"
  );
}
process.stdout.write("Minified PageInspector Java source generated successfully.\n");

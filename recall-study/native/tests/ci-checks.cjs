// Zero-dependency CI & local guardrail runner (Node 18+, JDK 17, Android SDK 34).
// Usage from repo root: node recall-study/native/tests/ci-checks.cjs
'use strict';

const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const assert = require('node:assert/strict');
const {execFileSync} = require('node:child_process');

const testsDir = __dirname;
const nativeDir = path.resolve(testsDir, '..');
const recallDir = path.resolve(nativeDir, '..');
const repoRoot = path.resolve(recallDir, '..');
const contentDir = path.join(recallDir, 'content');
const mainJavaDir = path.join(nativeDir, 'app', 'src', 'main', 'java');
const deviceTestsDir = path.join(testsDir, 'device');
const hostTestsDir = path.join(testsDir, 'host');
const hostStubsDir = path.join(hostTestsDir, 'stubs');

function readUtf8(file) {
  return fs.readFileSync(file, 'utf8');
}

function listFiles(dir, ext) {
  const out = [];
  if (!fs.existsSync(dir)) return out;
  for (const entry of fs.readdirSync(dir, {withFileTypes: true})) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) out.push(...listFiles(full, ext));
    else if (!ext || entry.name.endsWith(ext)) out.push(full);
  }
  return out.sort();
}

function stripCommentsAndStrings(src) {
  let out = '';
  let i = 0;
  const n = src.length;
  while (i < n) {
    const ch = src[i];
    const next = src[i + 1];
    if (ch === '/' && next === '/') {
      i += 2;
      while (i < n && src[i] !== '\n') i++;
      continue;
    }
    if (ch === '/' && next === '*') {
      i += 2;
      while (i < n && !(src[i] === '*' && src[i + 1] === '/')) {
        if (src[i] === '\n') out += '\n';
        i++;
      }
      i += 2;
      continue;
    }
    if (ch === '"' || ch === '\'') {
      const quote = ch;
      i++;
      while (i < n && src[i] !== quote) {
        if (src[i] === '\\') i += 2;
        else {
          if (src[i] === '\n') out += '\n';
          i++;
        }
      }
      i++;
      out += ' ';
      continue;
    }
    out += ch;
    i++;
  }
  return out;
}

function checkVersionSync() {
  const gradle = readUtf8(path.join(nativeDir, 'app', 'build.gradle'));
  const manifest = readUtf8(path.join(nativeDir, 'app', 'src', 'main', 'AndroidManifest.xml'));
  const updater = readUtf8(path.join(mainJavaDir, 'cn', 'zhifan', 'nativeapp', 'Updater.java'));
  const versionJson = JSON.parse(readUtf8(path.join(repoRoot, 'version.json')));

  const matchOne = (text, re, label) => {
    const m = text.match(re);
    assert.ok(m, 'Missing ' + label);
    return m[1];
  };

  const sources = {
    'app/build.gradle': {
      name: matchOne(gradle, /versionName\s+['"]([^'"]+)['"]/, 'build.gradle versionName'),
      code: Number(matchOne(gradle, /versionCode\s+(\d+)/, 'build.gradle versionCode')),
    },
    'AndroidManifest.xml': {
      name: matchOne(manifest, /android:versionName\s*=\s*"([^"]+)"/, 'AndroidManifest versionName'),
      code: Number(matchOne(manifest, /android:versionCode\s*=\s*"(\d+)"/, 'AndroidManifest versionCode')),
    },
    'Updater.java': {
      name: matchOne(updater, /FALLBACK_VERSION_NAME\s*=\s*"([^"]+)"/, 'Updater FALLBACK_VERSION_NAME'),
      code: Number(matchOne(updater, /FALLBACK_VERSION_CODE\s*=\s*(\d+)/, 'Updater FALLBACK_VERSION_CODE')),
    },
    'version.json': {
      name: String(versionJson.versionName || ''),
      code: Number(versionJson.versionCode),
    },
  };

  const expected = sources['app/build.gradle'];
  for (const [label, v] of Object.entries(sources)) {
    assert.equal(v.name, expected.name, 'versionName mismatch in ' + label + ': ' + v.name + ' != ' + expected.name);
    assert.equal(v.code, expected.code, 'versionCode mismatch in ' + label + ': ' + v.code + ' != ' + expected.code);
  }
  console.log('[PASS] 1/6 Version sync: v' + expected.name + ' (versionCode ' + expected.code + ') across 4 sources');
}

function checkNoAppRReferences() {
  const javaFiles = listFiles(mainJavaDir, '.java');
  assert.ok(javaFiles.length > 0, 'No Java source files found');
  const appRPattern = /(?<![A-Za-z0-9_.])R\.(id|layout|drawable|string|color|dimen|style|attr|mipmap|raw|xml|array|bool|integer|plurals|anim|animator)\./;
  const androidPrefix = /android\.$/;
  const violations = [];

  for (const file of javaFiles) {
    const clean = stripCommentsAndStrings(readUtf8(file));
    const lines = clean.split(/\r?\n/);
    for (let i = 0; i < lines.length; i++) {
      const line = lines[i];
      const match = line.match(appRPattern);
      if (match) {
        const before = line.slice(0, match.index);
        if (!androidPrefix.test(before)) {
          violations.push(path.relative(repoRoot, file) + ':' + (i + 1) + ' -> ' + match[0]);
        }
      }
    }
  }
  assert.equal(violations.length, 0, 'Forbidden app-level R.* references:\n' + violations.join('\n'));
  console.log('[PASS] 2/6 No app-level R.* references (' + javaFiles.length + ' Java files scanned)');
}

function checkHygieneAndContracts() {
  const javaFiles = listFiles(mainJavaDir, '.java');
  const markers = [];
  for (const file of javaFiles) {
    const lines = readUtf8(file).split(/\r?\n/);
    for (let i = 0; i < lines.length; i++) {
      if (/\b(TODO|FIXME|HACK|XXX)\b/.test(lines[i])) {
        markers.push(path.relative(repoRoot, file) + ':' + (i + 1));
      }
    }
  }
  assert.equal(markers.length, 0, 'Found leftover TODO/FIXME/HACK/XXX markers:\n' + markers.join('\n'));

  const example = JSON.parse(readUtf8(path.join(contentDir, 'example.json')));
  assert.equal(example.id, 'example-deck', 'example.json id must be example-deck');
  assert.ok(Array.isArray(example.topics) && example.topics.length > 0, 'example.json must have topics');
  assert.ok(Array.isArray(example.cards) && example.cards.length > 0, 'example.json must have cards');
  assert.ok(Array.isArray(example.quiz) && example.quiz.length > 0, 'example.json must have quiz');

  const template = JSON.parse(readUtf8(path.join(contentDir, '题库模板.json')));
  assert.ok(template.id && Array.isArray(template.topics), '题库模板.json schema invalid');

  const versionJson = JSON.parse(readUtf8(path.join(repoRoot, 'version.json')));
  assert.ok(typeof versionJson.downloadUrl === 'string' && versionJson.downloadUrl.startsWith('https://'),
    'version.json downloadUrl must use https://');

  const promptTxt = readUtf8(path.join(contentDir, '知返通用制题提示词.txt'));
  assert.ok(promptTxt.includes('"课程"') && promptTxt.includes('禁止写 LaTeX')
    && promptTxt.includes('1\u0304') && promptTxt.includes('a\u20D7'),
    'prompt.txt missing example JSON or formula specification');

  if (fs.existsSync(path.join(repoRoot, '.git'))) {
    const tracked = execFileSync('git', ['-c', 'safe.directory=*', '-C', repoRoot, 'ls-files'], {encoding: 'utf8'})
      .split(/\r?\n/).filter(Boolean);
    const forbidden = tracked.filter(f =>
      f === 'AGENTS.md'
      || f === 'recall-study/content/course.json'
      || f.startsWith('recall-study/content/photos/')
      || f.startsWith('.zhifan-signing/')
      || f.startsWith('.zhifan-cloud/')
      || f.startsWith('recall-study/cloud-api/')
      || f.startsWith('recall-study/native/.local-signing/')
      || /\.(apk|p12|jks|keystore)$/i.test(f)
      || /(^|\/)store\.pass$/i.test(f));
    assert.equal(forbidden.length, 0, 'Forbidden private/build files tracked in git:\n' + forbidden.join('\n'));
  }
  console.log('[PASS] 3/6 Hygiene, content contracts & git privacy guardrails');
}

function findAndroidSdk() {
  const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT || '';
  assert.ok(sdk && fs.existsSync(sdk), 'ANDROID_HOME or ANDROID_SDK_ROOT must be set to a valid Android SDK path');

  const android34 = path.join(sdk, 'platforms', 'android-34', 'android.jar');
  assert.ok(fs.existsSync(android34), 'Missing Android platform jar: ' + android34);

  let stubs = path.join(sdk, 'build-tools', '34.0.0', 'core-lambda-stubs.jar');
  if (!fs.existsSync(stubs)) {
    const btRoot = path.join(sdk, 'build-tools');
    if (fs.existsSync(btRoot)) {
      const versions = fs.readdirSync(btRoot).sort().reverse();
      for (const v of versions) {
        const candidate = path.join(btRoot, v, 'core-lambda-stubs.jar');
        if (fs.existsSync(candidate)) {
          stubs = candidate;
          break;
        }
      }
    }
  }
  assert.ok(fs.existsSync(stubs), 'Missing core-lambda-stubs.jar under ' + path.join(sdk, 'build-tools'));
  return {androidJar: android34, lambdaStubs: stubs};
}

function javacBin() {
  const javaHome = process.env.JAVA_HOME;
  const exe = process.platform === 'win32' ? 'javac.exe' : 'javac';
  return javaHome && fs.existsSync(path.join(javaHome, 'bin', exe)) ? path.join(javaHome, 'bin', exe) : 'javac';
}

function javaBin() {
  const javaHome = process.env.JAVA_HOME;
  const exe = process.platform === 'win32' ? 'java.exe' : 'java';
  return javaHome && fs.existsSync(path.join(javaHome, 'bin', exe)) ? path.join(javaHome, 'bin', exe) : 'java';
}

function checkFlatCompileAndHostTests() {
  const {androidJar, lambdaStubs} = findAndroidSdk();
  const javac = javacBin();
  const java = javaBin();
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'zhifan-ci-'));

  try {
    const srcFlat = path.join(tmp, 'src');
    const mainClasses = path.join(tmp, 'main-classes');
    const stubClasses = path.join(tmp, 'stub-classes');
    const hostClasses = path.join(tmp, 'host-classes');
    for (const d of [srcFlat, mainClasses, stubClasses, hostClasses]) fs.mkdirSync(d, {recursive: true});

    const mainFiles = listFiles(mainJavaDir, '.java');
    const deviceFiles = listFiles(deviceTestsDir, '.java');
    const seen = new Set();
    for (const f of [...mainFiles, ...deviceFiles]) {
      const name = path.basename(f);
      assert.ok(!seen.has(name), 'Duplicate flat Java filename: ' + name);
      seen.add(name);
      fs.copyFileSync(f, path.join(srcFlat, name));
    }

    const flatSources = fs.readdirSync(srcFlat).filter(n => n.endsWith('.java')).sort();
    const argFile = path.join(tmp, 'sources.txt');
    fs.writeFileSync(argFile, flatSources.map(n => path.join(srcFlat, n).replace(/\\/g, '/')).join('\n'), 'utf8');

    const bootcp = lambdaStubs + path.delimiter + androidJar;
    execFileSync(javac, [
      '-source', '8',
      '-target', '8',
      '-encoding', 'UTF-8',
      '-bootclasspath', bootcp,
      '-d', mainClasses,
      '@' + argFile,
    ], {stdio: 'inherit'});
    console.log('[PASS] 4/6 Java 8 flat compile (' + mainFiles.length + ' main + ' + deviceFiles.length + ' device test files)');

    const stubFiles = listFiles(hostStubsDir, '.java');
    execFileSync(javac, [
      '-source', '8',
      '-target', '8',
      '-encoding', 'UTF-8',
      '-d', stubClasses,
      ...stubFiles,
    ], {stdio: 'inherit'});

    const hostFiles = listFiles(hostTestsDir, '.java').filter(f => !f.startsWith(hostStubsDir + path.sep));
    const compileCp = [stubClasses, mainClasses, androidJar].join(path.delimiter);
    execFileSync(javac, [
      '-source', '8',
      '-target', '8',
      '-encoding', 'UTF-8',
      '-cp', compileCp,
      '-d', hostClasses,
      ...hostFiles,
    ], {stdio: 'inherit'});

    const runCp = [stubClasses, hostClasses, mainClasses, androidJar].join(path.delimiter);
    execFileSync(java, ['-cp', runCp, 'cn.zhifan.nativeapp.HostChecks', contentDir], {stdio: 'inherit'});
    console.log('[PASS] 5/6 Host JVM unit tests (6 suites)');
  } finally {
    fs.rmSync(tmp, {recursive: true, force: true});
  }
}

function checkSpringParity() {
  execFileSync(process.execPath, [path.join(testsDir, 'travel-parity.cjs')], {stdio: 'inherit'});
  console.log('[PASS] 6/6 Spring travel parity');
}

function main() {
  checkVersionSync();
  checkNoAppRReferences();
  checkHygieneAndContracts();
  checkFlatCompileAndHostTests();
  checkSpringParity();
  console.log('\nAll 6 CI checks passed.');
}

main();

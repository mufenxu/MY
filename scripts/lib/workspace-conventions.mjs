/**
 * Pure, read-only convention rules for the workspace.
 *
 * Every rule here is a fact that can be verified from the repository, not a style
 * preference. The registry of rules lives in docs/engineering-standards.md; when a
 * rule changes there, change it here in the same commit.
 *
 * Nothing in this module writes to the repository.
 */
import fs from 'node:fs';
import path from 'node:path';

export const PROJECT_REGISTRY = 'config/workspace-projects.json';

/**
 * Projects allowed to skip a `check` script, with the reason. A library can
 * legitimately be validated directly from the root check chain instead of
 * owning a script; an installable app or service cannot.
 */
export const CHECK_SCRIPT_EXEMPTIONS = new Map([
  ['packages/platform-auth', 'validated directly by the root check:packages step'],
  ['packages/platform-browser-runtime', 'validated directly by the root check:packages step'],
  ['packages/api-contract', 'validated directly by the root check:contract step'],
]);

export function createRepository(root) {
  const toAbsolute = (relativePath) => path.join(root, relativePath);
  return {
    root,
    exists: (relativePath) => fs.existsSync(toAbsolute(relativePath)),
    readText: (relativePath) => fs.readFileSync(toAbsolute(relativePath), 'utf8'),
    readJson: (relativePath) => JSON.parse(fs.readFileSync(toAbsolute(relativePath), 'utf8')),
  };
}

/**
 * Every directory that owns a package.json, excluding dependencies.
 * "Managed" means the project owns a package-lock.json, which is exactly the set
 * `npm ci` installs and therefore the set that must be registered everywhere.
 */
export function discoverProjects(repo) {
  const projects = [];
  for (const group of ['apps', 'services', 'packages', 'automation']) {
    if (!repo.exists(group)) continue;
    for (const entry of fs.readdirSync(path.join(repo.root, group), { withFileTypes: true })) {
      if (!entry.isDirectory()) continue;
      const direct = `${group}/${entry.name}`;
      if (repo.exists(`${direct}/package.json`)) {
        projects.push(direct);
        continue;
      }
      // One nested level, e.g. apps/smart-campus-miniapp/miniprogram
      for (const nested of fs.readdirSync(path.join(repo.root, direct), { withFileTypes: true })) {
        if (!nested.isDirectory() || nested.name === 'node_modules') continue;
        const candidate = `${direct}/${nested.name}`;
        if (repo.exists(`${candidate}/package.json`)) projects.push(candidate);
      }
    }
  }
  return projects.sort();
}

/**
 * The expected package name is derived from the owning project directory, not from
 * the directory that happens to hold the manifest. For `apps/smart-campus-miniapp`
 * the manifest lives one level deeper, yet the name is `@my-platform/smart-campus-miniapp`.
 */
export function expectedPackageName(project) {
  const segments = project.split('/');
  const owner = segments[0] === 'apps' && segments.length > 2 ? segments[1] : segments.at(-1);
  return `@my-platform/${owner}`;
}

/** Declared 4-space exceptions from .editorconfig, as path prefixes. */
export function readFourSpaceExceptions(editorConfigText) {
  return [...editorConfigText.matchAll(/^\[([^\]]+)\]\s*\nindent_size = 4$/gm)].map((match) => match[1]);
}

function collectReachableCheckBodies(rootScripts) {
  const visited = new Set();
  const bodies = [];
  const queue = ['check'];
  while (queue.length > 0) {
    const name = queue.shift();
    if (visited.has(name)) continue;
    visited.add(name);
    const body = rootScripts[name];
    if (typeof body !== 'string') continue;
    bodies.push(body);
    for (const match of body.matchAll(/\bnpm\s+run\s+([A-Za-z0-9:_-]+)/g)) {
      queue.push(match[1]);
    }
  }
  return bodies.join(' && ');
}

function isJsonFourSpaceException(pattern, project) {
  return pattern === `${project}/package.json`
    || pattern === `${project}/**.json`
    || pattern === `${project}/**`;
}

/**
 * Run every rule and return the findings. Pure with respect to the repository:
 * it only reads. `failures` is empty when the workspace is compliant.
 */
export function collectConventionFailures(repo) {
  const failures = [];
  const fail = (relativePath, message) => failures.push(`${relativePath}: ${message}`);

  const allProjects = discoverProjects(repo);
  const managedProjects = allProjects.filter((project) => repo.exists(`${project}/package-lock.json`));

  // Rule 1: install, audit and this gate consume the same project registry.
  const registeredProjects = repo.readJson(PROJECT_REGISTRY);
  const listed = new Set(registeredProjects);
  for (const project of managedProjects) {
    if (!listed.has(project)) {
      fail(PROJECT_REGISTRY, `project "${project}" owns a package-lock.json but is not registered`);
    }
  }
  for (const project of registeredProjects) {
    if (!managedProjects.includes(project)) {
      fail(PROJECT_REGISTRY, `registered project "${project}" has no package.json or package-lock.json`);
    }
  }

  // Rule 2: the root check chain reaches every managed project.
  // Rule 3: package naming, metadata and entry-point integrity.
  const rootScripts = repo.readJson('package.json').scripts || {};
  const checkChainText = collectReachableCheckBodies(rootScripts);

  for (const project of allProjects) {
    const manifestPath = `${project}/package.json`;
    const manifest = repo.readJson(manifestPath);

    const expected = expectedPackageName(project);
    if (manifest.name !== expected) {
      fail(manifestPath, `name is "${manifest.name}" but the convention is "${expected}"`);
    }

    if (manifest.private !== true) {
      fail(manifestPath, 'is missing "private": true');
    }
    if (!manifest.description || !String(manifest.description).trim()) {
      fail(manifestPath, 'has an empty or missing "description"');
    }

    for (const field of ['main', 'module', 'types']) {
      const value = manifest[field];
      if (typeof value === 'string' && value.trim() !== '' && !repo.exists(path.posix.join(project, value))) {
        fail(manifestPath, `"${field}" points at "${value}", which does not exist`);
      }
    }

    const hasCheck = typeof manifest.scripts?.check === 'string';
    if (!hasCheck && !CHECK_SCRIPT_EXEMPTIONS.has(project)) {
      fail(manifestPath, 'has no "check" script, so its gate cannot be invoked');
    }
    if (hasCheck && !checkChainText.includes(project)) {
      fail('package.json', `root "check" chain does not reach "${project}", so its gate never runs`);
    }
  }

  // Rule 4: package.json indentation follows .editorconfig (2 spaces) unless the
  // path is a declared 4-space exception that actually covers JSON files.
  const fourSpaceExceptions = readFourSpaceExceptions(repo.readText('.editorconfig'));
  for (const project of allProjects) {
    if (fourSpaceExceptions.some((pattern) => isJsonFourSpaceException(pattern, project))) continue;
    const lines = repo.readText(`${project}/package.json`).split('\n');
    const second = lines[1] ?? '';
    const indent = second.length - second.trimStart().length;
    if (indent !== 2) {
      fail(`${project}/package.json`, `is indented with ${indent} spaces; .editorconfig requires 2 for JSON`);
    }
  }

  // Rule 5: the service topology registry IDs resolve in the console catalogues.
  const topology = repo.readJson('config/service-topology.json');
  const registryIds = (topology.services || []).map((service) => service.registryId).filter(Boolean);
  for (const catalogue of ['config/platform.services.docker.json', 'config/platform.services.local.json']) {
    const ids = new Set((repo.readJson(catalogue).services || []).map((service) => service.id));
    for (const registryId of registryIds) {
      if (!ids.has(registryId)) {
        fail(catalogue, `is missing service id "${registryId}" declared by config/service-topology.json`);
      }
    }
  }

  return { failures, allProjects, managedProjects, registryIds };
}

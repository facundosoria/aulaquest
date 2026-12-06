#!/usr/bin/env node

/**
 * Automated setup script for GitHub Packages authentication (@2026-p4-fe/ui).
 * Configures the GitHub token in the user's global npm config (~/.npmrc) so that
 * `npm install` runs seamlessly without authentication barriers.
 */

import { execSync } from 'node:child_process';
import * as readline from 'node:readline';

const ORG = '2026-p4-fe';
const REGISTRY = 'https://npm.registro.example.invalid';
const SCOPE = `@${ORG}`;

console.log('======================================================');
console.log('🔐 GitHub Packages Authentication Setup (@2026-p4-fe/ui)');
console.log('======================================================\n');

function hasGhCli() {
  try {
    execSync('gh --version', { stdio: 'ignore' });
    return true;
  } catch {
    return false;
  }
}

function getGhToken() {
  try {
    const token = execSync('gh auth token', { encoding: 'utf-8' }).trim();
    return token;
  } catch {
    return null;
  }
}

function configureNpmToken(token) {
  try {
    execSync(`npm config set ${SCOPE}:registry ${REGISTRY}`, { stdio: 'inherit' });
    execSync(`npm config set //npm.registro.example.invalid/:_authToken ${token}`, { stdio: 'inherit' });
    console.log('\n✅ GitHub Packages token successfully saved to your global npm config.');
    return true;
  } catch (error) {
    console.error('\n❌ Failed to save token to npm config:', error.message);
    return false;
  }
}

async function promptToken() {
  const rl = readline.createInterface({
    input: process.stdin,
    output: process.stdout,
  });

  return new Promise(resolve => {
    console.log('ℹ️ To generate your Personal Access Token (Classic):');
    console.log('   1. Navigate to: https://github.com/settings/tokens/new');
    console.log('   2. Note: "TPI 2026 Packages"');
    console.log('   3. Select the permission scope: [x] read:packages');
    console.log('   4. Click "Generate token" and copy it.\n');

    rl.question('👉 Paste your GitHub token (ghp_...): ', token => {
      rl.close();
      resolve(token.trim());
    });
  });
}

async function main() {
  let token = null;

  if (hasGhCli()) {
    console.log('🔍 GitHub CLI (gh) detected.');
    const currentToken = getGhToken();

    if (currentToken) {
      console.log('🔑 Retrieved active token from GitHub CLI...');
      token = currentToken;
    } else {
      console.log('⚠️ GitHub CLI is not authenticated.');
    }
  }

  if (!token) {
    token = await promptToken();
  }

  if (!token) {
    console.error('❌ No token provided. Aborting setup.');
    process.exit(1);
  }

  const success = configureNpmToken(token);
  if (!success) {
    process.exit(1);
  }

  console.log('\n📦 Verifying download and installing dependencies via npm install...');
  try {
    execSync('npm install', { stdio: 'inherit' });
    console.log('\n🎉 Installation completed successfully! Your environment is ready.');
  } catch {
    console.log('\n⚠️ If you encountered a 403 or 401 error:');
    console.log(
      '   1. Verify that your account is a member of the "2026-P4-FE" organization on GitHub.',
    );
    console.log('   2. If using GitHub CLI, ensure it has the read:packages scope by running:');
    console.log('      gh auth refresh -s read:packages');
    console.log('   3. Then run again: npm run auth');
  }
}

main();

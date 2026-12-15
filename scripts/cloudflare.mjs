// Outils pour l’hébergement Cloudflare de Boussole (voir cloudflare/LISEZ-MOI.md).
//
//   node scripts/cloudflare.mjs build          compile le tableau de bord pour Cloudflare, puis contrôle
//   node scripts/cloudflare.mjs check          contrôle la configuration et le résultat de compilation
//   node scripts/cloudflare.mjs check --deploy idem, et exige l’identifiant réel de la base D1
//   node scripts/cloudflare.mjs gateway-key    crée la clé partagée et la pose sur les deux services
//   node scripts/cloudflare.mjs vapid-key      crée la clé des notifications parent et la pose sur boussole-famille
//
// Rien ici ne déploie. Aucun secret n’est lu, affiché ou écrit dans un fichier.
import { spawnSync } from 'node:child_process';
import { createHash, generateKeyPairSync, randomBytes } from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const at = (...parts) => path.join(root, ...parts);
const PLACEHOLDER_DATABASE = '00000000-0000-4000-8000-000000000000';
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const SECRET_NAME = /KEY|SECRET|TOKEN|PASSWORD|ACCESS_AUD|ACCESS_TEAM/i;
const FAMILLE = 'cloudflare/famille/wrangler.jsonc';
const CONNEXION = 'cloudflare/connexion/wrangler.jsonc';

const [command, ...options] = process.argv.slice(2);
if (command === 'build') build();
else if (command === 'check') check(options.includes('--deploy'));
else if (command === 'gateway-key') gatewayKey();
else if (command === 'vapid-key') vapidKey();
else {
  console.error('Usage : node scripts/cloudflare.mjs build | check [--deploy] | gateway-key | vapid-key');
  process.exit(2);
}

function build() {
  const result = spawnSync(process.execPath, [at('scripts/run-framework.mjs'), 'build'], {
    cwd: root, stdio: 'inherit', env: { ...process.env, BOUSSOLE_HOSTING: 'cloudflare' },
  });
  if (result.error) throw result.error;
  if (result.status !== 0) process.exit(result.status ?? 1);
  check(false);
}

function check(forDeployment) {
  const problems = [];
  const expect = (condition, message) => { if (!condition) problems.push(message); };

  // 1. Fichiers de configuration suivis par Git.
  const famille = readJsonc(FAMILLE);
  const connexion = readJsonc(CONNEXION);
  expect(famille.name === 'boussole-famille', FAMILLE + ' : nom de service inattendu.');
  expect(connexion.name === 'boussole-connexion', CONNEXION + ' : nom de service inattendu.');
  for (const [file, config] of [[FAMILLE, famille], [CONNEXION, connexion]]) {
    expect(config.preview_urls === false, file + ' : preview_urls doit rester à false (une seule adresse à protéger).');
    for (const name of Object.keys(config.vars ?? {})) expect(!SECRET_NAME.test(name), file + ' : « ' + name + ' » ne doit pas figurer dans vars ; utiliser « wrangler secret put ».');
  }
  const database = (famille.d1_databases ?? []).find(item => item.binding === 'DB');
  expect(!!database, FAMILLE + ' : liaison D1 « DB » absente.');
  expect((famille.r2_buckets ?? []).some(item => item.binding === 'BUCKET'), FAMILLE + ' : liaison R2 « BUCKET » absente.');
  if (database) {
    const migrations = path.resolve(path.dirname(at(FAMILLE)), database.migrations_dir ?? 'migrations');
    const files = fs.existsSync(migrations) ? fs.readdirSync(migrations).filter(name => name.endsWith('.sql')) : [];
    expect(migrations === at('drizzle') && files.length >= 4, FAMILLE + ' : migrations_dir doit désigner drizzle/ et ses migrations existantes.');
  }
  expect((connexion.services ?? []).some(item => item.binding === 'PARENT' && item.service === famille.name), CONNEXION + ' : liaison de service PARENT vers ' + famille.name + ' absente.');
  const gateway = fs.readFileSync(at('cloudflare/connexion', connexion.main ?? ''), 'utf8');
  expect(gateway.includes('env.PARENT.fetch('), 'Service de connexion : le relais doit passer par la liaison PARENT.');
  for (const marker of ['chatgpt.site', 'OAI-Sites-Authorization', 'PARENT_SITE_ACCESS']) expect(!gateway.includes(marker), 'Service de connexion : référence à ChatGPT Sites restante (' + marker + ').');
  expect(!/(?<![.\w]|async )fetch\(/.test(gateway),'Service de connexion : aucun appel réseau direct n’est attendu.');

  // 2. Résultat de compilation.
  const builtPath = at('dist/server/wrangler.json');
  if (!fs.existsSync(builtPath)) problems.push('dist/server/wrangler.json absent : lancer « node scripts/cloudflare.mjs build ».');
  else {
    const built = JSON.parse(fs.readFileSync(builtPath, 'utf8'));
    if (built.name !== famille.name) problems.push('dist/ a été compilé pour un autre hébergement (« ' + built.name + ' ») : relancer « node scripts/cloudflare.mjs build ».');
    else {
      expect(typeof built.main === 'string' && fs.existsSync(path.resolve(path.dirname(builtPath), built.main)), 'dist/server : point d’entrée introuvable.');
      const builtDatabase = (built.d1_databases ?? []).find(item => item.binding === 'DB');
      expect(builtDatabase?.database_id === database?.database_id && builtDatabase?.database_name === database?.database_name, 'dist/server : base D1 différente de ' + FAMILLE + ' (recompiler).');
      expect((built.r2_buckets ?? []).some(item => item.binding === 'BUCKET'), 'dist/server : liaison R2 absente.');
      expect((built.compatibility_flags ?? []).includes('nodejs_compat'), 'dist/server : nodejs_compat absent.');
      expect(built.preview_urls === false, 'dist/server : preview_urls doit valoir false.');
      for (const name of Object.keys(built.vars ?? {})) expect(!SECRET_NAME.test(name), 'dist/server : « ' + name + ' » ne doit pas figurer dans vars.');
      const assets = built.assets?.directory ? path.resolve(path.dirname(builtPath), built.assets.directory) : '';
      expect(!!assets && fs.existsSync(assets), 'dist/server : dossier des fichiers statiques introuvable.');
      const server = readScripts(at('dist/server')), client = readScripts(at('dist/client'));
      expect(server.includes('cf-access-jwt-assertion'), 'dist/server : la vérification Cloudflare Access est absente.');
      // Hors ChatGPT Sites, ces en-têtes seraient falsifiables : leur lecture ne doit pas être livrée.
      for (const marker of ['oai-authenticated-user', 'signin-with-chatgpt']) {
        expect(!server.includes(marker), 'dist/server : code de connexion ChatGPT Sites présent (' + marker + ').');
        expect(!client.includes(marker), 'dist/client : code de connexion ChatGPT Sites présent (' + marker + ').');
      }
      for (const apk of ['boussole-android-0.2.0-essai.apk', 'boussole-android-0.3.0-essai.apk', 'boussole-android-0.4.0-essai.apk']) {
        const source = at('public/downloads', apk), copy = at('dist/client/downloads', apk);
        expect(fs.existsSync(source) && fs.existsSync(copy) && hash(source) === hash(copy), 'dist/client : ' + apk + ' absent ou différent de public/downloads.');
      }
    }
  }

  // 3. Avant un déploiement réel.
  const placeholder = !database || database.database_id === PLACEHOLDER_DATABASE || !UUID.test(database.database_id ?? '');
  if (forDeployment && placeholder) problems.push(FAMILLE + ' : database_id n’est pas renseigné (« wrangler d1 create boussole-famille »).');

  if (problems.length) {
    console.error('Contrôle Cloudflare : ' + problems.length + ' problème(s).');
    for (const problem of problems) console.error(' - ' + problem);
    process.exit(1);
  }
  console.log('Contrôle Cloudflare réussi : configuration sans secret, connexion parent Cloudflare Access seule, APK 0.2.0, 0.3.0 et 0.4.0 présents.');
  if (!forDeployment && placeholder) console.log('Rappel : database_id est encore l’identifiant fictif ; « check --deploy » le refusera.');
}

function gatewayKey() {
  const wrangler = at('node_modules/wrangler/bin/wrangler.js');
  if (!fs.existsSync(wrangler)) { console.error('wrangler introuvable : installer les dépendances du projet.'); process.exit(1); }
  // 43 caractères aléatoires, transmis directement à Cloudflare : jamais affichés ni enregistrés.
  const key = randomBytes(32).toString('base64url');
  for (const worker of ['boussole-famille', 'boussole-connexion']) {
    const result = spawnSync(process.execPath, [wrangler, 'secret', 'put', 'BOUSSOLE_GATEWAY_KEY', '--name', worker], {
      cwd: root, input: key, stdio: ['pipe', 'inherit', 'inherit'],
    });
    if (result.error || result.status !== 0) {
      console.error('Échec pour ' + worker + '. Relancer la commande : elle remplace la clé sur les deux services.');
      process.exit(result.status ?? 1);
    }
  }
  console.log('Clé partagée posée sur boussole-famille et boussole-connexion.');
}

function vapidKey() {
  const wrangler = at('node_modules/wrangler/bin/wrangler.js');
  if (!fs.existsSync(wrangler)) { console.error('wrangler introuvable : installer les dépendances du projet.'); process.exit(1); }
  // Clé P-256 (VAPID, RFC 8292) au format JWK, transmise directement à Cloudflare : jamais affichée ni enregistrée.
  // La remplacer oblige chaque appareil du parent à réactiver les notifications.
  const jwk = generateKeyPairSync('ec', { namedCurve: 'P-256' }).privateKey.export({ format: 'jwk' });
  const result = spawnSync(process.execPath, [wrangler, 'secret', 'put', 'BOUSSOLE_VAPID_PRIVATE_KEY', '--name', 'boussole-famille'], {
    cwd: root, input: JSON.stringify(jwk), stdio: ['pipe', 'inherit', 'inherit'],
  });
  if (result.error || result.status !== 0) { console.error('Échec : la clé n’a pas été posée. Relancer la commande.'); process.exit(result.status ?? 1); }
  console.log('Clé des notifications posée sur boussole-famille. Réactivez les notifications sur chaque appareil déjà abonné.');
}

function hash(file) { return createHash('sha256').update(fs.readFileSync(file)).digest('hex'); }

function readScripts(directory) {
  let text = '';
  if (!fs.existsSync(directory)) return text;
  for (const item of fs.readdirSync(directory, { withFileTypes: true })) {
    const full = path.join(directory, item.name);
    if (item.isDirectory()) text += readScripts(full);
    else if (/\.(js|mjs|html|json)$/.test(item.name)) text += fs.readFileSync(full, 'utf8').toLowerCase();
  }
  return text;
}

// JSON avec commentaires : retire // et /* */ hors des chaînes.
function readJsonc(relative) {
  const source = fs.readFileSync(at(relative), 'utf8');
  let output = '', inString = false;
  for (let index = 0; index < source.length; index++) {
    const character = source[index], next = source[index + 1];
    if (inString) {
      output += character;
      if (character === '\\') output += source[++index] ?? '';
      else if (character === '"') inString = false;
    } else if (character === '"') { inString = true; output += character; }
    else if (character === '/' && next === '/') { while (index < source.length && source[index] !== '\n') index++; output += '\n'; }
    else if (character === '/' && next === '*') { index = source.indexOf('*/', index + 2); if (index < 0) break; index++; }
    else output += character;
  }
  return JSON.parse(output);
}

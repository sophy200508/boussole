// Service de connexion des appareils — version Cloudflare.
//
// Même rôle et mêmes limites que la version ChatGPT Sites : n’accepter que
// POST /pair et POST /sync, borner la taille et le débit, ne transmettre que les
// en-têtes utiles. Différence : le tableau de bord parent est joint par la liaison
// de service PARENT (interne à Cloudflare), sans adresse publique ni jeton d’accès
// au site. Le parent vérifie toujours X-Boussole-Gateway-Key.

// Nom fictif : une liaison de service ne résout aucun nom et ne sort pas sur Internet.
const PARENT_BASE = 'https://parent.boussole.internal';
const reply = (body, status = 200) => Response.json(body, { status, headers: { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' } });

// Borne le travail avant de lire le corps ; des limites persistantes existent aussi côté parent.
const recentClients = new Map();
function allowClient(address) {
  const now = Date.now();
  for (const [key, value] of recentClients) if (value.until <= now) recentClients.delete(key);
  const current = recentClients.get(address);
  if (current) { current.hits++; return current.hits <= 60; }
  if (recentClients.size >= 2048) return false;
  recentClients.set(address, { until: now + 60000, hits: 1 }); return true;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === 'GET' && url.pathname === '/') return reply({ service: 'Boussole — connexion des appareils', information: 'L’activité familiale est accessible uniquement dans votre espace parent privé.' });
    if (request.method !== 'POST' || !['/pair', '/sync'].includes(url.pathname) || url.search) return reply({ error: 'Adresse inconnue.' }, 404);
    const key = typeof env.BOUSSOLE_GATEWAY_KEY === 'string' ? env.BOUSSOLE_GATEWAY_KEY.trim() : '';
    if (typeof env.PARENT?.fetch !== 'function' || key.length < 32) return reply({ error: 'La connexion des appareils n’est pas encore activée.' }, 503);
    if (!request.headers.get('content-type')?.includes('application/json')) return reply({ error: 'Format JSON requis.' }, 415);
    const authorization = request.headers.get('authorization');
    if (url.pathname === '/sync' && !/^Bearer [A-Za-z0-9_-]{43}$/.test(authorization ?? '')) return reply({ error: 'Appareil non associé.' }, 401);
    const address = (request.headers.get('cf-connecting-ip') ?? 'unknown').slice(0, 128);
    if (!allowClient(address)) return reply({ error: 'Trop de demandes. Réessayez dans une minute.' }, 429);
    const max = url.pathname === '/pair' ? 4096 : 4 * 1024 * 1024 + 256 * 1024;
    if (Number(request.headers.get('content-length')) > max) return reply({ error: 'Données trop volumineuses.' }, 413);
    const reader = request.body?.getReader(); if (!reader) return reply({ error: 'Corps de requête requis.' }, 400);
    const chunks = []; let size = 0;
    try {
      while (true) { const { done, value } = await reader.read(); if (done) break; size += value.byteLength; if (size > max) { await reader.cancel(); return reply({ error: 'Données trop volumineuses.' }, 413); } chunks.push(value); }
    } catch { return reply({ error: 'Transfert interrompu.' }, 400); } finally { reader.releaseLock(); }
    const body = new Uint8Array(size); let offset = 0; for (const chunk of chunks) { body.set(chunk, offset); offset += chunk.byteLength; }
    // Rien de ce que l’appareil envoie en en-tête n’est recopié, sauf son propre jeton pour /sync.
    const headers = new Headers({ 'Content-Type': 'application/json', 'X-Boussole-Gateway-Key': key, 'X-Boussole-Client-Address': address });
    if (url.pathname === '/sync') headers.set('Authorization', authorization);
    try {
      const response = await env.PARENT.fetch(PARENT_BASE + '/api/device' + url.pathname, { method: 'POST', headers, body, redirect: 'manual', signal: AbortSignal.timeout(25000) });
      if (response.status >= 300 && response.status < 400 || !response.headers.get('content-type')?.includes('application/json')) return reply({ error: 'Connexion parent momentanément indisponible.' }, 503);
      return new Response(response.body, { status: response.status, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' } });
    } catch { return reply({ error: 'Connexion parent momentanément indisponible. Réessayez plus tard.' }, 503); }
  },
};

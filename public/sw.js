// Boussole · service de notifications du tableau de bord parent (0.8).
// Affiche les notifications Web Push (demandes de temps en plus) et ouvre le tableau de bord au toucher.
// Aucune mise en cache, aucune interception des requêtes : le tableau de bord reste toujours à jour.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()));

self.addEventListener('push', event => {
  let data = {};
  try { data = event.data ? event.data.json() : {}; } catch { data = {}; }
  const title = typeof data.title === 'string' && data.title ? data.title : 'Boussole';
  const url = typeof data.url === 'string' && data.url.startsWith('/') && !data.url.startsWith('//') ? data.url : '/#mobile';
  // Safari exige qu’une notification soit affichée à chaque message reçu.
  event.waitUntil(self.registration.showNotification(title, {
    body: typeof data.body === 'string' ? data.body : 'Ouvrez le tableau de bord.',
    tag: typeof data.tag === 'string' ? data.tag : undefined,
    icon: '/icons/boussole-192.png',
    badge: '/icons/boussole-192.png',
    lang: 'fr',
    data: { url },
  }));
});

self.addEventListener('notificationclick', event => {
  event.notification.close();
  const target = new URL(event.notification.data && event.notification.data.url || '/#mobile', self.location.origin);
  event.waitUntil((async () => {
    const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const client of windows) {
      if (new URL(client.url).origin !== self.location.origin) continue;
      await client.focus();
      if ('navigate' in client) { try { await client.navigate(target.href); } catch { /* page déjà ouverte : focus suffit */ } }
      return;
    }
    await self.clients.openWindow(target.href);
  })());
});

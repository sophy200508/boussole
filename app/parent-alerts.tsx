'use client';
import { useCallback, useEffect, useState } from 'react';
import { BellRing, BellOff, LoaderCircle, Send, Share } from 'lucide-react';
import { toast } from 'sonner';
import { Button } from '@/components/ui/button';

// 0.8 : notification sur le téléphone ou l’ordinateur du parent quand un enfant demande du temps en plus.
// Chaque navigateur s’abonne séparément (iPhone, ordinateur…) ; l’abonnement reste sur cet appareil.
type State =
  | { kind: 'loading' }
  | { kind: 'unsupported'; ios: boolean }
  | { kind: 'server-off' }
  | { kind: 'denied' }
  | { kind: 'off'; publicKey: string }
  | { kind: 'on'; publicKey: string; endpoint: string; label: string }
  | { kind: 'error'; message: string };

export function ParentAlertsCard() {
  const [state, setState] = useState<State>({ kind: 'loading' }), [busy, setBusy] = useState(false);

  const refresh = useCallback(async () => {
    const ios = isIos();
    if (!('serviceWorker' in navigator) || !('PushManager' in window) || !('Notification' in window)) { setState({ kind: 'unsupported', ios: ios && !standalone() }); return; }
    try {
      const config = await api<{ enabled: boolean; publicKey: string | null }>('GET');
      if (!config.enabled || !config.publicKey) { setState({ kind: 'server-off' }); return; }
      const registration = await navigator.serviceWorker.register('/sw.js', { scope: '/' });
      if (Notification.permission === 'denied') { setState({ kind: 'denied' }); return; }
      const subscription = await registration.pushManager.getSubscription();
      if (!subscription || !sameKey(subscription, config.publicKey)) { setState({ kind: 'off', publicKey: config.publicKey }); return; }
      const status = await api<{ subscribed: boolean; label: string | null }>('POST', { action: 'status', endpoint: subscription.endpoint });
      setState(status.subscribed ? { kind: 'on', publicKey: config.publicKey, endpoint: subscription.endpoint, label: status.label ?? deviceLabel() } : { kind: 'off', publicKey: config.publicKey });
    } catch (error) { setState({ kind: 'error', message: error instanceof Error ? error.message : 'Notifications indisponibles.' }); }
  }, []);
  useEffect(() => { void refresh(); }, [refresh]);

  async function enable(publicKey: string) {
    setBusy(true);
    try {
      // Demandée tout de suite, dans le geste du parent : Safari refuse sinon.
      const permission = await Notification.requestPermission();
      if (permission !== 'granted') { setState(permission === 'denied' ? { kind: 'denied' } : { kind: 'off', publicKey }); return; }
      const registration = await navigator.serviceWorker.ready;
      const existing = await registration.pushManager.getSubscription();
      if (existing && !sameKey(existing, publicKey)) await existing.unsubscribe();
      const subscription = (existing && sameKey(existing, publicKey) ? existing : null) ?? await registration.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: decode(publicKey) });
      const keys = subscription.toJSON().keys ?? {};
      const label = deviceLabel();
      await api('POST', { action: 'subscribe', endpoint: subscription.endpoint, keys: { p256dh: keys.p256dh ?? '', auth: keys.auth ?? '' }, label });
      setState({ kind: 'on', publicKey, endpoint: subscription.endpoint, label });
      toast.success('Notifications activées sur cet appareil.');
    } catch (error) { toast.error(error instanceof Error ? error.message : 'Activation impossible.'); }
    finally { setBusy(false); }
  }

  async function test(endpoint: string) {
    setBusy(true);
    try { await api('POST', { action: 'test', endpoint }); toast.success('Essai envoyé : la notification arrive dans quelques secondes.'); }
    catch (error) { toast.error(error instanceof Error ? error.message : 'Essai impossible.'); void refresh(); }
    finally { setBusy(false); }
  }

  async function disable(endpoint: string, publicKey: string) {
    setBusy(true);
    try {
      await api('POST', { action: 'unsubscribe', endpoint });
      const subscription = await (await navigator.serviceWorker.ready).pushManager.getSubscription();
      await subscription?.unsubscribe();
      setState({ kind: 'off', publicKey });
      toast.success('Cet appareil ne sera plus prévenu.');
    } catch (error) { toast.error(error instanceof Error ? error.message : 'Désactivation impossible.'); }
    finally { setBusy(false); }
  }

  return <section className="panel parent-alerts">
    <div className="panel-heading"><div><h2><BellRing size={20}/> Être prévenu sur cet appareil</h2><p>Une notification quand un enfant demande du temps en plus depuis l’écran de pause. À activer sur chaque appareil où vous voulez la recevoir (iPhone, ordinateur).</p></div>
      {state.kind === 'on' && <span className="status-badge green">Activées · {state.label}</span>}
      {state.kind === 'off' && <span className="status-badge neutral">Désactivées ici</span>}
    </div>
    {state.kind === 'loading' && <p className="parent-alerts-note"><LoaderCircle className="animate-spin" size={16}/> Vérification…</p>}
    {state.kind === 'unsupported' && (state.ios
      ? <p className="parent-alerts-note"><Share size={16}/> Sur iPhone, les notifications ne fonctionnent que depuis l’écran d’accueil : dans Safari, touchez <strong>Partager</strong> puis <strong>Sur l’écran d’accueil</strong>, ouvrez Boussole depuis la nouvelle icône, connectez-vous, puis revenez ici (iOS 16.4 ou plus récent).</p>
      : <p className="parent-alerts-note">Ce navigateur ne reçoit pas les notifications Web. Essayez Chrome, Edge, Firefox ou Safari récent.</p>)}
    {state.kind === 'server-off' && <p className="parent-alerts-note">Les notifications ne sont pas encore activées sur le serveur Boussole.</p>}
    {state.kind === 'denied' && <p className="parent-alerts-note"><BellOff size={16}/> Les notifications sont bloquées pour ce site. Autorisez-les dans les réglages du navigateur (sur iPhone : Réglages › Notifications › Boussole), puis actualisez la page.</p>}
    {state.kind === 'error' && <p className="parent-alerts-note">{state.message} <button className="text-link" onClick={() => void refresh()}>Réessayer</button></p>}
    {state.kind === 'off' && <div className="android-actions"><Button onClick={() => void enable(state.publicKey)} disabled={busy}>{busy ? <LoaderCircle className="animate-spin" size={16}/> : <BellRing size={16}/>}Activer les notifications</Button></div>}
    {state.kind === 'on' && <div className="android-actions"><Button variant="outline" onClick={() => void test(state.endpoint)} disabled={busy}>{busy ? <LoaderCircle className="animate-spin" size={16}/> : <Send size={16}/>}Envoyer un essai</Button><Button variant="outline" onClick={() => void disable(state.endpoint, state.publicKey)} disabled={busy}><BellOff size={16}/>Désactiver ici</Button></div>}
    <p className="parent-alerts-privacy">Le contenu (prénom, durée, application) est chiffré pour cet appareil seulement : le service de notification d’Apple, Google, Mozilla ou Microsoft le transporte sans pouvoir le lire. Une demande ne déclenche qu’une notification, au plus tard à la synchronisation suivante du Samsung (en général moins d’une minute).</p>
  </section>;
}

async function api<T = unknown>(method: 'GET' | 'POST', body?: unknown): Promise<T> {
  const response = await fetch('/api/push', { method, credentials: 'same-origin', headers: body ? { 'content-type': 'application/json' } : undefined, body: body ? JSON.stringify(body) : undefined });
  const data = await response.json().catch(() => ({})) as T & { error?: string };
  if (!response.ok) throw new Error(data.error ?? 'Notifications momentanément indisponibles.');
  return data;
}

function isIos() { return /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.userAgent.includes('Macintosh') && navigator.maxTouchPoints > 1); }
function standalone() { return window.matchMedia('(display-mode: standalone)').matches || (navigator as Navigator & { standalone?: boolean }).standalone === true; }

/** Nom affiché de cet appareil, tiré du navigateur (aucune autre information transmise). */
function deviceLabel() {
  const ua = navigator.userAgent;
  if (/iPhone/.test(ua)) return 'iPhone';
  if (/iPad/.test(ua) || (ua.includes('Macintosh') && navigator.maxTouchPoints > 1)) return 'iPad';
  if (/Android/.test(ua)) return 'Android';
  if (/Windows/.test(ua)) return 'Ordinateur Windows';
  if (/Macintosh/.test(ua)) return 'Mac';
  return 'Ordinateur';
}

function sameKey(subscription: PushSubscription, publicKey: string) {
  const key = subscription.options.applicationServerKey;
  if (!key) return false;
  const bytes = new Uint8Array(key), expected = decode(publicKey);
  return bytes.length === expected.length && bytes.every((byte, index) => byte === expected[index]);
}

function decode(value: string): Uint8Array<ArrayBuffer> {
  const text = atob(value.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (value.length % 4)) % 4));
  return Uint8Array.from(text, character => character.charCodeAt(0));
}

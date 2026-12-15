'use client';
import { useEffect, useState } from 'react';
import { Download, Info, Link2, LoaderCircle, MapPin, Plus, RefreshCw, Shield, Smartphone, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Switch } from '@/components/ui/switch';
import { AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogFooter, AlertDialogHeader, AlertDialogTitle } from '@/components/ui/alert-dialog';
import type { SavedChild } from '@/lib/model';
import { devicePolicySchema, deviceWarnings, supportsLocation, supportsScreenTime, type DevicePolicy, type LinkedDevice } from '@/lib/device-model';
import type { AndroidReport, AndroidSummary } from '@/lib/android-report';
import { ReportView } from './android-panel';
import { ScreenTimeSettings, screenTimeStatus } from './device-screen-time';
import { duration, ExtraTimeRequest, ExtraTimeSettings } from './device-extra-time';
import { ParentAlertsCard } from './parent-alerts';

type DeviceResponse = { id?: string; devices?: LinkedDevice[]; connection?: { url: string; enabled: boolean }; code?: string; expiresAt?: number; url?: string; policy?: DevicePolicy; error?: string };
async function deviceRequest(path: string, body?: unknown, signal?: AbortSignal): Promise<DeviceResponse> {
  const response = await fetch('/api/devices' + path, { ...(body ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) } : {}), cache: 'no-store', signal });
  const value = await response.json() as DeviceResponse;
  if (!response.ok) throw new Error(value.error || 'Connexion au compte parent indisponible.'); return value;
}
const when = (at: number | null) => at ? new Date(at).toLocaleString('fr-FR', { dateStyle: 'medium', timeStyle: 'short' }) : 'Pas encore connecté';
export function AutomaticAndroidPage({ child, demo, onCreate, onDeleteProfile }: { child?: SavedChild | null; demo: boolean; onCreate: () => void; onDeleteProfile?: () => void }) {
  return <>
    <div className="device-hero android-hero"><span className="device-symbol"><Smartphone size={42}/></span><div><span className="eyebrow">SAMSUNG ENFANT · IPHONE / IPAD PARENT</span><h2>Un lien avec chaque appareil.</h2><p>Une association initiale, puis des échanges automatiques lorsque le Samsung dispose d’Internet et qu’Android autorise l’exécution de Boussole.</p><span className="status-badge neutral">Version 0.7 d’essai · Autorisations visibles sur le Samsung</span></div></div>
    {!demo && <ParentAlertsCard/>}
    {demo ? <section className="panel"><p>Quittez le mode exemple pour associer les appareils de votre famille.</p></section> : child ? <DevicesForChild key={child.id} child={child} onDeleteProfile={onDeleteProfile}/> : <section className="panel android-empty"><Link2 size={32}/><h2>Associer un Samsung à votre enfant</h2><p>Créez d’abord son profil. Chaque téléphone ou tablette recevra sa propre association.</p><Button onClick={onCreate}><Plus size={16}/>Créer le profil enfant</Button></section>}
    <details className="panel android-help"><summary>Installation sur vos Samsung et fonctionnement</summary><ol className="verification-list"><li>Téléchargez la nouvelle application et transférez-la sur le Galaxy S22 ou la Tab S8 Ultra.<p><a className="android-download" href="/downloads/boussole-android-0.4.0-essai.apk" download><Download size={17}/>Application Android 0.4 (.apk)</a></p><p className="android-privacy">La version 0.4 ajoute la durée d’utilisation par application. Elle s’installe par-dessus la version 0.3 ou 0.2 en conservant l’association ; le détail n’est transmis qu’après lecture de la nouveauté sur le Samsung, avec votre enfant. Versions précédentes : <a href="/downloads/boussole-android-0.3.0-essai.apk" download>Application Android 0.3 (.apk)</a>, <a href="/downloads/boussole-android-0.2.0-essai.apk" download>Application Android 0.2 (.apk)</a>.</p></li><li>Dans cet espace parent, sélectionnez l’enfant et touchez « Associer un appareil ». Un code valable dix minutes s’affiche.</li><li>Sur le Samsung, ouvrez l’association au compte parent. Saisissez l’adresse de connexion et ce code, puis définissez votre code parental local.</li><li>Présentez à votre enfant les informations transmises. Autorisez les accès souhaités et les notifications de Boussole. Pour le blocage des applications et les limites horaires, activez le service d’accessibilité proposé ; pour la durée quotidienne, la durée par application et les limites par application, autorisez aussi l’accès aux statistiques d’usage ; pour les appels, activez les rôles téléphoniques.</li><li>Les prochains échanges se feront automatiquement. Le service vise un passage toutes les quinze minutes ; veille, économie de batterie et absence de réseau peuvent allonger ce délai.</li></ol><p className="muted-callout">Le S22 peut fournir les appels/SMS si les permissions sont accordées. La Tab S8 Ultra Wi-Fi n’a pas de ligne mobile propre. Les règles déjà reçues restent locales lorsque l’appareil est hors connexion. Une nouvelle règle attend sa prochaine synchronisation.</p></details>
    <div className="info-box"><Info size={20}/><p><strong>Couverture de cette version :</strong> connexion automatique, appels sortants et SMS accessibles, durée YouTube, liste de numéros et applications à bloquer, limites horaires Android (durée quotidienne estimée, plages autorisées, pause et limites par application), et — nouveauté de la version 0.4, à vérifier sur vos appareils — durée d’utilisation estimée par application, jour par jour sur 7 jours, sans détail de ce qui est fait dans les applications. Version 0.6, à vérifier sur vos appareils : dernière position du Samsung, seulement si vous l’activez appareil par appareil, relevée aux synchronisations (pas d’historique des trajets, pas de suivi en direct, pas de zones ni d’alerte d’arrivée). Version 0.7, à vérifier sur vos appareils : demande de temps en plus depuis l’écran de pause du Samsung, que vous accordez ou refusez ici (la demande s’affiche sur cette page après la synchronisation du Samsung ; nouveauté 0.8, une notification peut aussi vous prévenir sur votre iPhone ou votre ordinateur, voir « Être prévenu sur cet appareil »). Le filtrage Web Android, les alertes sur les réseaux sociaux et le suivi détaillé des vidéos YouTube ne sont pas encore implémentés. Boussole n’a pas encore toutes les fonctions de Qustodio.</p></div>
  </>;
}
function DevicesForChild({ child, onDeleteProfile }: { child: SavedChild; onDeleteProfile?: () => void }) {
  const [devices, setDevices] = useState<LinkedDevice[]>([]), [connection, setConnection] = useState({ url: '', enabled: false });
  const [loading, setLoading] = useState(true), [version, setVersion] = useState(0), [error, setError] = useState(''), [pair, setPair] = useState<DeviceResponse | null>(null), [creating, setCreating] = useState(false), [removingId, setRemovingId] = useState('');
  useEffect(() => {
    const controller = new AbortController();
    const refresh = () => { void deviceRequest('?childId=' + child.id, undefined, controller.signal).then(data => { setDevices(data.devices ?? []); setConnection(data.connection ?? { url: '', enabled: false }); }).catch(e => { if (!controller.signal.aborted) setError((e as Error).message); }).finally(() => { if (!controller.signal.aborted) setLoading(false); }); };
    refresh(); const timer = window.setInterval(() => { if (document.visibilityState === 'visible') refresh(); }, 30000);
    return () => { controller.abort(); clearInterval(timer); };
  }, [child.id, version]);
  async function associate() {
    setCreating(true); setError('');
    try { setPair(await deviceRequest('', { action: 'pairCode', childId: child.id })); setVersion(v => v + 1); }
    catch (e) { setError((e as Error).message); } finally { setCreating(false); }
  }
  // Un code d’association inutilisé n’a rien à effacer : il est supprimé sans confirmation.
  async function removePending(id: string) {
    setRemovingId(id); setError('');
    try { await deviceRequest('', { action: 'remove', id }); if (pair?.id === id) setPair(null); setVersion(v => v + 1); }
    catch (e) { setError((e as Error).message); } finally { setRemovingId(''); }
  }
  const waiting = devices.filter(d => !d.paired && !d.revoked), now = Date.now();
  return <>
    <section className="panel"><div className="panel-heading"><div><h2>Les Samsung de {child.name}</h2><p>Les données et les règles se mettent à jour au prochain échange automatique.</p></div><div className="android-actions"><Button variant="outline" onClick={() => { setError(''); setVersion(v => v + 1); }} disabled={loading}><RefreshCw size={16}/>Actualiser l’affichage</Button><Button onClick={() => void associate()} disabled={loading || creating || !connection.enabled}>{creating ? <LoaderCircle className="animate-spin" size={16}/> : <Plus size={16}/>}Associer un appareil</Button></div></div>
      {!loading && !connection.enabled && <p className="android-warning">La connexion automatique est préparée. Le service de liaison doit encore être activé avant d’associer un Samsung.</p>}
      {error && <p role="alert" className="android-error">{error}</p>}
      {pair?.code && <div className="pair-box"><h3>À saisir une seule fois sur le Samsung</h3><label>Adresse de connexion<Input value={pair.url ?? connection.url} readOnly onFocus={e => e.target.select()}/></label><label>Code d’association<strong className="pair-code">{pair.code}</strong></label><p>Valable jusqu’au {when(pair.expiresAt ?? null)}. Ce code associe cet appareil au profil de <strong>{child.name}</strong>. Gardez-le privé.</p><Button variant="outline" onClick={() => setPair(null)}>Masquer le code</Button></div>}
      {loading ? <p role="status">Chargement des appareils…</p> : !devices.some(d => d.paired && !d.revoked) && <div className="android-empty"><Smartphone size={30}/><h3>Aucun Samsung connecté</h3><p>Après l’association dans l’application, sa dernière connexion et son activité apparaîtront ici. Aucun fichier d’activité à envoyer.</p></div>}
      {waiting.length > 0 && <div className="device-pending"><h3>Codes d’association non utilisés</h3><p className="android-privacy">Un code expire dix minutes après sa création. Supprimez ceux qui ne servent plus : cela ne touche aucun Samsung déjà associé.</p><ul>{waiting.map(p => { const expired = (p.pairExpiresAt ?? 0) <= now; return <li key={p.id}><span><strong>{expired ? 'Code expiré' : 'Code en attente'}</strong> · créé le {when(p.createdAt)}{!expired && <> · valable jusqu’au {when(p.pairExpiresAt)}</>}</span><Button variant="outline" size="sm" onClick={() => void removePending(p.id)} disabled={removingId === p.id}>{removingId === p.id ? <LoaderCircle className="animate-spin" size={16}/> : <Trash2 size={16}/>}{expired ? 'Supprimer' : 'Annuler ce code'}</Button></li>; })}</ul></div>}
    </section>
    {devices.filter(d => d.paired && !d.revoked).map(device => <DeviceCard key={device.id} device={device} childId={child.id} profile={{ name: child.name, dailyMinutes: child.dailyMinutes }} refresh={() => setVersion(v => v + 1)}/>)}
    <p className="android-privacy">L’activité envoyée automatiquement est conservée dans votre espace privé. Elle peut contenir les numéros et le texte des SMS. « Réglages → Effacer les rapports » efface l’activité enregistrée. « Supprimer cet appareil » arrête ses prochains envois et efface l’activité reçue de cet appareil.</p>
    {onDeleteProfile && <section className="panel android-profile-danger"><div className="danger-row"><div><strong>Supprimer le profil de {child.name}</strong><p>Supprime ce profil enfant, ses règles et ses rapports, ainsi que ses Samsung associés et l’activité reçue d’eux. Les règles déjà reçues restent actives sur les Samsung jusqu’à leur retrait sur place (code parental) ou la désinstallation de Boussole.</p></div><Button variant="outline" className="text-destructive" onClick={onDeleteProfile}><Trash2 size={16}/>Supprimer le profil</Button></div></section>}
  </>;
}
function DeviceCard({ device: d, childId, profile, refresh }: { device: LinkedDevice; childId: string; profile?: { name: string; dailyMinutes: number[] }; refresh: () => void }) {
  const [draft, setDraft] = useState(d.policy), [numbers, setNumbers] = useState(d.policy.calls.numbers.join('\n')), [search, setSearch] = useState(''), [dirty, setDirty] = useState(false), [saving, setSaving] = useState(false), [error, setError] = useState(''), [notice, setNotice] = useState(''), [removing, setRemoving] = useState(false), [activity, setActivity] = useState(false);
  useEffect(() => { if (!dirty && d.policy.revision >= draft.revision) { setDraft(d.policy); setNumbers(d.policy.calls.numbers.join('\n')); } }, [d.policy, dirty, draft.revision]);
  function change(policy: DevicePolicy) { setDraft(policy); setDirty(true); setNotice(''); }
  async function save(next: DevicePolicy = draft) {
    setError(''); setSaving(true);
    try {
      const list = [...new Set(numbers.split(/[\n;,]+/).map(s => s.replace(/[\s().-]/g, '')).filter(Boolean))];
      // Une pause déjà terminée n’a plus à être transmise.
      const valid = devicePolicySchema.safeParse({ ...next, calls: { ...next.calls, numbers: list }, screenTime: { ...next.screenTime, pauseUntil: next.screenTime.pauseUntil > Date.now() ? next.screenTime.pauseUntil : 0 } });
      if (!valid.success) throw new Error(valid.error.issues[0]?.path[0] === 'screenTime' ? 'Vérifiez les limites horaires : pour chaque plage, l’heure de fin doit être après l’heure de début ; quatre plages au plus par jour ; cinquante applications au plus par catégorie.' : 'Vérifiez les numéros : un numéro complet de 8 à 15 chiffres par ligne, de préférence avec son indicatif international (+33, par exemple). Maximum 100 numéros et 200 applications.');
      const result = await deviceRequest('', { action: 'policy', id: d.id, expectedRevision: next.revision, policy: valid.data });
      setDraft(result.policy!); setNumbers(result.policy!.calls.numbers.join('\n')); setDirty(false); setNotice('Règles enregistrées. En attente de réception sur le Samsung.'); refresh();
    } catch (e) { setError((e as Error).message); } finally { setSaving(false); }
  }
  /** 0.7 : réponse à une demande de temps en plus, ou temps donné sans demande. Les modifications non enregistrées des autres règles sont gardées. */
  async function answer(decision: 'granted' | 'refused', minutes: number, requestId: string | null) {
    setError(''); setNotice(''); setSaving(true);
    try {
      const result = await deviceRequest('', { action: 'extraTime', id: d.id, expectedRevision: Math.max(d.policy.revision, draft.revision), decision, minutes, requestId });
      setDraft(current => ({ ...current, revision: result.policy!.revision, extraTime: result.policy!.extraTime }));
      setNotice(decision === 'granted' ? 'Temps en plus accordé : ' + duration(minutes) + '. Il commencera quand le Samsung recevra votre réponse, à sa prochaine synchronisation.' : 'Demande refusée. Votre enfant le verra sur le Samsung à sa prochaine synchronisation.'); refresh();
    } catch (e) { setError((e as Error).message); } finally { setSaving(false); }
  }
  async function remove() {
    setSaving(true); setError(''); try { await deviceRequest('', { action: 'remove', id: d.id }); refresh(); } catch (e) { setError((e as Error).message); } finally { setSaving(false); setRemoving(false); }
  }
  const received = d.appliedRevision >= d.policyRevision, timeStatus = screenTimeStatus(d, draft.screenTime, Date.now(), dirty);
  const timeRules = draft.screenTime.enabled || draft.screenTime.pauseUntil > Date.now();
  const warnings = deviceWarnings(d, Date.now()), protection = d.status.uninstallProtection;
  return <section className="panel linked-device"><div className="panel-heading"><div><h2><Smartphone size={21}/>{d.deviceLabel}</h2><p>Dernier contact : {when(d.lastSeenAt)}</p><p>Activité datée du : {when(d.lastReportAt)}</p></div><div className="device-heading-actions"><span className={'status-badge ' + (received ? 'green' : 'orange')}>{received ? 'Règles reçues par le Samsung' : 'Nouvelles règles en attente'}</span><Button variant="outline" size="sm" onClick={() => setRemoving(true)} disabled={saving}><Trash2 size={16}/>Supprimer cet appareil</Button></div></div>
    {warnings.length > 0 && <div className="device-warnings">{warnings.map(w => <p key={w.title} role={w.level === 'red' ? 'alert' : 'status'} className={'android-warning' + (w.level === 'red' ? ' android-error' : '')}><strong>{w.title}.</strong> {w.detail}</p>)}</div>}
    <ExtraTimeRequest device={d} busy={saving} onAnswer={(decision, minutes, requestId) => void answer(decision, minutes, requestId)}/>
    <div className="device-access"><span>Appels entrants : {d.status.callIncomingRole ? 'rôle activé' : 'rôle non activé ou indisponible'}</span><span>Appels sortants : {d.status.callOutgoingRole ? 'rôle activé' : 'rôle non activé ou indisponible'}</span><span>Filtre des contacts enregistrés : {d.status.contactsPermission ? 'accès aux contacts accordé' : 'accès aux contacts à autoriser'}</span><span>Blocage des applications : {d.status.accessibilityEnabled ? 'service activé' : 'à activer sur le Samsung'}</span><span>Limites horaires : {timeRules ? timeStatus.title.toLocaleLowerCase('fr-FR') : 'aucune en vigueur'}</span>{supportsScreenTime(d.status.appVersion) && <span>Statistiques d’usage : {d.status.usageAccess ? 'accès accordé' : 'accès à autoriser sur le Samsung'}</span>}<span>Protection contre la désinstallation : {protection === 'active' ? 'activée' : protection === 'removed' ? 'retirée sur le Samsung' : protection === 'off' ? 'non activée' : 'disponible à partir de la version 0.5'}</span><span>Localisation : {d.policy.location?.enabled ? 'activée' : 'désactivée'}</span><span>Application Boussole : {d.status.appVersion ? 'version ' + d.status.appVersion : 'version non communiquée'}</span></div>
    <details className="android-help"><summary>Régler les blocages de cet appareil</summary><div className="device-rule"><div><strong>Bloquer les numéros de la liste</strong><p>Appels téléphoniques entrants et sortants, selon les rôles activés. Les urgences restent accessibles.</p></div><Switch checked={draft.calls.enabled} onCheckedChange={enabled => change({ ...draft, calls: { ...draft.calls, enabled } })} aria-label="Activer la liste de numéros bloqués"/></div><label className="device-numbers">Numéros complets, un par ligne<textarea rows={4} value={numbers} onChange={e => { setNumbers(e.target.value); setDirty(true); setNotice(''); }} placeholder="+33612345678"/></label><div className="device-rule"><div><strong>Bloquer les applications sélectionnées</strong><p>Un écran Boussole s’affiche à leur ouverture lorsque le service d’accessibilité est activé.</p></div><Switch checked={draft.apps.enabled} onCheckedChange={enabled => change({ ...draft, apps: { ...draft.apps, enabled } })} aria-label="Activer la liste des applications bloquées"/></div><Input aria-label="Rechercher une application installée" placeholder="Rechercher une application…" value={search} onChange={e => setSearch(e.target.value)}/><div className="device-app-list">{d.apps.filter(app => app.label.toLocaleLowerCase('fr-FR').includes(search.toLocaleLowerCase('fr-FR'))).map(app => <label key={app.packageName}><input type="checkbox" checked={draft.apps.blockedPackages.includes(app.packageName)} onChange={e => change({ ...draft, apps: { ...draft.apps, blockedPackages: e.target.checked ? [...draft.apps.blockedPackages, app.packageName] : draft.apps.blockedPackages.filter(p => p !== app.packageName) } })}/><span>{app.label}</span></label>)}</div>{!d.apps.length && <p className="android-privacy">La liste des applications apparaîtra après une synchronisation du Samsung.</p>}<p className="android-privacy">Les fonctions système essentielles restent accessibles. Le retrait du service d’accessibilité ou la désinstallation de Boussole désactive cette protection.</p></details>
    <details className="android-help"><summary>Régler le temps d’écran de cet appareil{!d.policy.screenTime.enabled && ' · aucune durée limitée pour l’instant'}</summary><ScreenTimeSettings device={d} profile={profile} value={draft.screenTime} dirty={dirty} saving={saving} onChange={screenTime => change({ ...draft, screenTime })} onPause={pauseUntil => void save({ ...draft, screenTime: { ...draft.screenTime, pauseUntil } })}/></details>
    <details className="android-help"><summary>Temps en plus{d.status.extraTimeUntil && d.status.extraTimeUntil > Date.now() ? ' · en cours' : ''}</summary><ExtraTimeSettings device={d} busy={saving} onAnswer={(decision, minutes, requestId) => void answer(decision, minutes, requestId)}/></details>
    <details className="android-help"><summary>Localisation de cet appareil{!d.policy.location?.enabled && ' · désactivée'}</summary><div className="device-rule"><div><strong>Recevoir la position du Samsung</strong><p>À chaque synchronisation (visée toutes les quinze minutes, sans garantie), le Samsung envoie sa position précise du moment, à quelques dizaines de mètres près selon le GPS et le réseau. Seule la dernière position est gardée : pas d’historique des trajets. Votre enfant voit sur le Samsung que la localisation est activée.</p></div><Switch checked={draft.location?.enabled ?? false} onCheckedChange={enabled => change({ ...draft, location: { enabled } })} aria-label="Recevoir la position du Samsung"/></div><LocationView device={d}/><p className="android-privacy">Nécessite Boussole 0.6.0 et, sur le Samsung, l’autorisation de position « Toujours autoriser » avec la position exacte. En veille ou sans réseau, Android peut retarder les synchronisations : la position affichée peut dater de plusieurs heures, son heure est indiquée. En désactivant la localisation, la position n’est plus affichée ici et le Samsung l’efface à sa prochaine synchronisation.</p></details>
    <div className="android-actions device-save"><Button onClick={() => void save()} disabled={!dirty || saving}>{saving ? <LoaderCircle className="animate-spin" size={16}/> : <Shield size={16}/>}Enregistrer les règles</Button>{dirty && <span>Modifications non enregistrées</span>}</div>
    {error && <p role="alert" className="android-error">{error}</p>}{notice && <p role="status" className="android-success">{notice}</p>}
    <div className="android-actions device-bottom"><Button variant="outline" onClick={() => setActivity(value => !value)}>{activity ? 'Masquer l’activité' : 'Consulter l’activité reçue'}</Button></div>
    {activity && <DeviceActivity childId={childId} deviceId={d.deviceId!} stamp={d.lastReportAt}/>}
    <AlertDialog open={removing} onOpenChange={setRemoving}><AlertDialogContent><AlertDialogHeader><AlertDialogTitle>Supprimer « {d.deviceLabel} » ?</AlertDialogTitle><AlertDialogDescription>L’appareil disparaîtra de cette liste et l’activité reçue de cet appareil sera effacée définitivement. Il ne pourra plus envoyer de données ni recevoir de nouvelles règles ; pour le suivre de nouveau, il faudra l’associer avec un nouveau code. Les règles déjà reçues peuvent rester actives sur le Samsung : désactivez-les sur place avec votre code parental, ou désinstallez Boussole.</AlertDialogDescription></AlertDialogHeader><AlertDialogFooter><AlertDialogCancel disabled={saving}>Annuler</AlertDialogCancel><AlertDialogAction disabled={saving} onClick={() => void remove()}>Supprimer l’appareil</AlertDialogAction></AlertDialogFooter></AlertDialogContent></AlertDialog>
  </section>;
}
function LocationView({ device: d }: { device: LinkedDevice }) {
  const location = d.status.location;
  if (!d.policy.location?.enabled) return <p className="android-privacy">Localisation désactivée : le Samsung n’envoie aucune position.</p>;
  if (!supportsLocation(d.status.appVersion)) return <p className="android-privacy">En attente de Boussole 0.6.0 sur le Samsung{d.status.appVersion ? ' (version installée : ' + d.status.appVersion + ')' : ''}.</p>;
  if (!location) return <p className="android-privacy">Aucune position reçue pour l’instant. Elle arrivera à la prochaine synchronisation, après l’autorisation sur le Samsung.</p>;
  const state = { ok: 'Position relevée à la dernière synchronisation', off: 'Localisation coupée sur le Samsung', denied: 'Localisation refusée à Boussole', background: 'Autorisation « Toujours autoriser » manquante', unavailable: 'Position non obtenue à la dernière synchronisation' }[location.state];
  const { latitude: lat, longitude: lon } = location;
  return <div className={'st-status ' + (location.state === 'ok' ? 'green' : 'orange')}><MapPin size={20}/><div><strong>{state}</strong>{lat !== undefined && lon !== undefined ? <><p>Dernière position connue : {lat.toFixed(5)}, {lon.toFixed(5)} · précision d’environ {location.accuracyMeters} m · relevée le {when(location.capturedAt ?? null)}.</p><p><a className="st-link" href={'https://www.openstreetmap.org/?mlat=' + lat.toFixed(5) + '&mlon=' + lon.toFixed(5) + '#map=17/' + lat.toFixed(5) + '/' + lon.toFixed(5)} target="_blank" rel="noopener noreferrer"><MapPin size={14}/>Voir sur une carte (OpenStreetMap)</a></p><p className="android-privacy">Ce lien ouvre le site OpenStreetMap, qui reçoit alors ces coordonnées. Rien n’est envoyé tant que vous ne l’ouvrez pas.</p></> : <p>Aucune position n’a encore pu être relevée.</p>}</div></div>;
}
function DeviceActivity({ childId, deviceId, stamp }: { childId: string; deviceId: string; stamp: number | null }) {
  const [report, setReport] = useState<AndroidReport | null>(null), [loading, setLoading] = useState(true), [error, setError] = useState('');
  useEffect(() => {
    const controller = new AbortController(); setLoading(true); setError('');
    void (async () => {
      try {
        const response = await fetch('/api/android?childId=' + childId, { cache: 'no-store', signal: controller.signal });
        if (!response.ok) throw new Error('Impossible de charger l’activité. Réessayez.');
        const data = await response.json() as { reports: AndroidSummary[] };
        const latest = data.reports.find(r => r.deviceId === deviceId); if (!latest) { setReport(null); return; }
        const snapshot = await fetch('/api/android?report=' + encodeURIComponent(latest.id), { cache: 'no-store', signal: controller.signal });
        if (!snapshot.ok) throw new Error('L’activité n’est pas disponible. Réessayez.');
        const body = await snapshot.json() as { report: AndroidReport }; setReport(body.report);
      } catch (e) { if (!controller.signal.aborted) setError((e as Error).message); } finally { if (!controller.signal.aborted) setLoading(false); }
    })(); return () => controller.abort();
  }, [childId, deviceId, stamp]);
  if (loading) return <p role="status" className="android-no-data">Chargement de l’activité…</p>;
  if (error) return <p role="alert" className="android-error">{error}</p>;
  return report ? <ReportView key={report.generatedAt} report={report}/> : <p className="android-no-data">Aucune activité reçue pour cet appareil. La première synchronisation la fera apparaître ici.</p>;
}

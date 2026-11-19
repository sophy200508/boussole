'use client';
import { useEffect, useState } from 'react';
import { Download, Info, Link2, LoaderCircle, Plus, RefreshCw, Shield, Smartphone, Unplug } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Switch } from '@/components/ui/switch';
import { AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogFooter, AlertDialogHeader, AlertDialogTitle } from '@/components/ui/alert-dialog';
import type { SavedChild } from '@/lib/model';
import { devicePolicySchema, supportsScreenTime, type DevicePolicy, type LinkedDevice } from '@/lib/device-model';
import type { AndroidReport, AndroidSummary } from '@/lib/android-report';
import { ReportView } from './android-panel';
import { ScreenTimeSettings, screenTimeStatus } from './device-screen-time';

type DeviceResponse = { devices?: LinkedDevice[]; connection?: { url: string; enabled: boolean }; code?: string; expiresAt?: number; url?: string; policy?: DevicePolicy; error?: string };
async function deviceRequest(path: string, body?: unknown, signal?: AbortSignal): Promise<DeviceResponse> {
  const response = await fetch('/api/devices' + path, { ...(body ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) } : {}), cache: 'no-store', signal });
  const value = await response.json() as DeviceResponse;
  if (!response.ok) throw new Error(value.error || 'Connexion au compte parent indisponible.'); return value;
}
const when = (at: number | null) => at ? new Date(at).toLocaleString('fr-FR', { dateStyle: 'medium', timeStyle: 'short' }) : 'Pas encore connecté';
export function AutomaticAndroidPage({ child, demo, onCreate }: { child?: SavedChild | null; demo: boolean; onCreate: () => void }) {
  return <>
    <div className="device-hero android-hero"><span className="device-symbol"><Smartphone size={42}/></span><div><span className="eyebrow">SAMSUNG ENFANT · IPHONE / IPAD PARENT</span><h2>Un lien avec chaque appareil.</h2><p>Une association initiale, puis des échanges automatiques lorsque le Samsung dispose d’Internet et qu’Android autorise l’exécution de Boussole.</p><span className="status-badge neutral">Version 0.3 d’essai · Autorisations visibles sur le Samsung</span></div></div>
    {demo ? <section className="panel"><p>Quittez le mode exemple pour associer les appareils de votre famille.</p></section> : child ? <DevicesForChild key={child.id} child={child}/> : <section className="panel android-empty"><Link2 size={32}/><h2>Associer un Samsung à votre enfant</h2><p>Créez d’abord son profil. Chaque téléphone ou tablette recevra sa propre association.</p><Button onClick={onCreate}><Plus size={16}/>Créer le profil enfant</Button></section>}
    <details className="panel android-help"><summary>Installation sur vos Samsung et fonctionnement</summary><ol className="verification-list"><li>Téléchargez la nouvelle application et transférez-la sur le Galaxy S22 ou la Tab S8 Ultra.<p><a className="android-download" href="/downloads/boussole-android-0.3.0-essai.apk" download><Download size={17}/>Application Android 0.3 (.apk)</a></p><p className="android-privacy">La version 0.3 ajoute les limites horaires. Elle s’installe par-dessus la version 0.2 en conservant l’association. Version précédente : <a href="/downloads/boussole-android-0.2.0-essai.apk" download>Application Android 0.2 (.apk)</a>.</p></li><li>Dans cet espace parent, sélectionnez l’enfant et touchez « Associer un appareil ». Un code valable dix minutes s’affiche.</li><li>Sur le Samsung, ouvrez l’association au compte parent. Saisissez l’adresse de connexion et ce code, puis définissez votre code parental local.</li><li>Présentez à votre enfant les informations transmises. Autorisez les accès souhaités et les notifications de Boussole. Pour le blocage des applications et les limites horaires, activez le service d’accessibilité proposé ; pour la durée quotidienne et les limites par application, autorisez aussi l’accès aux statistiques d’usage ; pour les appels, activez les rôles téléphoniques.</li><li>Les prochains échanges se feront automatiquement. Le service vise un passage toutes les quinze minutes ; veille, économie de batterie et absence de réseau peuvent allonger ce délai.</li></ol><p className="muted-callout">Le S22 peut fournir les appels/SMS si les permissions sont accordées. La Tab S8 Ultra Wi-Fi n’a pas de ligne mobile propre. Les règles déjà reçues restent locales lorsque l’appareil est hors connexion. Une nouvelle règle attend sa prochaine synchronisation.</p></details>
    <div className="info-box"><Info size={20}/><p><strong>Couverture de cette version :</strong> connexion automatique, appels sortants et SMS accessibles, durée YouTube, liste de numéros et applications à bloquer, et — nouveauté de la version 0.3, à vérifier sur vos appareils — limites horaires Android : durée quotidienne estimée, plages autorisées, pause et limites par application. La géolocalisation, le filtrage Web Android, les alertes sur les réseaux sociaux et le suivi détaillé des vidéos YouTube ne sont pas encore implémentés. Boussole n’a pas encore toutes les fonctions de Qustodio.</p></div>
  </>;
}
function DevicesForChild({ child }: { child: SavedChild }) {
  const [devices, setDevices] = useState<LinkedDevice[]>([]), [connection, setConnection] = useState({ url: '', enabled: false });
  const [loading, setLoading] = useState(true), [version, setVersion] = useState(0), [error, setError] = useState(''), [pair, setPair] = useState<DeviceResponse | null>(null), [creating, setCreating] = useState(false);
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
  return <>
    <section className="panel"><div className="panel-heading"><div><h2>Les Samsung de {child.name}</h2><p>Les données et les règles se mettent à jour au prochain échange automatique.</p></div><div className="android-actions"><Button variant="outline" onClick={() => { setError(''); setVersion(v => v + 1); }} disabled={loading}><RefreshCw size={16}/>Actualiser l’affichage</Button><Button onClick={() => void associate()} disabled={loading || creating || !connection.enabled}>{creating ? <LoaderCircle className="animate-spin" size={16}/> : <Plus size={16}/>}Associer un appareil</Button></div></div>
      {!loading && !connection.enabled && <p className="android-warning">La connexion automatique est préparée. Le service de liaison doit encore être activé avant d’associer un Samsung.</p>}
      {error && <p role="alert" className="android-error">{error}</p>}
      {pair?.code && <div className="pair-box"><h3>À saisir une seule fois sur le Samsung</h3><label>Adresse de connexion<Input value={pair.url ?? connection.url} readOnly onFocus={e => e.target.select()}/></label><label>Code d’association<strong className="pair-code">{pair.code}</strong></label><p>Valable jusqu’au {when(pair.expiresAt ?? null)}. Ce code associe cet appareil au profil de <strong>{child.name}</strong>. Gardez-le privé.</p><Button variant="outline" onClick={() => setPair(null)}>Masquer le code</Button></div>}
      {loading ? <p role="status">Chargement des appareils…</p> : !devices.some(d => d.paired && !d.revoked) && <div className="android-empty"><Smartphone size={30}/><h3>Aucun Samsung connecté</h3><p>Après l’association dans l’application, sa dernière connexion et son activité apparaîtront ici. Aucun fichier d’activité à envoyer.</p></div>}
      {devices.filter(d => !d.paired && !d.revoked).length > 0 && <p className="android-privacy">Une association attend d’être terminée sur le Samsung. Les codes expirent après dix minutes.</p>}
    </section>
    {devices.filter(d => d.paired && !d.revoked).map(device => <DeviceCard key={device.id} device={device} childId={child.id} refresh={() => setVersion(v => v + 1)}/>)}
    <p className="android-privacy">L’activité envoyée automatiquement est conservée dans votre espace privé. Elle peut contenir les numéros et le texte des SMS. « Réglages → Effacer les rapports » efface l’activité enregistrée ; retirez aussi l’association si vous souhaitez arrêter les prochains envois.</p>
  </>;
}
function DeviceCard({ device: d, childId, refresh }: { device: LinkedDevice; childId: string; refresh: () => void }) {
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
  async function revoke() {
    setSaving(true); setError(''); try { await deviceRequest('', { action: 'revoke', id: d.id }); refresh(); } catch (e) { setError((e as Error).message); } finally { setSaving(false); setRemoving(false); }
  }
  const received = d.appliedRevision >= d.policyRevision, timeStatus = screenTimeStatus(d, draft.screenTime, Date.now(), dirty);
  const timeRules = draft.screenTime.enabled || draft.screenTime.pauseUntil > Date.now();
  return <section className="panel linked-device"><div className="panel-heading"><div><h2><Smartphone size={21}/>{d.deviceLabel}</h2><p>Dernier contact : {when(d.lastSeenAt)}</p><p>Activité datée du : {when(d.lastReportAt)}</p></div><span className={'status-badge ' + (received ? 'green' : 'orange')}>{received ? 'Règles reçues par le Samsung' : 'Nouvelles règles en attente'}</span></div>
    <div className="device-access"><span>Appels entrants : {d.status.callIncomingRole ? 'rôle activé' : 'rôle non activé ou indisponible'}</span><span>Appels sortants : {d.status.callOutgoingRole ? 'rôle activé' : 'rôle non activé ou indisponible'}</span><span>Filtre des contacts enregistrés : {d.status.contactsPermission ? 'accès aux contacts accordé' : 'accès aux contacts à autoriser'}</span><span>Blocage des applications : {d.status.accessibilityEnabled ? 'service activé' : 'à activer sur le Samsung'}</span><span>Limites horaires : {timeRules ? timeStatus.title.toLocaleLowerCase('fr-FR') : 'aucune en vigueur'}</span>{supportsScreenTime(d.status.appVersion) && <span>Statistiques d’usage : {d.status.usageAccess ? 'accès accordé' : 'accès à autoriser sur le Samsung'}</span>}<span>Application Boussole : {d.status.appVersion ? 'version ' + d.status.appVersion : 'version non communiquée'}</span></div>
    <details className="android-help"><summary>Régler les blocages de cet appareil</summary><div className="device-rule"><div><strong>Bloquer les numéros de la liste</strong><p>Appels téléphoniques entrants et sortants, selon les rôles activés. Les urgences restent accessibles.</p></div><Switch checked={draft.calls.enabled} onCheckedChange={enabled => change({ ...draft, calls: { ...draft.calls, enabled } })} aria-label="Activer la liste de numéros bloqués"/></div><label className="device-numbers">Numéros complets, un par ligne<textarea rows={4} value={numbers} onChange={e => { setNumbers(e.target.value); setDirty(true); setNotice(''); }} placeholder="+33612345678"/></label><div className="device-rule"><div><strong>Bloquer les applications sélectionnées</strong><p>Un écran Boussole s’affiche à leur ouverture lorsque le service d’accessibilité est activé.</p></div><Switch checked={draft.apps.enabled} onCheckedChange={enabled => change({ ...draft, apps: { ...draft.apps, enabled } })} aria-label="Activer la liste des applications bloquées"/></div><Input aria-label="Rechercher une application installée" placeholder="Rechercher une application…" value={search} onChange={e => setSearch(e.target.value)}/><div className="device-app-list">{d.apps.filter(app => app.label.toLocaleLowerCase('fr-FR').includes(search.toLocaleLowerCase('fr-FR'))).map(app => <label key={app.packageName}><input type="checkbox" checked={draft.apps.blockedPackages.includes(app.packageName)} onChange={e => change({ ...draft, apps: { ...draft.apps, blockedPackages: e.target.checked ? [...draft.apps.blockedPackages, app.packageName] : draft.apps.blockedPackages.filter(p => p !== app.packageName) } })}/><span>{app.label}</span></label>)}</div>{!d.apps.length && <p className="android-privacy">La liste des applications apparaîtra après une synchronisation du Samsung.</p>}<p className="android-privacy">Les fonctions système essentielles restent accessibles. Le retrait du service d’accessibilité ou la désinstallation de Boussole désactive cette protection.</p></details>
    <details className="android-help"><summary>Régler le temps d’écran de cet appareil</summary><ScreenTimeSettings device={d} value={draft.screenTime} dirty={dirty} saving={saving} onChange={screenTime => change({ ...draft, screenTime })} onPause={pauseUntil => void save({ ...draft, screenTime: { ...draft.screenTime, pauseUntil } })}/></details>
    <div className="android-actions device-save"><Button onClick={() => void save()} disabled={!dirty || saving}>{saving ? <LoaderCircle className="animate-spin" size={16}/> : <Shield size={16}/>}Enregistrer les règles</Button>{dirty && <span>Modifications non enregistrées</span>}</div>
    {error && <p role="alert" className="android-error">{error}</p>}{notice && <p role="status" className="android-success">{notice}</p>}
    <div className="android-actions device-bottom"><Button variant="outline" onClick={() => setActivity(value => !value)}>{activity ? 'Masquer l’activité' : 'Consulter l’activité reçue'}</Button><Button variant="outline" onClick={() => setRemoving(true)} disabled={saving}><Unplug size={16}/>Retirer l’association</Button></div>
    {activity && <DeviceActivity childId={childId} deviceId={d.deviceId!} stamp={d.lastReportAt}/>}
    <AlertDialog open={removing} onOpenChange={setRemoving}><AlertDialogContent><AlertDialogHeader><AlertDialogTitle>Retirer ce Samsung ?</AlertDialogTitle><AlertDialogDescription>Son autorisation d’envoyer des données sera révoquée. Les informations déjà reçues restent dans votre compte jusqu’à leur suppression dans Réglages. Les règles locales peuvent rester actives sur le Samsung : désactivez-les sur place avec votre code parental.</AlertDialogDescription></AlertDialogHeader><AlertDialogFooter><AlertDialogCancel disabled={saving}>Annuler</AlertDialogCancel><AlertDialogAction disabled={saving} onClick={() => void revoke()}>Retirer l’association</AlertDialogAction></AlertDialogFooter></AlertDialogContent></AlertDialog>
  </section>;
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

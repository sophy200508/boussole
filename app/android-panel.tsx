'use client';
import { useEffect, useRef, useState } from 'react';
import { ArrowDownToLine, ArrowUpFromLine, Check, FileLock2, Info, LayoutGrid, LoaderCircle, MessageSquare, PhoneOutgoing, Plus, RefreshCw, Smartphone, Video } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { APP_USAGE_DAYS, dayNumber, decryptAndroidReport, MAX_ENCRYPTED_BYTES, type AndroidReport, type AndroidSummary } from '@/lib/android-report';
import type { SavedChild } from '@/lib/model';
import { CoveragePage } from './panels';

type AndroidResponse = { reports?: AndroidSummary[]; report?: AndroidReport; error?: string; duplicate?: boolean };
async function api(path: string, body?: unknown, signal?: AbortSignal): Promise<AndroidResponse> {
  const response = await fetch('/api/android' + path, { ...(body ? { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) } : {}), cache: 'no-store', signal });
  const value = await response.json() as AndroidResponse;
  if (!response.ok) throw new Error(value.error || 'Impossible de joindre votre espace. Réessayez.');
  return value;
}
const stamp = (at: number | string) => new Date(at).toLocaleString('fr-FR', { dateStyle: 'medium', timeStyle: 'short' });
const minutes = (ms: number) => { const m = Math.floor(ms / 60000); return m >= 60 ? `${Math.floor(m / 60)} h ${m % 60} min` : `${m} min`; };
const dayLabel = (key: string, long = false) => { const [y, m, d] = key.split('-').map(Number); return new Date(y, m - 1, d, 12).toLocaleDateString('fr-FR', long ? { weekday: 'long', day: 'numeric', month: 'long' } : { weekday: 'short', day: 'numeric', month: 'short' }); };

export function AndroidPage({ child, demo, onCreate }: { child?: SavedChild | null; demo: boolean; onCreate: () => void }) {
  return <>
    <div className="device-hero android-hero"><span className="device-symbol"><Smartphone size={42}/></span><div><span className="eyebrow">SAMSUNG CÔTÉ ENFANT · IPHONE / IPAD CÔTÉ PARENT</span><h2>Leurs rapports, à portée de main.</h2><p>Installez Boussole sur chaque Samsung, exportez un rapport chiffré, puis ouvrez-le ici depuis Safari. Aucun compte Family Link requis.</p><span className="status-badge neutral">Version d’essai · Transfert manuel · Aucun état en direct</span></div></div>
    <div className="android-device-grid"><section className="panel"><h3>Galaxy S22</h3><p>Android 16 · One UI 8</p><p>Appels sortants et SMS reçus/envoyés, si Android autorise leur lecture. Temps d’utilisation de YouTube et YouTube Kids.</p></section><section className="panel"><h3>Galaxy Tab S8 Ultra Wi-Fi</h3><p>Android 16 · One UI 8</p><p>Temps d’utilisation de YouTube et YouTube Kids. Aucun appel ni SMS cellulaire propre à cette tablette. Les échanges relayés par Samsung ne sont pas garantis dans le rapport.</p></section></div>
    {demo ? <div className="info-box"><Info size={20}/><p>Quittez le mode exemple pour importer les vrais rapports de votre famille.</p></div> : child ? <ChildAndroid key={child.id} child={child}/> : <section className="panel android-empty"><FileLock2 size={32}/><h2>Un rapport, le bon enfant.</h2><p>Créez d’abord le profil de votre enfant. Vous pourrez ensuite lui associer le rapport de son Samsung.</p><Button onClick={onCreate}><Plus size={16}/>Créer un profil enfant</Button></section>}
    <details className="panel android-help" open={!child}><summary>Installer l’application et transférer le premier rapport</summary><ol className="verification-list"><li>Sur le Samsung de l’enfant, téléchargez et installez la version d’essai. Si Samsung refuse l’installation, lisez le motif affiché avant de poursuivre.<p><a className="android-download" href="/downloads/boussole-android-0.1.0-essai.apk" download><ArrowDownToLine size={17}/>Télécharger Boussole pour Android (.apk)</a></p></li><li>Dans l’application, choisissez le mode enfant et son prénom. Activez uniquement les accès proposés que vous souhaitez utiliser. Une autorisation refusée sera signalée dans le rapport.</li><li>Collectez l’activité, puis exportez le rapport chiffré. Choisissez un mot de passe d’au moins 12 caractères et transférez le fichier <strong>.boussole</strong> vers l’app Fichiers de votre iPhone ou iPad.</li><li>Sur votre iPhone, ouvrez ce site dans Safari avec votre compte parent. Sélectionnez l’enfant, importez le fichier et saisissez son mot de passe. Vérifiez l’appareil et le prénom, puis enregistrez.</li></ol><p className="muted-callout">Chaque nouveau rapport remplace le précédent pour cet enfant et cet appareil. Les appels/SMS couvrent au plus 30 jours (1 000 de chaque), et les durées YouTube les 7 jours précédant l’export. Aucun transfert automatique.</p></details>
    <div className="info-box"><Info size={20}/><p><strong>Pour bloquer des numéros :</strong> configurez la liste et les rôles téléphoniques dans l’application Boussole sur le Galaxy S22. Cette page ne transmet pas de règles à distance. Le blocage des applications, des SMS ou des vidéos YouTube n’est pas disponible. Les appels d’urgence restent autorisés.</p></div>
    <details className="android-coverage"><summary>Voir toutes les fonctions et leurs limites</summary><CoveragePage/></details>
  </>;
}

function ChildAndroid({ child }: { child: SavedChild }) {
  const [summaries, setSummaries] = useState<AndroidSummary[]>([]), [listLoading, setListLoading] = useState(true), [refresh, setRefresh] = useState(0);
  const [activeId, setActiveId] = useState(''), [report, setReport] = useState<AndroidReport | null>(null), [reading, setReading] = useState(false);
  const [file, setFile] = useState<File | null>(null), [password, setPassword] = useState(''), [preview, setPreview] = useState<AndroidReport | null>(null);
  const [working, setWorking] = useState(false), [error, setError] = useState(''), [notice, setNotice] = useState('');
  const fileRef = useRef<HTMLInputElement>(null), alive = useRef(true), lock = useRef(false);
  useEffect(() => { alive.current = true; return () => { alive.current = false; }; }, []);
  useEffect(() => {
    const controller = new AbortController(); setListLoading(true);
    api('?childId=' + encodeURIComponent(child.id), undefined, controller.signal).then(data => {
      setSummaries(data.reports ?? []);
      setActiveId(current => data.reports?.some(r => r.id === current) ? current : data.reports?.[0]?.id ?? '');
    }).catch(e => { if (!controller.signal.aborted) setError((e as Error).message); }).finally(() => { if (!controller.signal.aborted) setListLoading(false); });
    return () => controller.abort();
  }, [child.id, refresh]);
  useEffect(() => {
    const controller = new AbortController(); setReport(null);
    if (!activeId) return () => controller.abort();
    setReading(true);
    api('?report=' + encodeURIComponent(activeId), undefined, controller.signal).then(data => setReport(data.report ?? null)).catch(e => { if (!controller.signal.aborted) setError((e as Error).message); }).finally(() => { if (!controller.signal.aborted) setReading(false); });
    return () => controller.abort();
  }, [activeId, refresh]);
  function clearImport() { setFile(null); setPassword(''); setPreview(null); if (fileRef.current) fileRef.current.value = ''; }
  async function open(event: React.FormEvent) {
    event.preventDefault(); if (!file || lock.current) return;
    lock.current = true; setWorking(true); setError(''); setNotice('');
    try {
      if (file.size > MAX_ENCRYPTED_BYTES) throw new Error('Ce fichier est trop volumineux (4 Mo maximum).');
      const decoded = await decryptAndroidReport(await file.arrayBuffer(), password);
      if (decoded.generatedAt > Date.now() + 86400000) throw new Error('La date du rapport est dans le futur. Vérifiez l’heure du Samsung.');
      if (alive.current) { setPreview(decoded); setPassword(''); }
    } catch (e) { if (alive.current) setError((e as Error).message); }
    finally { lock.current = false; if (alive.current) setWorking(false); }
  }
  async function save() {
    if (!preview || lock.current) return;
    lock.current = true; setWorking(true); setError('');
    try {
      const result = await api('', { childId: child.id, report: preview });
      if (alive.current) { setNotice(result.duplicate ? 'Le rapport enregistré est déjà identique ou plus récent.' : 'Rapport enregistré dans votre espace privé.'); clearImport(); setRefresh(n => n + 1); }
    } catch (e) { if (alive.current) setError((e as Error).message); }
    finally { lock.current = false; if (alive.current) setWorking(false); }
  }
  return <div className="android-child">
    <section className="panel android-import"><div className="panel-heading"><div><h2>Importer pour {child.name}</h2><p>Un fichier chiffré exporté depuis l’application Android.</p></div><FileLock2 size={25}/></div>
      {!preview ? <form onSubmit={open} className="form-stack"><label htmlFor="android-file">Fichier du rapport<Input id="android-file" ref={fileRef} type="file" accept=".boussole,application/octet-stream" disabled={working} onChange={e => { setFile(e.target.files?.[0] ?? null); setPassword(''); setError(''); setNotice(''); }}/></label><label htmlFor="android-password">Mot de passe choisi lors de l’export<Input id="android-password" type="password" autoComplete="off" minLength={12} maxLength={1024} value={password} onChange={e => setPassword(e.target.value)} disabled={working} required/></label><div className="android-actions"><Button type="submit" disabled={!file || password.length < 12 || working}>{working ? <LoaderCircle className="animate-spin" size={16}/> : <ArrowUpFromLine size={16}/>}Ouvrir le rapport</Button>{file && <Button type="button" variant="outline" disabled={working} onClick={clearImport}>Annuler</Button>}</div><p className="android-privacy">Le mot de passe reste dans cette page et n’est pas envoyé au serveur. Le contenu n’est enregistré dans votre espace privé qu’après votre confirmation ci-dessous.</p></form> : <div className="android-confirm"><span className="status-badge green"><Check size={14}/>Fichier ouvert</span><h3>Associer ce rapport à {child.name} ?</h3><dl><div><dt>Prénom indiqué sur le Samsung</dt><dd>{preview.childName}</dd></div><div><dt>Appareil</dt><dd>{preview.deviceLabel}</dd></div><div><dt>Rapport créé le</dt><dd>{stamp(preview.generatedAt)}</dd></div><div><dt>Contenu accessible</dt><dd>{preview.capabilities.calls ? `${preview.calls.length} appels sortants` : 'Appels indisponibles'} · {preview.capabilities.sms ? `${preview.sms.length} SMS` : 'SMS indisponibles'}</dd></div></dl><p>Après enregistrement, les appels et le contenu des SMS seront conservés sur le serveur, avec accès réservé à votre compte. Le mot de passe du fichier ne sera plus nécessaire pour les lire ici.</p><div className="android-actions"><Button disabled={working} onClick={() => void save()}>{working ? <LoaderCircle className="animate-spin" size={16}/> : <Check size={16}/>}Enregistrer pour {child.name}</Button><Button variant="outline" disabled={working} onClick={clearImport}>Annuler</Button></div></div>}
      {error && <div role="alert" className="android-error">{error}</div>}{notice && <p role="status" className="android-success">{notice}</p>}
    </section>
    <section className="panel"><div className="panel-heading"><div><h2>Les rapports de {child.name}</h2><p>Dernier export connu de chaque appareil ; aucun état en direct.</p></div><Button variant="outline" onClick={() => { setError(''); setRefresh(n => n + 1); }} disabled={listLoading || reading}><RefreshCw size={16}/>Actualiser</Button></div>
      {listLoading ? <p role="status">Chargement des appareils…</p> : !summaries.length ? <div className="android-empty"><Smartphone size={30}/><h3>Aucun rapport Android pour le moment</h3><p>Le premier fichier importé fera apparaître le Samsung ici. Le téléchargement de l’application ne l’associe pas automatiquement.</p></div> : <><label className="android-device-select" htmlFor="android-device">Appareil à consulter<select id="android-device" value={activeId} onChange={e => setActiveId(e.target.value)}>{summaries.map(r => <option value={r.id} key={r.id}>{r.deviceLabel} · {stamp(r.generatedAt)}</option>)}</select></label>{reading ? <p role="status">Ouverture du rapport…</p> : report && <ReportView key={activeId + ':' + report.generatedAt} report={report}/>}</>}
    </section>
    <p className="android-privacy">Les rapports déjà importés se suppriment dans Réglages → Effacer les rapports. Cela ne supprime pas les fichiers conservés sur vos appareils.</p>
  </div>;
}

export function ReportView({ report: r }: { report: AndroidReport }) {
  const detail = r.capabilities.usage && r.usage.apps !== undefined && r.usage.appsDay !== undefined;
  const [tab, setTab] = useState(detail ? 'apps' : 'calls'), [search, setSearch] = useState(''), [direction, setDirection] = useState('all'), [page, setPage] = useState(0);
  const needle = search.toLocaleLowerCase('fr-FR');
  const calls = r.calls.filter(row => row.number.toLocaleLowerCase('fr-FR').includes(needle)).sort((a, b) => b.at - a.at);
  const sms = r.sms.filter(row => (direction === 'all' || direction === row.type) && (row.number + ' ' + row.body).toLocaleLowerCase('fr-FR').includes(needle)).sort((a, b) => b.at - a.at);
  const listed = tab === 'calls' || tab === 'sms', total = tab === 'calls' ? calls.length : tab === 'sms' ? sms.length : 0, pageCount = Math.max(1, Math.ceil(total / 25));
  const lastDayMs = detail ? r.usage.apps!.reduce((n, row) => n + (row.day === r.usage.appsDay ? row.foregroundMs : 0), 0) : 0;
  return <div className="android-report"><p className="android-asof">Rapport du <strong>{stamp(r.generatedAt)}</strong> · Horaires affichés dans le fuseau de votre appareil.</p><div className={'android-metrics' + (detail ? ' four' : '')}>{detail && <div><LayoutGrid size={20}/><strong>{minutes(lastDayMs)}</strong><span>Applications listées · {dayLabel(r.usage.appsDay!)}</span></div>}<div><PhoneOutgoing size={20}/><strong>{r.capabilities.calls ? r.calls.length : '—'}</strong><span>Appels sortants · 30 jours</span></div><div><MessageSquare size={20}/><strong>{r.capabilities.sms ? r.sms.length : '—'}</strong><span>SMS reçus et envoyés · 30 jours</span></div><div><Video size={20}/><strong>{r.capabilities.usage ? minutes(r.usage.youtubeForegroundMs) : '—'}</strong><span>YouTube + Kids · 7 jours</span></div></div>
    <Tabs value={tab} onValueChange={value => { setTab(value); setPage(0); }}><TabsList className="android-tabs"><TabsTrigger value="apps">Applis</TabsTrigger><TabsTrigger value="calls">Appels</TabsTrigger><TabsTrigger value="sms">SMS</TabsTrigger><TabsTrigger value="youtube">YouTube</TabsTrigger></TabsList>
      {listed && <div className="android-filters"><Input aria-label={tab === 'sms' ? 'Rechercher un numéro ou un SMS' : 'Rechercher un numéro'} placeholder={tab === 'sms' ? 'Numéro ou texte du SMS…' : 'Rechercher un numéro…'} value={search} onChange={e => { setSearch(e.target.value); setPage(0); }}/>{tab === 'sms' && <select aria-label="Sens des SMS" value={direction} onChange={e => { setDirection(e.target.value); setPage(0); }}><option value="all">Reçus et envoyés</option><option value="inbox">Reçus</option><option value="sent">Envoyés</option></select>}</div>}
      <TabsContent value="apps"><AppUsage report={r}/></TabsContent>
      <TabsContent value="calls"><p className="muted-callout">{r.availability.calls}</p>{r.truncated.calls && <p className="android-warning">Liste limitée aux 1 000 appels sortants les plus récents de la période.</p>}{!r.capabilities.calls ? <p className="android-no-data">L’application n’a pas pu lire le journal d’appels de cet appareil.</p> : !calls.length ? <p className="android-no-data">Aucun appel sortant à afficher{search ? ' pour cette recherche' : ' dans ce rapport'}.</p> : <div className="android-call-list">{calls.slice(page * 25, page * 25 + 25).map(row => <article key={row.id}><PhoneOutgoing size={18}/><div><strong>{row.number || 'Numéro non communiqué'}</strong><time dateTime={new Date(row.at).toISOString()}>{stamp(row.at)}</time></div><span>{row.durationSeconds ? `${Math.floor(row.durationSeconds / 60)} min ${row.durationSeconds % 60} s` : '0 s'}</span></article>)}</div>}</TabsContent>
      <TabsContent value="sms"><p className="muted-callout">{r.availability.sms}</p><p className="android-privacy">SMS système uniquement. Les conversations WhatsApp, Signal, Messenger, RCS et les messages supprimés ne sont pas garantis dans ce rapport.</p>{(r.truncated.sms || r.truncated.smsText) && <p className="android-warning">Rapport partiel : {r.truncated.sms ? 'la liste est limitée aux 1 000 SMS les plus récents. ' : ''}{r.truncated.smsText ? 'Certains textes ont été abrégés.' : ''}</p>}{!r.capabilities.sms ? <p className="android-no-data">L’application n’a pas pu lire les SMS de cet appareil.</p> : !sms.length ? <p className="android-no-data">Aucun SMS à afficher{search || direction !== 'all' ? ' pour ces filtres' : ' dans ce rapport'}.</p> : <div className="android-sms-list">{sms.slice(page * 25, page * 25 + 25).map(row => <article key={row.id}><header><span className={'status-badge ' + (row.type === 'sent' ? 'neutral' : 'green')}>{row.type === 'sent' ? 'Envoyé' : 'Reçu'}</span><strong>{row.number || 'Numéro non communiqué'}</strong><time dateTime={new Date(row.at).toISOString()}>{stamp(row.at)}</time></header><p>{row.body || 'Texte non fourni dans le rapport.'}</p>{row.bodyTruncated && <small>Texte abrégé lors de l’export.</small>}</article>)}</div>}</TabsContent>
      <TabsContent value="youtube"><div className="android-youtube"><Video size={32}/><h3>{r.capabilities.usage ? minutes(r.usage.youtubeForegroundMs) : 'Durée indisponible'}</h3><p>Temps au premier plan cumulé pour YouTube et YouTube Kids pendant les 7 jours précédant ce rapport.</p><p className="muted-callout">{r.availability.usage}</p><p><strong>La liste des vidéos regardées et les recherches YouTube ne sont pas accessibles à cette application.</strong> Le temps d’utilisation ne prouve pas qu’une vidéo a été regardée et ne mesure pas forcément la lecture en arrière-plan.</p></div></TabsContent>
    </Tabs>{listed && total > 0 && <div className="android-pagination"><span>{page * 25 + 1}–{Math.min((page + 1) * 25, total)} sur {total}</span><Button variant="outline" disabled={page === 0} onClick={() => setPage(p => p - 1)}>Précédent</Button><Button variant="outline" disabled={page + 1 >= pageCount} onClick={() => setPage(p => p + 1)}>Suivant</Button></div>}
  </div>;
}

/** Durée par application et par jour (application Android 0.4.0 et suivantes). Estimations fournies par Android. */
function AppUsage({ report: r }: { report: AndroidReport }) {
  const { appsDay, apps } = r.usage;
  const [period, setPeriod] = useState(appsDay ?? 'week');
  if (!r.capabilities.usage) return <><p className="muted-callout">{r.availability.usage}</p><p className="android-no-data">Boussole n’a pas accès aux statistiques d’usage sur cet appareil. Sur le Samsung, ouvrez Boussole puis autorisez l’accès aux données d’utilisation : la durée par application apparaîtra après la synchronisation suivante.</p></>;
  const last = appsDay === undefined ? null : dayNumber(appsDay);
  if (appsDay === undefined || apps === undefined || last === null) return <><p className="muted-callout">{r.availability.usage}</p><p className="android-no-data">Ce rapport ne contient que le total YouTube. La durée par application est transmise à partir de l’application Android 0.4, une fois la nouveauté lue et validée sur le Samsung avec votre enfant.</p></>;
  const days = Array.from({ length: APP_USAGE_DAYS }, (_, i) => new Date((last - i) * 86_400_000).toISOString().slice(0, 10));
  const totals = new Map<string, number>(days.map(key => [key, 0]));
  const merged = new Map<string, { packageName: string; label: string; ms: number }>();
  for (const row of apps) {
    totals.set(row.day, (totals.get(row.day) ?? 0) + row.foregroundMs);
    if (period !== 'week' && row.day !== period) continue;
    const known = merged.get(row.packageName);
    if (known) known.ms += row.foregroundMs; else merged.set(row.packageName, { packageName: row.packageName, label: row.label, ms: row.foregroundMs });
  }
  const list = [...merged.values()].sort((a, b) => b.ms - a.ms || a.label.localeCompare(b.label, 'fr-FR'));
  const total = list.reduce((n, app) => n + app.ms, 0), top = list[0]?.ms ?? 0, week = [...totals.values()].reduce((n, ms) => n + ms, 0);
  return <div className="android-apps-view">
    <p className="muted-callout">{r.availability.usage}</p>
    <div className="android-days" role="group" aria-label="Période affichée">
      {days.map(key => <button type="button" key={key} aria-pressed={period === key} onClick={() => setPeriod(key)}><span>{dayLabel(key)}</span><strong>{minutes(totals.get(key) ?? 0)}</strong></button>)}
      <button type="button" aria-pressed={period === 'week'} onClick={() => setPeriod('week')}><span>Les 7 jours</span><strong>{minutes(week)}</strong></button>
    </div>
    <div className="android-apps-total"><span>{period === 'week' ? 'Applications listées sur les 7 jours' : 'Applications listées · ' + dayLabel(period, true)}{period === appsDay ? ' · jusqu’au rapport de ' + new Date(r.generatedAt).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' }) : ''}</span><strong>{minutes(total)}</strong></div>
    {!list.length ? <p className="android-no-data">Aucune application utilisée au moins une minute sur cette période, ou détail non conservé par Android pour ce jour.</p> : <div className="android-apps">{list.map(app => <article key={app.packageName} title={app.packageName}><div><strong>{app.label}</strong><span>{minutes(app.ms)}</span></div><i style={{ width: Math.max(1, Math.round(app.ms / top * 100)) + '%' }} aria-hidden="true"/></article>)}</div>}
    <ul className="android-apps-notes"><li>Estimation fournie par Android : temps au premier plan, écran allumé. Elle peut différer un peu de « Bien-être numérique ».</li><li>Mise à jour à chaque synchronisation du Samsung, pas en continu.</li><li>Sont listées les applications ayant une icône de lancement et utilisées au moins une minute dans la journée (50 au plus par jour). Boussole et l’écran d’accueil ne sont pas comptés.</li><li>En écran partagé, une seule application est comptée à la fois.</li><li>Android ne conserve le détail que quelques jours : les jours les plus anciens peuvent être incomplets ou vides.</li><li>Aucune information sur ce qui est fait dans les applications : ni pages, ni vidéos, ni messages.</li></ul>
  </div>;
}

'use client';
import { useEffect, useMemo, useState } from 'react';
import { Clock, Pause, Play, Plus, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Switch } from '@/components/ui/switch';
import { screenTimeFromProfile, supportsScreenTime, UNLIMITED_MINUTES, validTimezone, type LinkedDevice, type ScreenTime } from '@/lib/device-model';

const DAYS = ['Lundi', 'Mardi', 'Mercredi', 'Jeudi', 'Vendredi', 'Samedi', 'Dimanche'];
/** Plus longue durée saisissable : 23 h 59 (1440 minutes signifie « sans limite »). */
const MAX_TYPED = UNLIMITED_MINUTES - 1;
const MAX_APPS = 50, MAX_RANGES = 4;
const ZONE_PATTERN = /^(?:UTC|[A-Za-z_]+(?:\/[A-Za-z0-9_+-]+){1,2})$/;
const FALLBACK_ZONES = ['Europe/Paris', 'Europe/Brussels', 'Europe/Zurich', 'Europe/Luxembourg', 'Europe/London', 'America/Toronto', 'America/Martinique', 'America/Guadeloupe', 'America/Cayenne', 'Indian/Reunion', 'Indian/Mayotte', 'Pacific/Noumea', 'Pacific/Tahiti', 'UTC'];

export const usableTimezone = (zone: string | undefined): zone is string => !!zone && zone.length <= 64 && ZONE_PATTERN.test(zone) && validTimezone(zone);
const span = (minutes: number) => minutes < 60 ? minutes + ' min' : Math.floor(minutes / 60) + ' h' + (minutes % 60 ? ' ' + String(minutes % 60).padStart(2, '0') : '');
const clock = (minutes: number) => String(Math.floor(minutes / 60) % 24).padStart(2, '0') + ':' + String(minutes % 60).padStart(2, '0');
function fromClock(value: string, end: boolean) {
  const match = /^(\d{2}):(\d{2})$/.exec(value); if (!match) return null;
  const total = Number(match[1]) * 60 + Number(match[2]); if (total > 1439) return null;
  return end && total === 0 ? UNLIMITED_MINUTES : total;
}
const moment = (at: number) => new Date(at).toLocaleString('fr-FR', { dateStyle: 'medium', timeStyle: 'short' });
/** Heures et minutes saisies → minutes ; null si la saisie n’est pas un nombre entier valable (champ vide = 0). */
function typedMinutes(hours: string, minutes: string) {
  if (!/^\d{0,2}$/.test(hours) || !/^\d{0,2}$/.test(minutes)) return null;
  const h = Number(hours || 0), m = Number(minutes || 0);
  return h > 23 || m > 59 ? null : h * 60 + m;
}

/** Durée au choix, à la minute près (heures + minutes). Une saisie hors bornes n’est pas reprise et le signale. */
function DurationInput({ label, minutes, min, onChange }: { label: string; minutes: number; min: number; onChange: (minutes: number) => void }) {
  const [seen, setSeen] = useState(minutes), [hours, setHours] = useState(String(Math.floor(minutes / 60))), [rest, setRest] = useState(String(minutes % 60));
  if (seen !== minutes) { // Valeur changée ailleurs (recopie du lundi, reprise du profil…).
    setSeen(minutes);
    if (typedMinutes(hours, rest) !== minutes) { setHours(String(Math.floor(minutes / 60))); setRest(String(minutes % 60)); }
  }
  function update(h: string, m: string) {
    setHours(h); setRest(m);
    const total = typedMinutes(h, m);
    if (total !== null && total >= min && total <= MAX_TYPED) onChange(total);
  }
  const total = typedMinutes(hours, rest), wrong = total === null || total < min;
  return <span className="st-duration">
    <input type="number" inputMode="numeric" min={0} max={23} step={1} aria-label={label + ' : heures'} aria-invalid={wrong} value={hours} onChange={e => update(e.target.value, rest)}/><span aria-hidden="true">h</span>
    <input type="number" inputMode="numeric" min={0} max={59} step={1} aria-label={label + ' : minutes'} aria-invalid={wrong} value={rest} onChange={e => update(hours, e.target.value)}/><span aria-hidden="true">min</span>
    {wrong && <em role="alert">{min > 0 ? 'Entre 0 h 01 et 23 h 59' : 'Entre 0 h 00 et 23 h 59'} : heures de 0 à 23, minutes de 0 à 59. Cette saisie n’est pas reprise.</em>}
  </span>;
}

type Tone = 'green' | 'orange' | 'red' | 'neutral';
/** Distingue la règle enregistrée (compte parent), reçue (révision confirmée par le Samsung) et réellement active (état déclaré par l’application). */
export function screenTimeStatus(d: LinkedDevice, value: ScreenTime, now: number, dirty: boolean): { tone: Tone; title: string; detail: string } {
  const configured = value.enabled || value.pauseUntil > now;
  if (dirty) return { tone: 'neutral', title: 'Modifications non enregistrées', detail: 'Enregistrez les règles pour qu’elles soient proposées au Samsung à sa prochaine synchronisation.' };
  if (!d.status.appVersion) return { tone: 'neutral', title: 'En attente d’une première synchronisation', detail: 'La version de l’application installée sur ce Samsung n’est pas encore connue.' };
  if (!supportsScreenTime(d.status.appVersion)) return { tone: 'orange', title: 'Application ' + d.status.appVersion + ' : limites horaires non prises en charge', detail: 'Les limites horaires exigent l’application Android 0.3.0. Elles restent enregistrées dans votre compte, mais ne sont pas transmises à ce Samsung tant que l’application n’y est pas mise à jour.' };
  if (d.appliedRevision < d.policyRevision) return { tone: 'orange', title: 'Enregistrées · pas encore reçues par le Samsung', detail: 'Elles s’appliqueront après la prochaine synchronisation réussie. Ce délai n’est pas garanti : veille, économie de batterie Samsung ou absence de réseau peuvent l’allonger.' };
  const seen = d.lastSeenAt ? ' État déclaré au dernier contact, le ' + moment(d.lastSeenAt) + '.' : '';
  switch (d.status.screenTimeState) {
    case 'active': return { tone: 'green', title: 'Reçues et actives sur le Samsung', detail: 'L’application déclare appliquer ces limites.' + seen };
    case 'partial': return { tone: 'orange', title: 'Reçues · appliquées en partie', detail: 'L’accès aux statistiques d’usage n’est pas accordé sur le Samsung : les plages horaires et la pause s’appliquent, mais ni la durée quotidienne ni les limites par application.' + seen };
    case 'inactive': return { tone: 'red', title: 'Reçues · non appliquées', detail: 'Le service d’accessibilité Boussole est désactivé sur le Samsung : aucune limite horaire n’y est appliquée.' + seen };
    case 'off': return configured ? { tone: 'neutral', title: 'Reçues · état à confirmer', detail: 'Le Samsung a reçu cette révision. Son état d’application sera confirmé au prochain contact.' + seen } : { tone: 'neutral', title: 'Aucune limite horaire en vigueur', detail: 'Les limites horaires sont désactivées pour cet appareil.' + seen };
    default: return { tone: 'neutral', title: 'Reçues · état non communiqué', detail: 'Le Samsung n’a pas encore indiqué s’il applique ces limites.' + seen };
  }
}

export function ScreenTimeSettings({ device: d, profile, value, onChange, onPause, saving, dirty }: { device: LinkedDevice; profile?: { name: string; dailyMinutes: number[] }; value: ScreenTime; onChange: (next: ScreenTime) => void; onPause: (until: number) => void; saving: boolean; dirty: boolean }) {
  const [now, setNow] = useState(() => Date.now()), [search, setSearch] = useState(''), [pauseMinutes, setPauseMinutes] = useState(60);
  useEffect(() => { const timer = window.setInterval(() => setNow(Date.now()), 30000); return () => clearInterval(timer); }, []);
  const zones = useMemo(() => {
    let list = FALLBACK_ZONES;
    try { const supported = (Intl as unknown as { supportedValuesOf?: (key: string) => string[] }).supportedValuesOf?.('timeZone'); if (supported?.length) list = ['UTC', ...supported]; } catch { /* liste réduite */ }
    return [...new Set([value.timezone, ...list])].filter(usableTimezone).sort((a, b) => a.localeCompare(b, 'fr-FR'));
  }, [value.timezone]);
  const status = screenTimeStatus(d, value, now, dirty), pauseOn = value.pauseUntil > now;
  const deviceZone = d.status.deviceTimezone, zoneDiffers = !!deviceZone && deviceZone !== value.timezone;
  const limits = new Map(value.appLimits.map(item => [item.packageName, item.minutes])), allowed = new Set(value.alwaysAllowed);
  const installed = new Set(d.apps.map(app => app.packageName));
  const listed = [...d.apps, ...[...limits.keys(), ...allowed].filter(name => !installed.has(name)).map(name => ({ packageName: name, label: name + ' (absente de la dernière liste reçue)' }))];
  const query = search.toLocaleLowerCase('fr-FR'), visible = listed.filter(app => app.label.toLocaleLowerCase('fr-FR').includes(query));
  function setDay(day: number, minutes: number) { onChange({ ...value, dailyMinutes: value.dailyMinutes.map((current, index) => index === day ? minutes : current) }); }
  function setRanges(day: number, ranges: ScreenTime['allowedRanges'][number]) { onChange({ ...value, allowedRanges: value.allowedRanges.map((current, index) => index === day ? ranges : current) }); }
  function setMode(name: string, mode: string) {
    const appLimits = value.appLimits.filter(item => item.packageName !== name), alwaysAllowed = value.alwaysAllowed.filter(item => item !== name);
    if (mode === 'limit') appLimits.push({ packageName: name, minutes: limits.get(name) ?? 60 });
    if (mode === 'always') alwaysAllowed.push(name);
    onChange({ ...value, appLimits, alwaysAllowed });
  }
  return <div className="screen-time">
    <div className={'st-status ' + status.tone}><Clock size={18}/><div><strong>{status.title}</strong><p>{status.detail}</p>
      {d.status.screenTimeMinutesToday !== undefined && d.status.screenTimeDate && <p>Temps d’écran compté par le Samsung le {d.status.screenTimeDate.split('-').reverse().join('/')} : <strong>{span(d.status.screenTimeMinutesToday)}</strong>. Durée estimée, relevée au dernier contact ; elle n’est pas mise à jour en continu.</p>}
    </div></div>
    {zoneDiffers && <p className="android-warning">Le Samsung est réglé sur le fuseau « {deviceZone} », alors que ces règles utilisent « {value.timezone} ». Les jours et les heures ci-dessous sont comptés dans le fuseau des règles.{usableTimezone(deviceZone) && <> <button type="button" className="st-link" onClick={() => onChange({ ...value, timezone: deviceZone })}>Utiliser le fuseau du Samsung</button></>}</p>}

    <div className="st-pause"><div><strong>{pauseOn ? 'Pause demandée jusqu’au ' + moment(value.pauseUntil) : 'Pause immédiate de l’appareil'}</strong><p>Pendant une pause, les applications sont remplacées par un écran Boussole. Le téléphone, les appels d’urgence, les réglages et les applications « toujours autorisées » restent accessibles. La pause commence lorsque le Samsung reçoit la règle — délai non garanti — et se termine à l’heure indiquée, même hors connexion.</p></div>
      {pauseOn ? <Button variant="outline" disabled={saving} onClick={() => onPause(0)}><Play size={16}/>Lever la pause</Button> : <div className="st-pause-actions"><DurationInput label="Durée de la pause" minutes={pauseMinutes} min={1} onChange={setPauseMinutes}/><Button variant="outline" disabled={saving} onClick={() => onPause(Date.now() + pauseMinutes * 60000)}><Pause size={16}/>Mettre en pause</Button></div>}
    </div>
    <p className="android-privacy">« Mettre en pause » et « Lever la pause » enregistrent aussitôt les règles, y compris les autres modifications en cours sur cet appareil.</p>

    <div className="device-rule"><div><strong>Appliquer les limites horaires</strong><p>Durée quotidienne, plages autorisées et limites par application. Désactivé : seules la pause et les listes de blocage s’appliquent.</p></div><Switch checked={value.enabled} onCheckedChange={enabled => onChange({ ...value, enabled })} aria-label="Activer les limites horaires"/></div>
    <label className="st-zone">Fuseau horaire des règles<select value={value.timezone} onChange={e => onChange({ ...value, timezone: e.target.value })}>{zones.map(zone => <option key={zone} value={zone}>{zone}</option>)}</select></label>

    {profile && profile.dailyMinutes.length === 7 && (() => {
      const next = screenTimeFromProfile(value, profile.dailyMinutes), same = value.enabled && next.dailyMinutes.every((minutes, day) => minutes === value.dailyMinutes[day]);
      return <div className="st-profile"><div><strong>Durées du profil de {profile.name}</strong>
        <p>{DAYS.map((label, day) => label.slice(0, 3) + '. ' + (next.dailyMinutes[day] >= UNLIMITED_MINUTES ? 'sans limite' : next.dailyMinutes[day] === 0 ? 'aucun temps' : span(next.dailyMinutes[day]))).join(' · ')}</p>
        <p>Réglées dans « Chaque jour, sa durée » pour les navigateurs équipés de l’extension. « Reprendre ces durées » active les limites horaires de ce Samsung avec ces durées (à enregistrer ensuite) ; les plages, les règles par application et la pause ne changent pas. Ce Samsung compte son propre temps : il ne s’additionne pas à celui des autres appareils.</p></div>
        {same ? <span className="st-none">Durées déjà reprises</span> : <Button variant="outline" onClick={() => onChange(next)}>Reprendre ces durées</Button>}</div>;
    })()}
    <h3 className="st-title">Durée et plages par jour</h3>
    <p className="android-privacy">La durée quotidienne additionne le temps passé au premier plan dans les applications limitables, d’après les statistiques d’usage d’Android : c’est une estimation. Sans plage, toute la journée est autorisée. Une plage ne traverse pas minuit : pour 21:00 → 07:00, créez 21:00 → 00:00 et, le lendemain, 00:00 → 07:00.</p>
    <div className="st-days">{DAYS.map((label, day) => { const ranges = value.allowedRanges[day] ?? []; return <div className="st-day" key={label}>
      <strong>{label}</strong>
      <div className="st-limit">
        <label>Durée maximale<select value={value.dailyMinutes[day] >= UNLIMITED_MINUTES ? 'none' : 'limit'} onChange={e => setDay(day, e.target.value === 'none' ? UNLIMITED_MINUTES : 60)}><option value="none">Sans limite de durée</option><option value="limit">Durée limitée, à la minute près</option></select></label>
        {value.dailyMinutes[day] < UNLIMITED_MINUTES && <DurationInput label={label + ' : durée maximale'} minutes={value.dailyMinutes[day]} min={0} onChange={minutes => setDay(day, minutes)}/>}
        {value.dailyMinutes[day] === 0 && <span className="st-none">Aucun temps ce jour-là.</span>}
      </div>
      <div className="st-ranges">{ranges.length === 0 && <span className="st-none">Toute la journée</span>}
        {ranges.map((range, index) => <div className="st-range" key={index}>
          <input type="time" aria-label={label + ' : début de la plage ' + (index + 1)} value={clock(range.start)} onChange={e => { const start = fromClock(e.target.value, false); if (start !== null) setRanges(day, ranges.map((item, at) => at === index ? { ...item, start } : item)); }}/>
          <span aria-hidden="true">→</span>
          <input type="time" aria-label={label + ' : fin de la plage ' + (index + 1)} value={clock(range.end)} onChange={e => { const end = fromClock(e.target.value, true); if (end !== null) setRanges(day, ranges.map((item, at) => at === index ? { ...item, end } : item)); }}/>
          <button type="button" className="st-icon" aria-label={label + ' : retirer la plage ' + (index + 1)} onClick={() => setRanges(day, ranges.filter((_, at) => at !== index))}><Trash2 size={16}/></button>
          {range.start >= range.end && <em role="alert">La fin doit être après le début.</em>}
        </div>)}
        {ranges.length < MAX_RANGES && <button type="button" className="st-link" onClick={() => setRanges(day, [...ranges, ranges.length ? { start: Math.min(ranges[ranges.length - 1].end, 1380), end: 1440 } : { start: 480, end: 1200 }])}><Plus size={14}/>Ajouter une plage autorisée</button>}
      </div>
    </div>; })}</div>
    <button type="button" className="st-link" onClick={() => onChange({ ...value, dailyMinutes: value.dailyMinutes.map(() => value.dailyMinutes[0]), allowedRanges: value.allowedRanges.map(() => value.allowedRanges[0].map(range => ({ ...range }))) })}>Recopier le lundi sur les six autres jours</button>

    <h3 className="st-title">Règle par application</h3>
    <p className="android-privacy">« Toujours autorisée » : hors durée générale, plages et pause (devoirs, musique, messagerie familiale…). « Limite quotidienne » : durée propre à l’application, en plus de la règle générale. Le téléphone, les réglages, l’écran d’accueil et l’horloge ne sont jamais limités. Maximum {MAX_APPS} applications par catégorie.</p>
    <Input aria-label="Rechercher une application pour les limites horaires" placeholder="Rechercher une application…" value={search} onChange={e => setSearch(e.target.value)}/>
    <div className="st-apps">{visible.map(app => { const mode = limits.has(app.packageName) ? 'limit' : allowed.has(app.packageName) ? 'always' : 'general'; return <div className="st-app" key={app.packageName}>
      <span>{app.label}</span>
      <select aria-label={'Règle pour ' + app.label} value={mode} onChange={e => setMode(app.packageName, e.target.value)}><option value="general">Règle générale</option><option value="always" disabled={mode !== 'always' && allowed.size >= MAX_APPS}>Toujours autorisée</option><option value="limit" disabled={mode !== 'limit' && limits.size >= MAX_APPS}>Limite quotidienne</option></select>
      {mode === 'limit' && <><DurationInput label={'Durée quotidienne pour ' + app.label} minutes={limits.get(app.packageName) ?? 60} min={1} onChange={minutes => onChange({ ...value, appLimits: value.appLimits.map(item => item.packageName === app.packageName ? { ...item, minutes } : item) })}/><span className="st-none">par jour</span></>}
    </div>; })}</div>
    {!d.apps.length && <p className="android-privacy">La liste des applications apparaîtra après une synchronisation du Samsung.</p>}
    <p className="android-privacy">Limites connues : l’heure et la date réglées sur le Samsung font foi (un changement d’heure manuel fausse les plages) ; en écran partagé, seule la dernière application activée est comptée ; le retrait du service d’accessibilité ou la désinstallation de Boussole désactive ces limites. Elles restent appliquées hors connexion une fois reçues.</p>
  </div>;
}

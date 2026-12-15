'use client';
import { Check, Clock, Hourglass, X } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { pendingTimeRequest, supportsExtraTime, type LinkedDevice, type TimeRequest } from '@/lib/device-model';

/**
 * Tableau de bord 0.7 : demande de temps en plus faite par l’enfant depuis l’écran de pause du Samsung, et réponse du parent.
 * La demande apparaît ici à la synchronisation suivante du Samsung (visée immédiate, sans garantie) ; depuis la 0.8, une notification Web Push
 * prévient aussi les appareils du parent abonnés (carte « Être prévenu sur cet appareil », lib/parent-alerts.ts).
 */
export type ExtraTimeAnswer = (decision: 'granted' | 'refused', minutes: number, requestId: string | null) => void;
const REASONS: Record<TimeRequest['reason'], string> = { schedule: 'en dehors des plages horaires autorisées', daily: 'durée maximale du jour atteinte', app: 'durée de l’application atteinte' };
const GIFTS = [15, 30, 60];
const hour = (at: number) => new Date(at).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' });
export function duration(minutes: number) {
  if (minutes < 60) return minutes + ' min';
  const rest = minutes % 60; return Math.floor(minutes / 60) + ' h' + (rest ? ' ' + String(rest).padStart(2, '0') : '');
}

/** Demande en attente, affichée en haut de la carte de l’appareil sans avoir à ouvrir les réglages. */
export function ExtraTimeRequest({ device: d, busy, onAnswer }: { device: LinkedDevice; busy: boolean; onAnswer: ExtraTimeAnswer }) {
  const request = pendingTimeRequest(d, Date.now()); if (!request) return null;
  return <div className="st-pause extra-request" role="status"><div><strong><Hourglass size={16}/> Demande de temps en plus : {duration(request.minutes)}</strong>
    <p>Envoyée à {hour(request.requestedAt)} (heure du Samsung){request.appLabel ? ' depuis ' + request.appLabel : ''} : {REASONS[request.reason]}. Si vous accordez ce temps, il commencera quand le Samsung recevra votre réponse, à sa prochaine synchronisation (sans délai garanti).</p></div>
    <div className="st-pause-actions"><Button onClick={() => onAnswer('granted', request.minutes, request.id)} disabled={busy}><Check size={16}/>Accorder {duration(request.minutes)}</Button><Button variant="outline" onClick={() => onAnswer('refused', 0, request.id)} disabled={busy}><X size={16}/>Refuser</Button></div></div>;
}

/** État du temps en plus et temps donné sans demande, dans les réglages de l’appareil. */
export function ExtraTimeSettings({ device: d, busy, onAnswer }: { device: LinkedDevice; busy: boolean; onAnswer: ExtraTimeAnswer }) {
  const now = Date.now(), supported = supportsExtraTime(d.status.appVersion), last = d.policy.extraTime, until = d.status.extraTimeUntil;
  const received = d.appliedRevision >= d.policyRevision, waiting = supported ? pendingTimeRequest(d, now) : null;
  let state: { tone: string; title: string; detail: string };
  if (waiting) state = { tone: 'orange', title: 'Demande en attente : ' + duration(waiting.minutes), detail: 'Pour répondre, utilisez les boutons « Accorder » ou « Refuser » dans l’encadré « Demande de temps en plus », tout en haut de la fiche de cet appareil.' };
  else if (!supported) state = { tone: 'orange', title: 'Boussole 0.7.0 nécessaire sur le Samsung', detail: (d.status.appVersion ? 'Version installée : ' + d.status.appVersion + '. ' : '') + 'Installez l’application 0.7.0 par-dessus, sans désinstaller, pour que votre enfant puisse demander du temps et que vous puissiez lui en donner.' };
  else if (until && until > now) state = { tone: 'green', title: 'Temps en plus en cours jusqu’à ' + hour(until), detail: 'Heure du Samsung, d’après sa dernière synchronisation. Les plages horaires et les durées ne bloquent pas jusque-là ; la pause immédiate et les applications bloquées restent bloquées.' };
  else if (last?.decision === 'granted' && !received) state = { tone: 'orange', title: 'Accord de ' + duration(last.minutes) + ' envoyé, pas encore reçu', detail: 'Le temps commencera quand le Samsung recevra votre réponse. Un accord reçu plus de trois heures après votre décision est ignoré.' };
  else if (last) state = { tone: '', title: (last.decision === 'granted' ? 'Dernier accord : ' + duration(last.minutes) : 'Dernière demande refusée') + ', le ' + new Date(last.decidedAt).toLocaleString('fr-FR', { dateStyle: 'medium', timeStyle: 'short' }), detail: 'Aucun temps en plus en cours d’après la dernière synchronisation.' };
  else state = { tone: '', title: 'Aucun temps en plus pour l’instant', detail: 'Quand une limite met une application en pause, votre enfant peut demander 15, 30 ou 60 minutes depuis l’écran de pause. La demande s’affiche alors tout en haut de la fiche de cet appareil, dans un encadré « Demande de temps en plus » avec les boutons « Accorder » et « Refuser ».' };
  return <div className="screen-time extra-time">
    <div className={'st-status ' + state.tone}><Clock size={18}/><div><strong>{state.title}</strong><p>{state.detail}</p></div></div>
    <div className="st-pause"><div><strong>Donner du temps en plus maintenant</strong><p>Sans attendre de demande. S’ajoute à partir de la réception par le Samsung et remplace un temps en plus encore en cours.</p></div>
      <div className="st-pause-actions">{GIFTS.map(minutes => <Button key={minutes} variant="outline" onClick={() => onAnswer('granted', minutes, null)} disabled={busy || !supported}>+ {duration(minutes)}</Button>)}</div></div>
    <p className="android-privacy">Une demande apparaît tout en haut de la fiche de cet appareil, sur cette page actualisée toutes les 30 secondes, dès que le Samsung s’est synchronisé. Pour être prévenu par une notification, activez « Être prévenu sur cet appareil » en haut de la page, sur votre iPhone ou votre ordinateur. La demande transmet la durée souhaitée, l’heure et le nom de l’application en pause ; votre enfant en est informé sur l’écran de pause. Le temps en plus ne lève ni la pause immédiate ni les applications bloquées.</p>
  </div>;
}

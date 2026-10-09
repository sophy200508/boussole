import { getChatGPTUser } from '@/app/chatgpt-auth';
import { database } from '@/lib/database';
import { removeAndroidObjects } from '@/lib/android-storage';
import { childSchema, reportSchema } from '@/lib/model';
import { z } from 'zod';
export const dynamic='force-dynamic';
const reply=(body:unknown,status=200)=>Response.json(body,{status,headers:{'Cache-Control':'no-store'}});
export async function GET() {
  const user=await getChatGPTUser();if(!user)return reply({error:'Reconnectez-vous pour ouvrir votre espace.'},401);
  try {
    const db=database();
    const [c,r]=await Promise.all([
      db.prepare('SELECT data, revision, updated_at FROM children WHERE owner_id = ? ORDER BY updated_at ASC').bind(user.userId).all<{data:string,revision:number,updated_at:string}>(),
      db.prepare("SELECT data FROM reports WHERE owner_id = ? AND json_extract(data, '$.format') = 'boussole-report-v1' ORDER BY generated_at DESC LIMIT 100").bind(user.userId).all<{data:string}>(),
    ]);
    return reply({children:c.results.map(row=>({...JSON.parse(row.data),revision:row.revision,updatedAt:row.updated_at})),reports:r.results.map(row=>JSON.parse(row.data))});
  } catch(error) { console.error('Family read failed',error instanceof Error?error.message:'storage');return reply({error:'Impossible de charger vos données. Réessayez.'},503); }
}
const mutation=z.discriminatedUnion('action',[
  z.object({action:z.literal('save'),child:childSchema,expectedRevision:z.number().int().min(0)}),
  z.object({action:z.literal('delete'),id:z.string().uuid(),expectedRevision:z.number().int().min(1)}),
  z.object({action:z.literal('import'),report:reportSchema}),
  z.object({action:z.literal('deleteReports'),childId:z.string().uuid()}),
]);
export async function POST(request:Request) {
  const user=await getChatGPTUser();if(!user)return reply({error:'Reconnectez-vous avant d’enregistrer.'},401);
  if(request.headers.get('sec-fetch-site')==='cross-site')return reply({error:'Requête non autorisée.'},403);
  const origin=request.headers.get('origin');
  if(origin&&origin!==new URL(request.url).origin)return reply({error:'Origine non autorisée.'},403);
  if(!request.headers.get('content-type')?.includes('application/json'))return reply({error:'Format JSON requis.'},415);
  let input;
  try { const text=await request.text();if(text.length>1500000)return reply({error:'Fichier trop volumineux (maximum 1,5 Mo).'},413);input=mutation.parse(JSON.parse(text)); }
  catch(error) {return reply({error:error instanceof z.ZodError?error.issues[0]?.message??'Données invalides.':'Données illisibles.'},400);}
  try {
    const db=database();
    if(input.action==='save') {
      const now=new Date().toISOString(),c=input.child;
      if(input.expectedRevision===0) {
        const count=await db.prepare('SELECT COUNT(*) AS n FROM children WHERE owner_id = ?').bind(user.userId).first<{n:number}>();
        if((count?.n??0)>=20)return reply({error:'Vous pouvez créer jusqu’à 20 profils.'},400);
        const result=await db.prepare('INSERT INTO children (id, owner_id, revision, data, updated_at) VALUES (?, ?, 1, ?, ?) ON CONFLICT(id) DO NOTHING').bind(c.id,user.userId,JSON.stringify(c),now).run();
        if(!result.meta.changes)return reply({error:'Ce profil existe déjà. Rechargez la page.'},409);
      } else {
        const result=await db.prepare('UPDATE children SET data = ?, revision = revision + 1, updated_at = ? WHERE id = ? AND owner_id = ? AND revision = ?').bind(JSON.stringify(c),now,c.id,user.userId,input.expectedRevision).run();
        if(!result.meta.changes)return reply({error:'Le profil a changé dans une autre fenêtre. Rechargez avant de modifier.'},409);
      }
      return reply({child:{...c,revision:input.expectedRevision+1,updatedAt:now}});
    }
    if(input.action==='delete') {
      const owned=await db.prepare('SELECT id FROM children WHERE id = ? AND owner_id = ? AND revision = ?').bind(input.id,user.userId,input.expectedRevision).first();
      if(!owned)return reply({error:'Ce profil a changé. Rechargez avant de le supprimer.'},409);
      await removeAndroidObjects(db,user.userId,input.id);
      const result=await db.prepare('DELETE FROM children WHERE id = ? AND owner_id = ? AND revision = ?').bind(input.id,user.userId,input.expectedRevision).run();
      return result.meta.changes?reply({ok:true}):reply({error:'Ce profil a changé. Rechargez avant de le supprimer.'},409);
    }
    const childId=input.action==='import'?input.report.childId:input.childId;
    const owned=await db.prepare('SELECT id FROM children WHERE id = ? AND owner_id = ?').bind(childId,user.userId).first();
    if(!owned)return reply({error:'Ce rapport ne correspond à aucun de vos profils.'},404);
    if(input.action==='deleteReports') { await removeAndroidObjects(db,user.userId,childId);await db.prepare('DELETE FROM reports WHERE child_id = ? AND owner_id = ?').bind(childId,user.userId).run();return reply({ok:true}); }
    const r=input.report;
    if(new Date(r.generatedAt).getTime()>Date.now()+86400000)return reply({error:'La date du rapport est incohérente.'},400);
    const previous=await db.prepare('SELECT id, generated_at FROM reports WHERE child_id = ? AND device_id = ? AND owner_id = ? ORDER BY generated_at DESC LIMIT 1').bind(childId,r.deviceId,user.userId).first<{id:string,generated_at:string}>();
    if(previous&&previous.generated_at>=r.generatedAt)return reply({ok:true,duplicate:true});
    await db.batch([
      db.prepare('DELETE FROM reports WHERE child_id = ? AND device_id = ? AND owner_id = ?').bind(childId,r.deviceId,user.userId),
      db.prepare('INSERT INTO reports (id, owner_id, child_id, device_id, generated_at, data) VALUES (?, ?, ?, ?, ?, ?)').bind(r.id,user.userId,childId,r.deviceId,r.generatedAt,JSON.stringify(r)),
    ]);
    return reply({ok:true});
  } catch(error) { console.error('Family mutation failed',error instanceof Error?error.message:'storage');return reply({error:'L’enregistrement a échoué. Vos modifications restent à l’écran ; réessayez.'},503); }
}

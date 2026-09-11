import { z } from 'zod';
export const weekdays = ['Lundi', 'Mardi', 'Mercredi', 'Jeudi', 'Vendredi', 'Samedi', 'Dimanche'];
export const domainSchema = z.string().trim().toLowerCase().max(253).regex(/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$/, 'Saisissez un domaine, par exemple youtube.com.');
const clock = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/);
export const routineSchema = z.object({
  id: z.string().uuid(), name: z.string().trim().min(1).max(40), start: clock, end: clock,
  days: z.array(z.number().int().min(0).max(6)).min(1).max(7), enabled: z.boolean(),
}).refine(r => r.start !== r.end, 'Les heures de début et de fin doivent être différentes.');
export const childSchema = z.object({
  id: z.string().uuid(), name: z.string().trim().min(1).max(40), age: z.number().int().min(3).max(17),
  color: z.enum(['teal', 'blue', 'orange', 'pink']),
  dailyMinutes: z.array(z.number().int().min(0).max(1440)).length(7),
  routines: z.array(routineSchema).max(20),
  apps: z.array(z.object({ id: z.string().min(1).max(60), name: z.string().trim().min(1).max(60), domains: z.array(domainSchema).min(1).max(20), blocked: z.boolean(), minutes: z.number().int().min(0).max(1440).nullable() })).max(50),
  categories: z.object({ adult: z.boolean(), gambling: z.boolean(), social: z.boolean(), games: z.boolean(), video: z.boolean() }),
  websites: z.array(z.object({ id: z.string().uuid(), domain: domainSchema, action: z.enum(['allow','block']) })).max(100),
  history: z.boolean(),
  timezone: z.string().max(60).refine(v => { try { new Intl.DateTimeFormat('fr', {timeZone:v}); return true; } catch { return false; } }),
  pauseUntil: z.string().datetime().nullable(),
  bonus: z.object({ date:z.string().regex(/^\d{4}-\d{2}-\d{2}$/), minutes:z.number().int().min(0).max(240) }).nullable(),
});
export type Child = z.infer<typeof childSchema>;
export type SavedChild = Child & { revision: number; updatedAt: string };
export const reportSchema = z.object({
  format:z.literal('boussole-report-v1'), id:z.string().uuid(), childId:z.string().uuid(),
  deviceId:z.string().uuid(), deviceLabel:z.string().trim().min(1).max(80),
  policyVersion:z.number().int().min(1), generatedAt:z.string().datetime(),
  days:z.array(z.object({ date:z.string().regex(/^\d{4}-\d{2}-\d{2}$/), seconds:z.number().min(0).max(90000),
    byDomain:z.record(domainSchema,z.number().min(0).max(90000)).refine(x=>Object.keys(x).length<=1000),
  })).max(30),
  events:z.array(z.object({ id:z.string().uuid(), at:z.string().datetime(), domain:domainSchema,
    title:z.string().max(300), kind:z.enum(['visit','blocked','youtube']), detail:z.string().max(300),
  })).max(1500),
});
export type Report = z.infer<typeof reportSchema>;
export const categories = [
  {id:'adult', name:'Contenu pour adultes', detail:'Domaines pornographiques de la liste intégrée', domains:['pornhub.com','xvideos.com','xnxx.com','xhamster.com','redtube.com','youporn.com','onlyfans.com']},
  {id:'gambling', name:"Jeux d’argent", detail:'Paris sportifs et casinos de la liste intégrée', domains:['bet365.com','bwin.com','unibet.fr','unibet.com','winamax.fr','betclic.fr','pokerstars.fr']},
  {id:'social', name:'Réseaux sociaux', detail:'Accès aux sites, sans lecture des messages', domains:['instagram.com','tiktok.com','snapchat.com','facebook.com','x.com','twitter.com','reddit.com','discord.com']},
  {id:'games', name:'Jeux en ligne', detail:'Sites de jeux de la liste intégrée', domains:['roblox.com','poki.com','crazygames.com','friv.com','y8.com']},
  {id:'video', name:'Vidéos et streaming', detail:'Accès aux sites de la liste intégrée', domains:['youtube.com','youtu.be','twitch.tv','netflix.com','disneyplus.com','dailymotion.com']},
] as const;
export function newChild(name:string,age:number,color:Child['color']='teal'):Child {
  return {id:crypto.randomUUID(),name,age,color,dailyMinutes:[60,60,60,60,60,120,120],
    routines:[{id:crypto.randomUUID(),name:'La nuit, on déconnecte',start:'20:30',end:'07:30',days:[0,1,2,3,4,5,6],enabled:true}],
    apps:[
      {id:'youtube',name:'YouTube',domains:['youtube.com','youtu.be'],blocked:false,minutes:30},
      {id:'roblox',name:'Roblox · site web',domains:['roblox.com'],blocked:false,minutes:30},
      {id:'tiktok',name:'TikTok',domains:['tiktok.com'],blocked:false,minutes:20},
      {id:'instagram',name:'Instagram',domains:['instagram.com'],blocked:false,minutes:null},
      {id:'netflix',name:'Netflix',domains:['netflix.com'],blocked:false,minutes:null},
      {id:'discord',name:'Discord',domains:['discord.com'],blocked:false,minutes:null},
    ], categories:{adult:true,gambling:true,social:false,games:false,video:false},websites:[],history:true,timezone:'Europe/Paris',pauseUntil:null,bonus:null};
}
export function duration(minutes:number) { const m=Math.round(minutes);return m<60?`${m} min`:`${Math.floor(m/60)} h${m%60?' '+String(m%60).padStart(2,'0'):''}`; }
export function dateKey(date=new Date(),timezone='Europe/Paris') { return new Intl.DateTimeFormat('en-CA',{timeZone:timezone,year:'numeric',month:'2-digit',day:'2-digit'}).format(date); }
export function dayIndex(date=new Date(),timezone='Europe/Paris') { return ['Mon','Tue','Wed','Thu','Fri','Sat','Sun'].indexOf(new Intl.DateTimeFormat('en-US',{weekday:'short',timeZone:timezone}).format(date)); }
export function latestReports(reports:Report[],childId?:string) {
  const latest=new Map<string,Report>();
  for(const r of reports) if((!childId||r.childId===childId)&&(!latest.has(r.deviceId)||latest.get(r.deviceId)!.generatedAt<r.generatedAt)) latest.set(r.deviceId,r);
  return [...latest.values()];
}
export function policyExport(child:SavedChild) { return {format:'boussole-policy-v1',version:child.revision,exportedAt:new Date().toISOString(),child,categoryDomains:Object.fromEntries(categories.map(c=>[c.id,[...c.domains]]))}; }

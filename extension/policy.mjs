const DOMAIN=/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$/;
const UUID=/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
export const CATEGORY_DOMAINS={adult:['pornhub.com','xvideos.com','xnxx.com','xhamster.com','redtube.com','youporn.com','onlyfans.com'],gambling:['bet365.com','bwin.com','unibet.fr','unibet.com','winamax.fr','betclic.fr','pokerstars.fr'],social:['instagram.com','tiktok.com','snapchat.com','facebook.com','x.com','twitter.com','reddit.com','discord.com'],games:['roblox.com','poki.com','crazygames.com','friv.com','y8.com'],video:['youtube.com','youtu.be','twitch.tv','netflix.com','disneyplus.com','dailymotion.com']};
const assert=(condition,message)=>{if(!condition)throw new Error(message);};
const integer=(v,min,max)=>Number.isInteger(v)&&v>=min&&v<=max;
export function validatePolicy(input) {
  assert(input?.format==='boussole-policy-v1'&&integer(input.version,1,1e9),'Le fichier n’est pas un fichier de règles Boussole.');
  const c=input.child;
  assert(c&&UUID.test(c.id)&&typeof c.name==='string'&&c.name.trim().length>0&&c.name.length<=40,'Profil invalide.');
  assert(integer(c.age,3,17),'Âge invalide.');
  assert(Array.isArray(c.dailyMinutes)&&c.dailyMinutes.length===7&&c.dailyMinutes.every(n=>integer(n,0,1440)),'Limites quotidiennes invalides.');
  assert(typeof c.timezone==='string','Fuseau horaire absent.');new Intl.DateTimeFormat('fr',{timeZone:c.timezone});
  assert(Array.isArray(c.routines)&&c.routines.length<=20,'Routines invalides.');
  for(const r of c.routines)assert(UUID.test(r.id)&&typeof r.name==='string'&&r.name.length<=40&&/^([01]\d|2[0-3]):[0-5]\d$/.test(r.start)&&/^([01]\d|2[0-3]):[0-5]\d$/.test(r.end)&&r.start!==r.end&&Array.isArray(r.days)&&r.days.length>0&&r.days.length<=7&&r.days.every(d=>integer(d,0,6))&&typeof r.enabled==='boolean','Une routine est invalide.');
  assert(Array.isArray(c.apps)&&c.apps.length<=50,'Liste de sites invalide.');
  for(const a of c.apps)assert(typeof a.id==='string'&&typeof a.name==='string'&&a.name.length<=60&&Array.isArray(a.domains)&&a.domains.length>0&&a.domains.length<=20&&a.domains.every(d=>typeof d==='string'&&d.length<=253&&DOMAIN.test(d))&&typeof a.blocked==='boolean'&&(a.minutes===null||integer(a.minutes,0,1440)),'Un site est invalide.');
  assert(Array.isArray(c.websites)&&c.websites.length<=100,'Exceptions invalides.');
  for(const w of c.websites)assert(UUID.test(w.id)&&typeof w.domain==='string'&&w.domain.length<=253&&DOMAIN.test(w.domain)&&['block','allow'].includes(w.action),'Une exception est invalide.');
  assert(c.categories&&Object.keys(CATEGORY_DOMAINS).every(k=>typeof c.categories[k]==='boolean'),'Catégories invalides.');
  assert(typeof c.history==='boolean','Réglage de confidentialité invalide.');
  assert(c.pauseUntil===null||(typeof c.pauseUntil==='string'&&Number.isFinite(Date.parse(c.pauseUntil))),'Pause invalide.');
  assert(c.bonus===null||(c.bonus&&/^\d{4}-\d{2}-\d{2}$/.test(c.bonus.date)&&integer(c.bonus.minutes,0,240)),'Bonus invalide.');
  return {format:'boussole-policy-v1',version:input.version,child:c};
}
export function parts(at,timezone) {
  const parts=new Intl.DateTimeFormat('en-US',{timeZone:timezone,year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23',weekday:'short'}).formatToParts(new Date(at));
  const p=Object.fromEntries(parts.map(x=>[x.type,x.value]));
  return {date:p.year+'-'+p.month+'-'+p.day,day:['Mon','Tue','Wed','Thu','Fri','Sat','Sun'].indexOf(p.weekday),minutes:Number(p.hour)*60+Number(p.minute)};
}
const minutes=(clock)=>Number(clock.slice(0,2))*60+Number(clock.slice(3));
export const matches=(host,domain)=>host===domain||host.endsWith('.'+domain);
export function routineAt(c,at) {
  const t=parts(at,c.timezone);
  return c.routines.find(r=>{if(!r.enabled)return false;const start=minutes(r.start),end=minutes(r.end);
    return start<end?r.days.includes(t.day)&&t.minutes>=start&&t.minutes<end:
      (r.days.includes(t.day)&&t.minutes>=start)||(r.days.includes((t.day+6)%7)&&t.minutes<end);
  });
}
export function globalReason(policy,ledger,at) {
  if(!policy)return null;const c=policy.child,t=parts(at,c.timezone);
  if(c.pauseUntil&&Date.parse(c.pauseUntil)>at)return 'Une pause de navigation est prévue.';
  const routine=routineAt(c,at);if(routine)return routine.name+' · '+routine.start+'–'+routine.end;
  const limit=c.dailyMinutes[t.day]+(c.bonus?.date===t.date?c.bonus.minutes:0);
  if((ledger.days[t.date]?.seconds??0)>=limit*60)return 'Le temps de navigation prévu pour aujourd’hui est terminé.';
  return null;
}
export function appSeconds(app,day) {return Object.entries(day?.byDomain??{}).reduce((s,[host,sec])=>s+(app.domains.some(d=>matches(host,d))?sec:0),0);}
export function blockedReason(host,policy,ledger,at) {
  if(!policy)return null;const general=globalReason(policy,ledger,at);if(general)return general;
  const c=policy.child,t=parts(at,c.timezone),apps=c.apps.filter(a=>a.domains.some(d=>matches(host,d)));
  const quota=apps.find(a=>a.minutes!==null&&appSeconds(a,ledger.days[t.date])>=a.minutes*60);if(quota)return 'Le temps prévu pour '+quota.name+' est terminé.';
  const exception=[...c.websites].filter(w=>matches(host,w.domain)).sort((a,b)=>b.domain.split('.').length-a.domain.split('.').length)[0];
  if(exception)return exception.action==='block'?'Ce site figure dans les sites bloqués.':null;
  if(apps.some(a=>a.blocked))return 'L’accès à cette application web est bloqué.';
  if(Object.entries(CATEGORY_DOMAINS).some(([k,domains])=>c.categories[k]&&domains.some(d=>matches(host,d))))return 'Ce site appartient à une catégorie bloquée.';
  return null;
}
export function rulesFor(policy,ledger,at,blockUrl) {
  if(!policy)return [];const c=policy.child,t=parts(at,c.timezone);let id=1;const rules=[];
  const redirect={type:'redirect',redirect:{url:blockUrl}};
  const add=(domain,priority,action=redirect)=>rules.push({id:id++,priority,action,condition:{requestDomains:[domain],resourceTypes:['main_frame']}});
  if(globalReason(policy,ledger,at))rules.push({id:id++,priority:2000,action:redirect,condition:{regexFilter:'^https?://',resourceTypes:['main_frame']}});
  for(const [key,domains]of Object.entries(CATEGORY_DOMAINS))if(c.categories[key])for(const d of domains)add(d,300);
  for(const a of c.apps)for(const d of a.domains){if(a.blocked)add(d,400);if(a.minutes!==null&&appSeconds(a,ledger.days[t.date])>=a.minutes*60)add(d,1500);}
  for(const w of c.websites)add(w.domain,500+w.domain.split('.').length,w.action==='allow'?{type:'allow'}:redirect);
  return rules;
}
export function settle(ledger,cursor,at,timezone) {
  if(!cursor?.active||!cursor.domain||!DOMAIN.test(cursor.domain)||at<=cursor.at||at-cursor.at>90000)return ledger;
  // Split actual observed intervals at local midnight, including daylight-saving changes.
  for(let from=cursor.at;from<at;){const until=Math.min(at,from+1000),date=parts(from,timezone).date,sec=(until-from)/1000;
    const day=ledger.days[date]??{date,seconds:0,byDomain:{}};day.seconds+=sec;day.byDomain[cursor.domain]=(day.byDomain[cursor.domain]??0)+sec;ledger.days[date]=day;from=until;}
  return ledger;
}
export function trimLedger(ledger,at,timezone) {
  const oldest=parts(at-29*86400000,timezone).date;
  const dates=Object.keys(ledger.days).filter(d=>d>=oldest).sort().slice(-30);ledger.days=Object.fromEntries(dates.map(d=>[d,ledger.days[d]]));
  const cutoff=at-30*86400000;ledger.events=ledger.events.filter(e=>Date.parse(e.at)>=cutoff).slice(-1500);return ledger;
}
export function pageInfo(raw,title='') {
  let url;try{url=new URL(raw);}catch{return null;}if(!['http:','https:'].includes(url.protocol)||!DOMAIN.test(url.hostname))return null;
  const youtube=matches(url.hostname,'youtube.com')&&(url.pathname.startsWith('/watch')||url.pathname.startsWith('/shorts/')||url.pathname==='/results');
  // Do not keep URLs, fragments, login tokens or arbitrary query strings.
  const detail=youtube&&url.pathname==='/results'?'Recherche YouTube : '+(url.searchParams.get('search_query')??'').slice(0,200):youtube?'Page YouTube ouverte':'';
  return {domain:url.hostname,title:title.slice(0,300)||url.hostname,kind:youtube?'youtube':'visit',detail};
}

import { validatePolicy, parts, globalReason, blockedReason, rulesFor, settle, trimLedger, pageInfo } from './policy.mjs';
let queue=Promise.resolve();
function serial(fn){const result=queue.then(fn);queue=result.catch(()=>{});return result;}
const empty=()=>({days:{},events:[]});
let lastRules='';
async function applyRules(policy,ledger,at){
  const rules=rulesFor(policy,ledger,at,chrome.runtime.getURL('blocked.html'));
  const signature=JSON.stringify(rules);if(signature===lastRules)return;
  const old=await chrome.declarativeNetRequest.getDynamicRules();
  await chrome.declarativeNetRequest.updateDynamicRules({removeRuleIds:old.map(r=>r.id),addRules:rules});lastRules=signature;
}
async function initialize(){
  const data=await chrome.storage.local.get(['deviceId','deviceLabel']);
  if(!data.deviceId)await chrome.storage.local.set({deviceId:crypto.randomUUID(),deviceLabel:'Ordinateur enfant',ledger:empty()});
  await chrome.alarms.create('boussole-tick',{periodInMinutes:.5});chrome.idle.setDetectionInterval(60);await tick();
}
async function tick(){
  const data=await chrome.storage.local.get(['policy','ledger','cursor']),now=Date.now();
  if(!data.policy){await chrome.action.setBadgeText({text:'—'});return;}
  const ledger=trimLedger(settle(data.ledger??empty(),data.cursor,now,data.policy.child.timezone),now,data.policy.child.timezone);
  await applyRules(data.policy,ledger,now);
  const tabs=await chrome.tabs.query({});
  for(const tab of tabs){const info=pageInfo(tab.url??'',tab.title??'');if(!info)continue;const reason=blockedReason(info.domain,data.policy,ledger,now);
    if(reason){if(data.policy.child.history)appendEvent(ledger,{...info,kind:'blocked',detail:reason},now);try{await chrome.tabs.update(tab.id,{url:chrome.runtime.getURL('blocked.html')});}catch{}}
  }
  let cursor={at:now,active:false,domain:''};
  try{
    const window=await chrome.windows.getLastFocused();const idle=await chrome.idle.queryState(60);
    const [active]=await chrome.tabs.query({active:true,lastFocusedWindow:true});const info=pageInfo(active?.url??'',active?.title??'');
    if(window.focused&&idle==='active'&&info&&!blockedReason(info.domain,data.policy,ledger,now)){
      cursor={at:now,active:true,domain:info.domain};
      // The cursor URL is ephemeral state, not exported history; store only a SHA-256 digest.
      const hash=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(active.url??''));
      cursor.page=Array.from(new Uint8Array(hash)).map(b=>b.toString(16).padStart(2,'0')).join('');
      if(data.policy.child.history&&data.cursor?.page!==cursor.page)appendEvent(ledger,info,now);
    }
  }catch{}
  await chrome.storage.local.set({ledger:trimLedger(ledger,now,data.policy.child.timezone),cursor,lastError:null});
  const t=parts(now,data.policy.child.timezone),budget=data.policy.child.dailyMinutes[t.day]+(data.policy.child.bonus?.date===t.date?data.policy.child.bonus.minutes:0);
  const remaining=Math.max(0,Math.ceil(budget-(ledger.days[t.date]?.seconds??0)/60));
  await chrome.action.setBadgeText({text:globalReason(data.policy,ledger,now)?'II':String(remaining)});
  await chrome.action.setBadgeBackgroundColor({color:'#17635d'});
}
function appendEvent(ledger,info,at){const prev=ledger.events.at(-1);if(prev&&prev.domain===info.domain&&prev.kind===info.kind&&prev.title===info.title&&at-Date.parse(prev.at)<10000)return;ledger.events.push({id:crypto.randomUUID(),at:new Date(at).toISOString(),...info});}
async function safeTick(){try{await tick();}catch(e){await chrome.storage.local.set({lastError:'La protection a rencontré une erreur : '+String(e.message).slice(0,160)});await chrome.action.setBadgeText({text:'!'});await chrome.action.setBadgeBackgroundColor({color:'#ba4b42'});}}
chrome.runtime.onInstalled.addListener(()=>{void serial(initialize).catch(console.error);});
chrome.runtime.onStartup.addListener(()=>{void serial(initialize).catch(console.error);});
chrome.alarms.onAlarm.addListener(alarm=>{if(alarm.name==='boussole-tick')void serial(safeTick);});
chrome.tabs.onActivated.addListener(()=>{void serial(safeTick);});
chrome.tabs.onUpdated.addListener((_id,change)=>{if(change.url||change.status==='complete')void serial(safeTick);});
chrome.tabs.onRemoved.addListener(()=>{void serial(safeTick);});
chrome.windows.onFocusChanged.addListener(()=>{void serial(safeTick);});
chrome.idle.onStateChanged.addListener(()=>{void serial(safeTick);});
if(chrome.declarativeNetRequest.onRuleMatchedDebug)chrome.declarativeNetRequest.onRuleMatchedDebug.addListener(event=>{
  if(event.request.type!=='main_frame')return;void serial(async()=>{const data=await chrome.storage.local.get(['policy','ledger']);if(!data.policy?.child.history)return;const info=pageInfo(event.request.url);if(!info)return;const reason=blockedReason(info.domain,data.policy,data.ledger??empty(),Date.now());if(!reason)return;const ledger=data.ledger??empty();appendEvent(ledger,{...info,kind:'blocked',detail:reason},Date.now());await chrome.storage.local.set({ledger:trimLedger(ledger,Date.now(),data.policy.child.timezone)});});
});
const toHex=bytes=>Array.from(new Uint8Array(bytes)).map(v=>v.toString(16).padStart(2,'0')).join('');
async function pinHash(pin,salt){const material=await crypto.subtle.importKey('raw',new TextEncoder().encode(pin),'PBKDF2',false,['deriveBits']);return toHex(await crypto.subtle.deriveBits({name:'PBKDF2',salt:new TextEncoder().encode(salt),iterations:120000,hash:'SHA-256'},material,256));}
async function checkPin(pin){const d=await chrome.storage.local.get(['pin','pinAttempts','pinBlockedUntil']);if(!d.pin)throw new Error('Importez d’abord les premières règles et choisissez un code parent.');if(d.pinBlockedUntil>Date.now())throw new Error('Trop d’essais. Attendez une minute.');if(typeof pin!=='string'||pin.length>64)throw new Error('Code parent invalide.');if(await pinHash(pin,d.pin.salt)!==d.pin.hash){const attempts=(d.pinAttempts??0)+1;await chrome.storage.local.set({pinAttempts:attempts>=5?0:attempts,pinBlockedUntil:attempts>=5?Date.now()+60000:0});throw new Error('Code parent incorrect.');}await chrome.storage.local.set({pinAttempts:0,pinBlockedUntil:0});}
async function command(message){
  if(message.action==='status'){
    await safeTick();const d=await chrome.storage.local.get(['policy','ledger','deviceLabel','lastError']);if(!d.policy)return {configured:false,error:d.lastError};const t=parts(Date.now(),d.policy.child.timezone),day=d.ledger?.days[t.date],limit=d.policy.child.dailyMinutes[t.day]+(d.policy.child.bonus?.date===t.date?d.policy.child.bonus.minutes:0);
    return {configured:true,name:d.policy.child.name,version:d.policy.version,deviceLabel:d.deviceLabel,usedMinutes:(day?.seconds??0)/60,limit,reason:globalReason(d.policy,d.ledger??empty(),Date.now()),history:d.policy.child.history,error:d.lastError};
  }
  if(message.action==='import'){
    const policy=validatePolicy(message.policy);const data=await chrome.storage.local.get(['pin','policy','ledger']);
    if(data.pin)await checkPin(message.pin);else {
      if(typeof message.pin!=='string'||!/^\d{6,12}$/.test(message.pin))throw new Error('Choisissez un code de 6 à 12 chiffres.');
    }
    if(data.policy&&data.policy.child.id!==policy.child.id)throw new Error('Cette extension est associée à un autre enfant. Utilisez un autre profil de navigateur ou réinstallez-la pour changer d’enfant.');
    if(data.policy&&policy.version<data.policy.version)throw new Error('Ce fichier de règles est plus ancien que celui déjà installé.');
    const ledger=data.ledger??empty();if(!policy.child.history)ledger.events=[];
    // Install filtering before committing the policy; a failed DNR update never reports success.
    await applyRules(policy,ledger,Date.now());
    const update={policy,ledger,cursor:null,deviceLabel:String(message.deviceLabel||'Ordinateur enfant').slice(0,80)};
    if(!data.pin){const salt=toHex(crypto.getRandomValues(new Uint8Array(16)));update.pin={salt,hash:await pinHash(message.pin,salt)};}
    await chrome.storage.local.set(update);await tick();return {ok:true,name:policy.child.name,version:policy.version};
  }
  if(message.action==='export'){
    await checkPin(message.pin);await tick();const d=await chrome.storage.local.get(['policy','deviceId','deviceLabel','ledger']);if(!d.policy)throw new Error('Aucun profil configuré.');
    return {format:'boussole-report-v1',id:crypto.randomUUID(),childId:d.policy.child.id,deviceId:d.deviceId,deviceLabel:d.deviceLabel,policyVersion:d.policy.version,generatedAt:new Date().toISOString(),days:Object.values(d.ledger.days),events:d.ledger.events};
  }
  if(message.action==='clearEvents'){await checkPin(message.pin);const d=await chrome.storage.local.get('ledger');await chrome.storage.local.set({ledger:{...(d.ledger??empty()),events:[]}});return {ok:true};}
  throw new Error('Commande inconnue.');
}
chrome.runtime.onMessage.addListener((message,sender,respond)=>{
  if(sender.id!==chrome.runtime.id||!sender.url?.startsWith(chrome.runtime.getURL('')))return false;
  void serial(()=>command(message)).then(result=>respond({ok:true,result})).catch(error=>respond({ok:false,error:error.message}));return true;
});

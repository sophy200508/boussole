'use client';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ArrowDownToLine, ArrowUpFromLine, ArrowUpRight, Bell, Check, ChevronRight, CircleHelp, Clock3, Compass, FileChartColumn, Globe2, LayoutDashboard, LoaderCircle, LockKeyhole, Monitor, Plus, Settings2, Shield, Smartphone, Users, X } from 'lucide-react';
import { Sidebar, SidebarContent, SidebarFooter, SidebarHeader, SidebarInset, SidebarMenu, SidebarMenuButton, SidebarMenuItem, SidebarProvider, SidebarTrigger, useSidebar } from '@/components/ui/sidebar';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogFooter, AlertDialogHeader, AlertDialogTitle } from '@/components/ui/alert-dialog';
import { Input } from '@/components/ui/input';
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select';
import { Skeleton } from '@/components/ui/skeleton';
import { Toaster } from '@/components/ui/sonner';
import { toast } from 'sonner';
import { categories, childSchema, dateKey, dayIndex, duration, latestReports, newChild, policyExport, reportSchema, type Child, type Report, type SavedChild } from '@/lib/model';
import { Overview, RulesPage, TimePage, ReportsPage, DevicesPage, SettingsPage } from './panels';

import { AutomaticAndroidPage } from './automatic-android';

type View='overview'|'time'|'rules'|'reports'|'devices'|'mobile'|'settings';
const navigation=[{id:'overview',label:"Vue d’ensemble",icon:LayoutDashboard},{id:'time',label:'Temps & routines',icon:Clock3},{id:'rules',label:'Sites & applications',icon:Globe2},{id:'reports',label:'Activité & rapports',icon:FileChartColumn},{id:'devices',label:'Installer la protection',icon:Monitor},{id:'mobile',label:'Android & iPhone',icon:Smartphone},{id:'settings',label:'Réglages',icon:Settings2}] as const;
type ApiResult={children?:SavedChild[];reports?:Report[];child?:SavedChild;error?:string;duplicate?:boolean};
async function request(body?:unknown):Promise<ApiResult> {
  const res=await fetch('/api/family',body?{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}:{cache:'no-store'});
  if(res.status===401)throw new Error('Votre session a expiré. Rechargez la page pour vous reconnecter.');
  let data:ApiResult;try{data=await res.json() as ApiResult;}catch{throw new Error('Le serveur est indisponible. Réessayez.');}
  if(!res.ok)throw new Error(data.error||'Une erreur est survenue.');return data;
}
export function download(data:unknown,name:string,type='application/json') {
  const url=URL.createObjectURL(new Blob([typeof data==='string'?data:JSON.stringify(data,null,2)],{type}));
  const a=document.createElement('a');a.href=url;a.download=name;a.click();setTimeout(()=>URL.revokeObjectURL(url),1500);
}
function SideNav({view,go}:{view:View;go:(v:View)=>void}) {
  const {setOpenMobile}=useSidebar();
  return <Sidebar className="brand-sidebar"><SidebarHeader className="brand-header"><a href="#overview" className="brand" aria-label="Boussole, accueil"><span className="brand-icon"><Compass size={25}/></span><span>boussole<span className="brand-period">.</span></span></a><p>VOTRE ESPACE PARENT</p></SidebarHeader><SidebarContent><div className="nav-label">MA FAMILLE</div><SidebarMenu>{navigation.map(n=><SidebarMenuItem key={n.id}><SidebarMenuButton isActive={view===n.id} onClick={()=>{go(n.id);setOpenMobile(false);}} className="nav-item"><n.icon/><span>{n.label}</span>{n.id==='mobile'&&<span className="nav-soon">Essai</span>}</SidebarMenuButton></SidebarMenuItem>)}</SidebarMenu><div className="sidebar-note"><Shield size={24}/><strong>Un cadre qui grandit avec eux.</strong><p>Les Samsung se gèrent dans Android & iPhone. L’extension protège la navigation sur ordinateur.</p><button onClick={()=>{go('devices');setOpenMobile(false);}}>Comment l’installer <ArrowUpRight size={15}/></button></div></SidebarContent><SidebarFooter className="sidebar-footer"><span className="parent-avatar">P</span><div><strong>Espace privé</strong><span>Compte parent</span></div><LockKeyhole size={16}/></SidebarFooter></Sidebar>;
}
function exampleData() {
  const children=[{...newChild('Léa',12,'teal'),revision:1,updatedAt:new Date().toISOString()},{...newChild('Noé',8,'orange'),revision:1,updatedAt:new Date().toISOString()}];
  const reports:Report[]=children.map((c,index)=>({format:'boussole-report-v1',id:crypto.randomUUID(),childId:c.id,deviceId:crypto.randomUUID(),deviceLabel:index?'Ordinateur de Noé':'Ordinateur de Léa',policyVersion:1,generatedAt:new Date().toISOString(),days:Array.from({length:7},(_,i)=>{const d=new Date();d.setDate(d.getDate()-(6-i));const m=(index?[35,48,22,53,30,41,24]:[48,55,39,62,44,52,42])[i];return {date:dateKey(d),seconds:m*60,byDomain:{'youtube.com':m*36,'roblox.com':m*24}};}),events:[{id:crypto.randomUUID(),at:new Date().toISOString(),domain:'youtube.com',title:'Le système solaire expliqué',kind:'youtube',detail:'Exemple fictif · titre d’une page YouTube'},{id:crypto.randomUUID(),at:new Date(Date.now()-3600000).toISOString(),domain:'roblox.com',title:'Roblox',kind:'visit',detail:'Exemple fictif'}]}));
  return {children,reports};
}
export default function FamilyApp({signInHref}:{signInHref:string}) {
  const [view,setView]=useState<View>('mobile'),[children,setChildren]=useState<SavedChild[]>([]),[reports,setReports]=useState<Report[]>([]);
  const [selected,setSelected]=useState(''),[draft,setDraft]=useState<SavedChild|null>(null),[loading,setLoading]=useState(true),[error,setError]=useState(''),[saving,setSaving]=useState(false),[demo,setDemo]=useState(false);
  const [profileOpen,setProfileOpen]=useState(false),[name,setName]=useState(''),[age,setAge]=useState('10'),[color,setColor]=useState<Child['color']>('teal'),[creating,setCreating]=useState(false),[deletion,setDeletion]=useState<'profile'|'reports'|null>(null);
  const fileInput=useRef<HTMLInputElement>(null),saveLock=useRef(false);
  const current=children.find(c=>c.id===selected),dirty=!!draft&&JSON.stringify(draft)!==JSON.stringify(current);
  const go=useCallback((v:View)=>{setView(v);window.location.hash=v;},[]);
  const load=useCallback(async()=>{setLoading(true);setError('');try{const result=await request();setChildren(result.children??[]);setReports(result.reports??[]);setSelected(s=>result.children?.some(c=>c.id===s)?s:result.children?.[0]?.id??'');}catch(e){setError((e as Error).message);}finally{setLoading(false);}},[]);
  useEffect(()=>{void load();const change=()=>{const h=window.location.hash.slice(1);if(navigation.some(n=>n.id===h))setView(h as View);};change();window.addEventListener('hashchange',change);return ()=>window.removeEventListener('hashchange',change);},[load]);
  useEffect(()=>{setDraft(current?structuredClone(current):null);},[current]);
  const edit=(patch:Partial<Child>)=>setDraft(c=>c?{...c,...patch}:c);
  function select(id:string) {if(dirty){toast.error('Enregistrez vos modifications avant de changer de profil.');return;}setSelected(id);}
  async function save() {
    if(!draft||saveLock.current)return;
    const valid=childSchema.safeParse(draft);if(!valid.success){toast.error(valid.error.issues[0].message);return;}
    saveLock.current=true;setSaving(true);
    try {const saved=demo?{...draft,revision:draft.revision+1,updatedAt:new Date().toISOString()}:(await request({action:'save',child:valid.data,expectedRevision:draft.revision})).child!;setChildren(cs=>cs.map(c=>c.id===saved.id?saved:c));toast.success(demo?'Exemple modifié, sans effet sur un appareil.':'Règles enregistrées. Importez le nouveau fichier dans l’extension.');}
    catch(e){toast.error((e as Error).message);}finally{saveLock.current=false;setSaving(false);}
  }
  async function createProfile(event:React.FormEvent) {
    event.preventDefault();if(creating)return;setCreating(true);
    try {const child=newChild(name.trim(),Number(age),color);const valid=childSchema.parse(child);const c=demo?{...valid,revision:1,updatedAt:new Date().toISOString()}:(await request({action:'save',child:valid,expectedRevision:0})).child!;setChildren(cs=>[...cs,c]);setSelected(c.id);setProfileOpen(false);setName('');toast.success('Profil créé. Vous pouvez personnaliser ses règles.');}
    catch(e){toast.error((e as Error).message);}finally{setCreating(false);}
  }
  async function remove() {
    if(!current)return;setSaving(true);
    try {if(!demo)await request(deletion==='profile'?{action:'delete',id:current.id,expectedRevision:current.revision}:{action:'deleteReports',childId:current.id});setReports(rs=>rs.filter(r=>r.childId!==current.id));if(deletion==='profile'){setChildren(cs=>cs.filter(c=>c.id!==current.id));setSelected(children.find(c=>c.id!==current.id)?.id??'');}toast.success(deletion==='profile'?'Profil supprimé. Retirez aussi Boussole ou l’extension de ses appareils.':'Rapports supprimés de cet espace.');setDeletion(null);}
    catch(e){toast.error((e as Error).message);}finally{setSaving(false);}
  }
  function exportRules() {
    if(demo){toast.info('Quittez le mode exemple pour préparer une protection réelle.');return;}
    if(!current){setProfileOpen(true);return;}
    if(dirty){toast.error('Enregistrez les modifications avant de télécharger les règles.');return;}
    download(policyExport(current),'boussole-regles-'+current.id.slice(0,8)+'.json');toast.success('Fichier prêt. Importez-le dans l’extension de l’ordinateur enfant.');
  }
  async function importReport(event:React.ChangeEvent<HTMLInputElement>) {
    const f=event.target.files?.[0];if(!f)return;
    try {if(demo)throw new Error('Quittez le mode exemple pour importer un rapport.');if(f.size>1400000)throw new Error('Le fichier est trop volumineux (maximum 1,4 Mo).');const report=reportSchema.parse(JSON.parse(await f.text()));const res=await request({action:'import',report});await load();toast.success(res.duplicate?'Ce rapport est déjà présent ou plus ancien.':'Rapport importé.');}
    catch(e){toast.error((e as Error).message);}finally{event.target.value='';}
  }
  function toggleDemo() {if(dirty){toast.error('Enregistrez les modifications avant de changer de mode.');return;}if(demo){setDemo(false);setChildren([]);setReports([]);setSelected('');setDraft(null);void load();}else{const e=exampleData();setChildren(e.children);setReports(e.reports);setSelected(e.children[0].id);setDemo(true);setError('');}go('overview');}
  useEffect(()=>{
    type ToolContext={registerTool:(tool:{name:string;description:string;inputSchema:object;annotations:object;execute:(i:unknown)=>unknown},opts:{signal:AbortSignal})=>void|Promise<void>};
    const context=(document as Document&{modelContext?:ToolContext}).modelContext;if(!context?.registerTool)return;const life=new AbortController();
    for(const tool of [
      {name:'list_family_profiles',description:'Lister les profils visibles et le mode exemple. Ne contrôle aucun appareil.',inputSchema:{type:'object',properties:{},additionalProperties:false},annotations:{readOnlyHint:true,untrustedContentHint:true},execute:()=>({demo,profiles:children.map(c=>({id:c.id,name:c.name,revision:c.revision})),capability:'manual_browser_extension'})},
      {name:'open_parental_section',description:'Ouvrir une rubrique de l’espace parent sans modifier les règles.',inputSchema:{type:'object',properties:{section:{type:'string',enum:navigation.map(n=>n.id)}},required:['section'],additionalProperties:false},annotations:{readOnlyHint:false,untrustedContentHint:false},execute:(input:unknown)=>{const v=(input as {section?:View})?.section;if(!v||!navigation.some(n=>n.id===v))throw new Error('Rubrique inconnue');go(v);return {section:v};}},
    ])try{void Promise.resolve(context.registerTool(tool,{signal:life.signal})).catch(()=>{});}catch{}
    return ()=>life.abort();
  },[children,demo,go]);
  const child=draft??current,childReports=latestReports(reports,selected);
  return <SidebarProvider style={{'--sidebar-width':'16.5rem'} as React.CSSProperties}><SideNav view={view} go={go}/><SidebarInset><header className="topbar"><div className="topbar-left"><SidebarTrigger aria-label="Ouvrir le menu"/><span className="breadcrumb">Ma famille <ChevronRight size={14}/> {navigation.find(n=>n.id===view)?.label}</span></div><div className="topbar-actions"><span className="private-tag"><LockKeyhole size={13}/> Accès privé</span><button className="icon-button" onClick={()=>go('mobile')} aria-label="Fonctionnalités et aide"><CircleHelp size={20}/></button><span className="parent-avatar small">P</span></div></header>
    {demo&&<div className="demo-bar"><span><strong>Mode exemple</strong> · Données fictives. Aucun appareil contrôlé.</span><button onClick={toggleDemo}>Revenir à ma famille <X size={15}/></button></div>}
    <main className="workspace"><div className="page-heading"><div><div className="eyebrow">BOUSSOLE / FAMILLE</div><h1>{view==='overview'?'Un peu d’équilibre, chaque jour.':navigation.find(n=>n.id===view)?.label}</h1><p>{view==='overview'?'Les règles de chacun, au même endroit.':view==='time'?'Un rythme adapté à chaque journée.':view==='rules'?'Choisissez ce qui est accessible dans le navigateur.':view==='reports'?'Consultez les rapports provenant de l’extension.':view==='devices'?'La protection commence sur l’ordinateur de votre enfant.':view==='mobile'?'Les appareils Android reliés à votre compte parent.':'Personnalisez le profil et la collecte de son activité.'}</p></div><div className="heading-actions">{view==='overview'&&<Button variant="outline" onClick={toggleDemo} disabled={loading}>{demo?'Ma famille':'Voir un exemple'}<ArrowUpRight size={16}/></Button>}{view==='reports'&&<Button onClick={()=>fileInput.current?.click()} disabled={demo||!children.length||dirty}><ArrowUpFromLine size={16}/>Importer un rapport</Button>}</div></div>
    {error&&<div className="error-banner" role="alert"><strong>{error}</strong><Button variant="outline" onClick={()=>void load()}>Réessayer</Button><a href={signInHref} target="_top">Se reconnecter</a></div>}
    {loading?<div className="loading-grid" aria-label="Chargement de la famille">{[1,2,3].map(n=><Skeleton key={n} className="h-36 rounded-2xl"/>)}</div>:<>
    {!!children.length&&<div className="family-strip" aria-label="Choisir un enfant">{children.map(c=><button key={c.id} className={'child-pill '+(selected===c.id?'selected':'')} onClick={()=>select(c.id)} aria-pressed={selected===c.id}><span className={'avatar '+c.color}>{c.name.slice(0,1).toUpperCase()}</span><span><strong>{c.name}</strong><small>{c.age} ans</small></span>{selected===c.id&&<Check size={16}/>}</button>)}<button className="add-child" onClick={()=>setProfileOpen(true)} disabled={dirty}><Plus size={19}/><span>Ajouter un enfant</span></button></div>}
    {!children.length&&!error&&view!=='mobile'&&view!=='devices'?<div className="first-family"><div className="welcome-panel"><span className="round-icon"><Users size={32}/></span><span className="eyebrow">BIENVENUE CHEZ VOUS</span><h2>À chacun ses repères.</h2><p>Créez un profil pour préparer les limites, les horaires et les sites autorisés de votre enfant.</p><Button onClick={()=>setProfileOpen(true)}><Plus size={18}/> Ajouter mon premier enfant</Button><button className="text-link" onClick={toggleDemo}>Explorer un exemple de famille <ArrowUpRight size={16}/></button></div><div className="start-steps"><span className="eyebrow">VOTRE PREMIÈRE CONFIGURATION</span>{[{n:'01',title:'Un profil par enfant',text:'Un prénom, un âge et ses propres règles.',icon:Users},{n:'02',title:'Les bons horaires',text:'Des limites quotidiennes et des routines.',icon:Clock3},{n:'03',title:'Une protection installée',text:'L’extension Chrome/Edge applique vos règles.',icon:Shield}].map(s=><div className="start-step" key={s.n}><span>{s.n}</span><div><strong>{s.title}</strong><p>{s.text}</p></div><s.icon size={21}/></div>)}<div className="scope-note"><Monitor size={20}/><p><strong>Cette version protège la navigation sur ordinateur.</strong> Les rapports Android se consultent dans « Android & iPhone ». Les blocages Android se règlent dans cette rubrique ; le GPS reste indisponible.</p></div></div></div>:<>
      {child&&view!=='mobile'&&view!=='devices'&&<div className="sync-notice"><Monitor size={17}/><p>Règles ordinateur {dirty?'en cours de modification':'enregistrées'} · Application manuelle dans l’extension. <strong>Les Samsung se règlent dans Android & iPhone.</strong></p><button onClick={()=>go('devices')}>Installer <ChevronRight size={14}/></button></div>}
      {view==='overview'&&child&&<Overview child={child} reports={childReports} go={go} edit={edit} demo={demo}/>}
      {view==='time'&&child&&<TimePage child={child} edit={edit}/>}
      {view==='rules'&&child&&<RulesPage child={child} edit={edit}/>}
      {view==='reports'&&child&&<ReportsPage child={child} reports={childReports} onImport={()=>fileInput.current?.click()} demo={demo}/>}
      {view==='settings'&&child&&<SettingsPage child={child} edit={edit} onDelete={()=>setDeletion('profile')} onDeleteReports={()=>setDeletion('reports')}/>}
      {view==='devices'&&<DevicesPage child={child} reports={childReports} exportRules={exportRules} onCreate={()=>setProfileOpen(true)} demo={demo}/>}
      {view==='mobile'&&<AutomaticAndroidPage child={current} demo={demo} onCreate={()=>setProfileOpen(true)} onDeleteProfile={()=>setDeletion('profile')}/>}
    </>}
    <footer className="page-footer"><span><Compass size={14}/> Boussole · Version 0.4</span><button onClick={()=>go('mobile')}>Voir les fonctions disponibles <ArrowUpRight size={13}/></button></footer>
    </>}
    </main>
    {dirty&&<div className="savebar"><div><span className="change-dot"/><span><strong>Modifications non enregistrées</strong><small>Après enregistrement, transférez les nouvelles règles à l’extension.</small></span></div><div><Button variant="ghost" disabled={saving} onClick={()=>setDraft(current?structuredClone(current):null)}>Annuler</Button><Button disabled={saving} onClick={()=>void save()}>{saving?<LoaderCircle className="spin" size={16}/>:<Check size={16}/>}Enregistrer</Button></div></div>}
    <input type="file" ref={fileInput} accept=".json,application/json" className="sr-only" aria-label="Importer un rapport Boussole" onChange={importReport}/>
    <Dialog open={profileOpen} onOpenChange={setProfileOpen}><DialogContent className="app-dialog"><DialogHeader><DialogTitle>Un nouveau profil</DialogTitle><DialogDescription>Les horaires proposés seront modifiables à tout moment.</DialogDescription></DialogHeader><form onSubmit={createProfile} className="form-stack"><label>Prénom<Input value={name} onChange={e=>setName(e.target.value)} maxLength={40} placeholder="Prénom de votre enfant" required autoComplete="off"/></label><label>Âge<Select value={age} onValueChange={setAge}><SelectTrigger className="w-full"><SelectValue/></SelectTrigger><SelectContent>{Array.from({length:15},(_,i)=>i+3).map(a=><SelectItem key={a} value={String(a)}>{a} ans</SelectItem>)}</SelectContent></Select></label><fieldset><legend>Couleur du profil</legend><div className="color-choices">{(['teal','blue','orange','pink'] as const).map((c,i)=><button type="button" key={c} className={'color-choice '+c} onClick={()=>setColor(c)} aria-label={['Vert','Bleu','Orange','Rose'][i]} aria-pressed={color===c}>{color===c&&<Check size={18}/>}</button>)}</div></fieldset><div className="muted-callout">60 min de navigation en semaine, 120 min le week-end et une pause de 20 h 30 à 7 h 30. Ces valeurs sont des réglages de départ.</div><Button type="submit" disabled={creating||!name.trim()}>{creating?<LoaderCircle size={16} className="spin"/>:<Plus size={16}/>}Créer le profil</Button></form></DialogContent></Dialog>
    <AlertDialog open={!!deletion} onOpenChange={open=>!open&&setDeletion(null)}><AlertDialogContent><AlertDialogHeader><AlertDialogTitle>{deletion==='profile'?'Supprimer ce profil ?':'Effacer les rapports importés ?'}</AlertDialogTitle><AlertDialogDescription>{deletion==='profile'?'Le profil, ses règles et ses rapports seront supprimés de cet espace, ainsi que ses Samsung associés et l’activité reçue d’eux. Les règles déjà reçues restent actives sur les Samsung et dans l’extension de l’ordinateur : retirez-les sur place.':'Les rapports seront effacés de cet espace. Vous pouvez aussi les effacer dans les réglages de l’extension.'}</AlertDialogDescription></AlertDialogHeader><AlertDialogFooter><AlertDialogCancel disabled={saving}>Annuler</AlertDialogCancel><AlertDialogAction disabled={saving} onClick={e=>{e.preventDefault();void remove();}} className="danger-button">Supprimer</AlertDialogAction></AlertDialogFooter></AlertDialogContent></AlertDialog>
    <Toaster position="bottom-right" richColors/>
  </SidebarInset></SidebarProvider>;
}

import { fileWorkspaceChannel } from './native_file_workspace.js';
import { DEFAULT_REMOTE_ROOT, getParentRemotePath, formatBytes } from './file_browser_client.js';
import { t, applyDocumentI18n } from './i18n.js';
import { inferApkFormat } from './protocol.js';

const $ = id => document.getElementById(id);
const params = new URLSearchParams(location.search);
const fingerprint = params.get('device') || '';
const token = params.get('channel') || '';
let path = DEFAULT_REMOTE_ROOT, entries = [], online = false, busy = false;
let nextId = 1, retryId = null;
const pending = new Map();
const channel = /^[a-f0-9]{64}$/.test(fingerprint) && /^[a-f0-9]{32}$/.test(token) &&
  typeof BroadcastChannel !== 'undefined' ? new BroadcastChannel(fileWorkspaceChannel(token)) : null;
applyDocumentI18n();
$('search').placeholder = t('fm.searchPlaceholder');
function status(message, tone = '') {
  $('status').textContent = String(message || '');
  $('status').dataset.tone = tone;
}
function controls() {
  for (const id of ['up','refresh','mkdir','upload','apk']) $(id).disabled = !online || busy;
  $('deviceState').textContent = online ? t('companion.deviceOnline') : t('fm.notConnectedBanner');
  $('entries').inert = !online || busy;
}
function request(op, args = {}, timeout = 30000) {
  if (!channel) return Promise.reject(new Error('Original device window is unavailable'));
  const id = nextId++;
  return new Promise((resolve,reject) => {
    const timer = setTimeout(() => { pending.delete(id); reject(new Error('File window connection timed out')); },timeout);
    pending.set(id,{resolve,reject,timer});
    try { channel.postMessage({id,op,args}); }
    catch (error) { clearTimeout(timer); pending.delete(id); reject(error); }
  });
}
if (channel) channel.onmessage = ({data}) => {
  if (data?.status) { status(data.status.message,data.status.tone); return; }
  const waiter = pending.get(data?.id);
  if (!waiter) return;
  pending.delete(data.id); clearTimeout(waiter.timer);
  if (data.error) waiter.reject(new Error(data.error)); else waiter.resolve(data.result);
};
function button(label, fn) {
  const el = document.createElement('button');
  el.type = 'button'; el.className = 'mini-btn'; el.textContent = label; el.onclick = fn;
  return el;
}
function renderEntries() {
  $('path').textContent = path;
  const filter = $('search').value.toLowerCase();
  const sorted = entries.filter(entry=>String(entry.name).toLowerCase().includes(filter))
    .sort((a,b)=>Number(!!b.isDir)-Number(!!a.isDir)||String(a.name).localeCompare(String(b.name)));
  $('entries').replaceChildren(...sorted.map(entry => {
    const row = document.createElement('div'); row.className = 'native-file-row';
    const name = button((entry.isDir?'▸ ':'')+entry.name,()=>void operate(
      entry.isDir?'list':'open',{path:entry.path},entry.isDir));
    name.classList.add('native-file-name');
    const size = document.createElement('span'); size.className='native-file-size';
    size.textContent=entry.isDir?'':formatBytes(Number(entry.size)||0);
    const actions=document.createElement('div'); actions.className='native-file-actions';
    if (!entry.isDir) {
      actions.append(button(t('fm.nativeDownload'),()=>void operate('download',{path:entry.path})));
      if (inferApkFormat(entry.path)) actions.append(button(t('fm.tabApk'),()=>{
        if (confirm(t('fm.nativeInstallConfirm'))) void operate('install',{path:entry.path});
      }));
    }
    actions.append(button(t('fm.nativeRename'),()=>{
      const value=prompt(t('fm.renamePrompt'),entry.name);
      if(value && value!==entry.name) void operate('rename',{path:entry.path,name:value},true);
    }),button(t('fm.nativeDelete'),()=>{
      if(confirm(t('fm.deleteConfirmOne',{name:entry.name}))) void operate('delete',{path:entry.path},true);
    }));
    row.append(name,size,actions);return row;
  }));
}
async function load(destination) {
  const response=await request('list',{path:destination},60000);
  path=response.path || destination;
  entries=Array.isArray(response.entries)?response.entries:[];
  renderEntries();
}
async function operate(op,args={},refresh=false) {
  if(!online || busy) return;
  busy=true;controls();status(t('fm.nativeWorking'));
  try {
    if(op==='list') await load(args.path);
    else {
      await request(op,args,24*60*60*1000);
      if(refresh) await load(path);
    }
    if(op==='list'||refresh||!$('status').textContent) status(t('fm.nativeDone'));
  } catch(error) {status(error?.message||t('common.unknownError'),'error');}
  finally {busy=false;controls();void refreshTasks();}
}
async function refreshTasks() {
  if(!$('tasksPanel').open || !channel) return;
  try {
    const tasks=await request('tasks',{},5000);
    $('tasks').replaceChildren(...tasks.map(task=>{
      const row=document.createElement('div');row.className='native-file-task';
      const title=document.createElement('strong');title.textContent=(task.direction==='upload'?'↑ ':'↓ ')+task.name;
      const detail=document.createElement('small');
      detail.textContent=t('fm.task.'+task.state)+' · '+formatBytes(task.bytes)+' / '+formatBytes(task.total);
      const progress=document.createElement('progress');progress.max=Math.max(1,task.total);progress.value=task.state==='completed'?progress.max:task.bytes;
      row.append(title,detail,progress);
      if(['interrupted','failed'].includes(task.state)) {
        const retry=button(t('fm.taskRetry'),()=>{
          if(!online || busy)return;
          if(task.direction==='upload'){retryId=task.id;$('retryFile').click();}
          else void operate('retry',{id:task.id});
        });
        retry.disabled=!online||busy;row.append(retry);
      }
      return row;
    }));
  } catch {}
}
let pingRunning=false;
async function ping() {
  if(pingRunning)return;pingRunning=true;
  try {
    const state=await request('ping',{},5000);
    const before=online; online=state.online;
    if(state.name)$('deviceName').textContent=state.name;
    if(online&&!before&&!busy) void operate('list',{path});
    if(!online){entries=[];renderEntries();}
    controls();void refreshTasks();
  } catch {
    online=false;controls();status(t('fm.notConnectedBanner'),'error');
    // The original main window may have exited or reloaded. Do not
    // leave a child UI busy for a whole day waiting for a dead broker.
    for(const [id,waiter] of pending) {
      clearTimeout(waiter.timer);pending.delete(id);
      waiter.reject(new Error('File window connection lost; verify the original task before retrying'));
    }
  }
  finally {pingRunning=false;}
}
$('up').onclick=()=>void operate('list',{path:getParentRemotePath(path)});
$('refresh').onclick=()=>void operate('list',{path});
$('mkdir').onclick=()=>{const name=prompt(t('fm.mkdirPrompt'),'');if(name)void operate('mkdir',{path,name},true);};
$('upload').onclick=()=>$('uploadFile').click();
$('apk').onclick=()=>$('apkFile').click();
$('uploadFile').onchange=event=>{const file=event.target.files?.[0];event.target.value='';if(file)void operate('upload',{path,file},true);};
$('apkFile').onchange=event=>{const file=event.target.files?.[0];event.target.value='';if(file&&confirm(t('fm.nativeInstallConfirm')))void operate('apk',{file});};
$('retryFile').onchange=event=>{const file=event.target.files?.[0],id=retryId;retryId=null;event.target.value='';if(file&&id)void operate('retry',{id,file},true);};
$('search').oninput=renderEntries;
$('tasksPanel').ontoggle=()=>void refreshTasks();
controls();void ping();
const timer=setInterval(()=>void ping(),2500);
window.addEventListener('pagehide',()=>{
  clearInterval(timer);if(channel){channel.postMessage({op:'close'});channel.close();}
});

import test from 'node:test';
import assert from 'node:assert/strict';
import {chooseDeviceRows, chooseFileRoute, deviceChoiceKey, configureDeviceFiles, showDeviceFileAccess, openSelectedDeviceFiles, verifiedLobbyFileRoutes, trustedFileIdentity} from '../js/device_lobby.js';
import {attachDeviceWorkspace} from '../js/workspace_ui.js';
import {readFileSync} from 'node:fs';

const fp = 'a'.repeat(64), other = 'b'.repeat(64);
const row = (id, route, fingerprint) => ({dataset:{workspaceRoute:route,workspaceFingerprint:fingerprint},closest:()=>({id})});

test('rejects peer claims, short IDs, changed handshakes and file clients belonging to a previous or other device', () => {
  const saved=row('recentDevicesList','test:12',fp);
  const picked={fingerprint:fp,route:'test:12',listId:'recentDevicesList'};
  assert.equal(trustedFileIdentity(saved,picked),'');
  saved.dataset.workspaceTrusted='true';
  assert.equal(trustedFileIdentity(saved,{...picked,route:'changed:13'}),'');
  assert.equal(trustedFileIdentity(saved,{...picked,listId:'desktopMdnsList'}),'');
  assert.equal(trustedFileIdentity(saved,picked),fp);
  const client={}, stale={};
  const current={client,fingerprint:fp,isOnline:()=>true};
  const valid={fileClient:client,authenticated:true,lobbyVerifiedFingerprint:fp};
  for(const entry of [{...valid,lobbyVerifiedFingerprint:''},{...valid,authenticated:false},
    {...valid,lobbyVerifiedFingerprint:fp.slice(0,12)},{...valid,lobbyVerifiedFingerprint:other},
    {...valid,fileClient:stale}]) assert.deepEqual(verifiedLobbyFileRoutes([entry],[current]),[]);
  assert.deepEqual(verifiedLobbyFileRoutes([valid],[{...current,client:stale},current]),[current]);
});

test('picker merges verified routes but never merges unverified addresses or different devices', () => {
  const saved=row('recentDevicesList','one:19878',fp), live=row('desktopMdnsList','two:19878',fp);
  const b=row('desktopMdnsList','two:19878',other);
  const u=row('recentDevicesList','two:19878',''), v=row('desktopMdnsList','two:19878','');
  const choices=chooseDeviceRows([saved,b,u,live,v],live);
  assert.equal(choices.size,4);
  assert.equal(choices.get(deviceChoiceKey(saved)),live);
  assert.notEqual(deviceChoiceKey(u),deviceChoiceKey(v));
});

test('browse files matches an authenticated online fingerprint, never an ambient selection', () => {
  let up=true;
  const b={fingerprint:other,isOnline:()=>true}, a={fingerprint:fp,isOnline:()=>up};
  const routes=[b,a];
  assert.equal(chooseFileRoute(fp,routes),a);
  assert.equal(chooseFileRoute(fp.slice(0,16),routes),null);
  let opened=null;
  configureDeviceFiles(()=>routes,r=>{opened=r;});
  showDeviceFileAccess(fp);openSelectedDeviceFiles();assert.equal(opened,a);
  up=false;opened=null;openSelectedDeviceFiles();assert.equal(opened,null);
  assert.equal(chooseFileRoute('',routes),null);
  showDeviceFileAccess(undefined);configureDeviceFiles(undefined,undefined);
});

test('home exposes a device choice, not cast or launch; unverified route stays unverified', () => {
  const original=globalThis.document;
  const element=()=>({dataset:{},children:[],attrs:{},append(...nodes){this.children.push(...nodes);},
    setAttribute(k,v){this.attrs[k]=v;},addEventListener(){}});
  globalThis.document={createElement:element};
  try {
    const item=element(), launch=element(), cast=element();
    attachDeviceWorkspace(item,'Phone','test:19878',{apps:launch,cast},'Details','test:19878','recentDevicesList','abc');
    assert.equal(item.dataset.workspaceFingerprint,'');
    assert.equal(launch.hidden,true);assert.equal(cast.hidden,true);
    assert.equal(launch.dataset.workspaceAction,'apps');assert.equal(cast.dataset.workspaceAction,'cast');
    assert.equal(item.children.length,1);
    assert.equal(item.children[0].dataset.workspaceAction,'details');
    assert.match(item.children[0].attrs['aria-label'],/Phone/);
  } finally {if(original)globalThis.document=original;else delete globalThis.document;}
});

test('markup keeps the cast action, device tools and separately targeted background hub distinct and permits browser zoom', () => {
  const html=readFileSync(new URL('../index.html',import.meta.url),'utf8');
  const section=html.slice(html.indexOf('id="workspaceDevicePage"'),html.indexOf('id="paneActivate"'));
  assert.ok(section.indexOf('id="workspaceDeviceActions"')<section.indexOf('id="workspaceAppAction"'));
  assert.match(section,/id="workspaceFilesAction"[^>]+disabled/);
  assert.doesNotMatch(section,/id="companionDeviceSelect"|id="companionNotifList"/);
  assert.doesNotMatch(html,/user-scalable=no|maximum-scale=1/);
  assert.match(html,/id="workspaceDeviceTitle" tabindex="-1"/);
});

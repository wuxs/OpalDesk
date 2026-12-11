import test from 'node:test';
import assert from 'node:assert/strict';
import { dispatchFileWorkspaceRequest, NativeFileWorkspaceHub } from '../js/native_file_workspace.js';

const fp = 'a'.repeat(64);
const file = {path:'/sdcard/Download/a.txt', name:'a.txt', size:6, modifiedMs:7, isDir:false};
test('native window file requests use only their pinned route, including after an await', async () => {
  let online = true;
  const transfers = [];
  const route = {fingerprint:fp, isOnline:()=>online, client:{
    list:async()=>({entries:[file]}),
  }};
  const request = (op,args) => dispatchFileWorkspaceRequest({route,op,args,
    transfer:(...args)=>{transfers.push(args);return true;},tasks:()=>[]});
  assert.equal(await request('download',{path:file.path,fingerprint:'b'.repeat(64)}),true);
  assert.equal(transfers[0][1],route);
  await assert.rejects(request('download',{path:'/sdcard/../outside'}),/Invalid remote path/);
  await assert.rejects(request('download',{path:'/sdcard\\../outside'}),/Invalid remote path/);
  route.client.list=async()=>{online=false;return {entries:[file]};};
  await assert.rejects(request('download',{path:file.path}),/disconnected/);
  assert.equal(transfers.length,1);
});

test('native retry validates persisted remote file version and device ownership',async()=>{
  const route={fingerprint:fp,isOnline:()=>true,client:{list:async()=>({entries:[file]})}};
  const task={id:'task',fingerprint:fp,path:file.path,direction:'download',state:'interrupted',total:6,version:7};
  let downloads=0;
  const retry=()=>dispatchFileWorkspaceRequest({route,op:'retry',args:{id:'task'},
    tasks:()=>[task],transfer:()=>++downloads});
  assert.equal(await retry(),1);
  task.version=8;
  await assert.rejects(retry(),/changed/);
  task.version=7;task.fingerprint='b'.repeat(64);
  await assert.rejects(retry(),/unavailable/);
  assert.equal(downloads,1);
});

test('closed native window retains a running task and refuses a second operation',async()=>{
  let resolve;
  const done=new Promise(r=>{resolve=r;});
  const route={fingerprint:fp,isOnline:()=>true,client:{list:async()=>({entries:[file]})}};
  const messages=[];
  const hub=new NativeFileWorkspaceHub({app:{companion:{fileRoutes:()=>[route]}},
    tasks:()=>[],transfer:()=>done});
  const entry={busy:false,closed:false,channel:{postMessage:m=>messages.push(m),close(){this.closed=true;}}};
  hub.windows.set(fp,entry);
  const operation=hub.receive(fp,entry,{id:1,op:'download',args:{path:file.path}});
  await Promise.resolve();
  await hub.receive(fp,entry,{id:2,op:'delete',args:{path:file.path}});
  assert.match(messages[0].error,/already running/);
  await hub.receive(fp,entry,{op:'close'});
  assert.equal(hub.windows.get(fp),entry);
  resolve(true);
  await operation;
  assert.equal(hub.windows.has(fp),false);
  assert.equal(entry.channel.closed,true);
});

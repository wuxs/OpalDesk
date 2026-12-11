import { normalizeRemotePath, joinRemotePath, getParentRemotePath } from './file_browser_client.js';
import { hexBytes } from './stream_sha256.js';

const MAX_FILE = 4 * 1024 ** 3;
export const fileWorkspaceChannel = token => 'opalcast-file-window-v1:' + token;
const validPath = value => typeof value === 'string' && value.startsWith('/') &&
  value.length <= 4096 && !value.includes('\0') && !value.includes('\\') &&
  !value.split('/').some(part => part === '.' || part === '..');
const checkedPath = value => {
  if (!validPath(value)) throw new Error('Invalid remote path');
  return normalizeRemotePath(value);
};
const checkedName = value => {
  if (typeof value !== 'string' || !value.trim() || value.length > 255 ||
      /[\\/\x00-\x1f]/.test(value) || value === '.' || value === '..') throw new Error('Invalid file name');
  return value;
};
const checkedFile = file => {
  if (!(file instanceof Blob) || !Number.isSafeInteger(file.size) || file.size > MAX_FILE) throw new Error('Invalid file');
  checkedName(file.name);
  return file;
};

// One request captures one current route. No operation falls back to the
// selected/casting device. The child can never specify another fingerprint.
export async function dispatchFileWorkspaceRequest({route, op, args = {}, transfer, tasks}) {
  if (op === 'tasks') return tasks();
  if (op === 'ping') return {online: !!route?.isOnline(), name: route?.name || ''};
  if (!route?.isOnline()) throw new Error('Original device disconnected');
  const client = route.client;
  const path = () => checkedPath(args.path);
  const currentEntry = async (wanted = path()) => {
    const listing = await client.list(getParentRemotePath(wanted));
    if (!route.isOnline()) throw new Error('Original device disconnected');
    const entry = (listing.entries || []).find(item => item.path === wanted);
    if (!entry || entry.isDir) throw new Error('File unavailable');
    return entry;
  };
  switch (op) {
    case 'list': return client.list(path());
    case 'mkdir': return client.mkdir(joinRemotePath(path(), checkedName(args.name)));
    case 'rename': return client.rename(path(), joinRemotePath(getParentRemotePath(path()), checkedName(args.name)));
    case 'delete': return client.deletePath(path());
    case 'download': return transfer('downloadEntry', route, await currentEntry());
    case 'open': return transfer('openEntryDirectly', route, await currentEntry());
    case 'install': return transfer('installRemoteApk', route, (await currentEntry()).path);
    case 'upload': return transfer('uploadFiles', route, [checkedFile(args.file)], path());
    case 'apk': return transfer('uploadAndInstallApk', route, checkedFile(args.file));
    case 'retry': {
      const row = tasks().find(item => item.id === args.id && ['interrupted','failed'].includes(item.state));
      if (!row || row.fingerprint !== route.fingerprint.toLowerCase()) throw new Error('Task unavailable');
      if (row.direction === 'download') {
        const entry = await currentEntry(row.path);
        if (Number(entry.size) !== row.total || Number(entry.modifiedMs || 0) !== row.version)
          throw new Error('Original file changed');
        return transfer('downloadEntry', route, entry);
      }
      const file = checkedFile(args.file);
      if (file.name !== row.name || file.size !== row.total) throw new Error('Original file changed');
      return transfer('uploadFiles',route,[file],getParentRemotePath(row.path),row);
    }
    default: throw new Error('Unsupported file operation');
  }
}

export class NativeFileWorkspaceHub {
  constructor({app, transfer, tasks, makeChannel = name => new BroadcastChannel(name)}) {
    this.app = app; this.transfer = transfer; this.tasks = tasks; this.makeChannel = makeChannel;
    this.windows = new Map();
  }
  currentRoute(fingerprint) {
    return this.app.companion.fileRoutes().find(route =>
      route.fingerprint?.toLowerCase() === fingerprint && route.isOnline()) || null;
  }
  async open(route) {
    const fingerprint = String(route?.fingerprint || '').toLowerCase();
    if (!this.app.desktop?.enabled || typeof BroadcastChannel === 'undefined' ||
        !/^[a-f0-9]{64}$/.test(fingerprint) || !route?.isOnline()) return false;
    let entry = this.windows.get(fingerprint);
    if (entry?.closed) return false;
    if (!entry) {
      if (this.windows.size >= 8) return false;
      let token, channel;
      try {
        token = hexBytes(crypto.getRandomValues(new Uint8Array(16)));
        channel = this.makeChannel(fileWorkspaceChannel(token));
      } catch { return false; }
      entry = {token,channel,busy:false,lastSeen:Date.now(),closed:false};
      this.windows.set(fingerprint,entry);
      channel.onmessage = event => void this.receive(fingerprint,entry,event.data);
      entry.reaper = setInterval(() => {
        if (!entry.busy && Date.now() - entry.lastSeen > 120000) this.close(fingerprint,entry);
      },30000);
    }
    entry.lastSeen = Date.now();
    try {
      await this.app.desktop.invoke('open_device_files_window',{fingerprint,channel:entry.token,title:route.name || 'Files'});
      return true;
    } catch {
      this.close(fingerprint,entry);
      return false;
    }
  }
  close(fingerprint, entry) {
    if (this.windows.get(fingerprint) !== entry) return;
    entry.closed = true;
    if (entry.busy) return;
    clearInterval(entry.reaper); entry.channel.close(); this.windows.delete(fingerprint);
  }
  async receive(fingerprint,entry,message) {
    if (this.windows.get(fingerprint) !== entry || entry.closed || !message) return;
    entry.lastSeen = Date.now();
    if (message.op === 'close') { this.close(fingerprint,entry); return; }
    if (!Number.isSafeInteger(message.id) || message.id < 1) return;
    const reply = value => {
      if (!entry.closed) entry.channel.postMessage({id:message.id,...value});
    };
    const readOnly = message.op === 'ping' || message.op === 'tasks';
    if (!readOnly && entry.busy) { reply({error:'A file operation is already running'}); return; }
    if (!readOnly) entry.busy = true;
    try {
      const result = await dispatchFileWorkspaceRequest({
        route:this.currentRoute(fingerprint), op:message.op,args:message.args,
        transfer:(method,route,value,directory,retryTask) => this.transfer(method,route,value,directory,
          status => { if (!entry.closed) entry.channel.postMessage({status}); }, retryTask),
        tasks:() => this.tasks(fingerprint),
      });
      reply({result:result ?? null});
    } catch (error) { reply({error:String(error?.message || error).slice(0,500)}); }
    finally {
      if (!readOnly) entry.busy = false;
      if (entry.closed && !entry.busy) this.close(fingerprint,entry);
    }
  }
}

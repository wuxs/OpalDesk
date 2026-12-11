import test from 'node:test';
import assert from 'node:assert/strict';
import {handleRemoteClipboardText,handleRemoteClipboardImage} from '../js/cast_frame_router.js';

test('old cast clipboard completion cannot start a fallback write after changing device',async()=>{
  let resolveText,resolveImage;
  const text=new Promise(r=>{resolveText=r;});
  const image=new Promise(r=>{resolveImage=r;});
  const toasts=[];
  const app={authenticated:true,ws:{},authenticatedDeviceFingerprint:'a'.repeat(64),
    desktop:{enabled:true,writeClipboardText:()=>text,writeClipboardImagePng:()=>image},
    showToast:(...args)=>toasts.push(args),copyText:()=>assert.fail('stale clipboard copy')};
  handleRemoteClipboardText(app,'old text');
  handleRemoteClipboardImage(app,new Uint8Array([1,2,3]));
  app.ws={};app.authenticatedDeviceFingerprint='b'.repeat(64);
  resolveText(false);resolveImage(false);
  await Promise.resolve();await Promise.resolve();
  assert.equal(toasts.length,0);
});
